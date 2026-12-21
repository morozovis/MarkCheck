package ru.tsd.markcheck;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Vibrator;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Скан марки → запрос в Честный знак (токен из 1С) → цвет и причина. */
public class Main extends Activity {
    static final int C_IDLE = 0xFF37474F, C_BUSY = 0xFF1565C0, C_GREY = 0xFF5D4037;
    static final int[] COL = {0xFF1B7F3B, 0xFFFFC107, 0xFFC62828, C_GREY};
    static final String[] SIGN = {"\u2714", "!", "\u2716", "?"};

    SharedPreferences p; LinearLayout root; TextView sign, title, why, info; ScrollView sv;
    final ExecutorService ex = Executors.newSingleThreadExecutor();
    final java.util.HashMap<String, String> seen = new java.util.HashMap<>();   // только в памяти, до закрытия программы
    EditText field; String last = ""; long lastAt;
    volatile int seq = 0; String busy = null, details = ""; ToneGenerator tone;

    final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { scan(Scanner.text(p, i)); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("c", 0);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout mid = new LinearLayout(this); mid.setOrientation(LinearLayout.VERTICAL); mid.setPadding(dp(12), dp(10), dp(12), dp(10));
        sign = tv(72, true); title = tv(30, true); why = tv(18, true); info = tv(15, false);
        sign.setGravity(Gravity.CENTER); title.setGravity(Gravity.CENTER); why.setGravity(Gravity.CENTER);
        why.setPadding(0, dp(8), 0, dp(12)); info.setPadding(dp(10), dp(8), dp(10), dp(8)); info.setBackgroundColor(Color.WHITE); info.setTextColor(0xFF212121);
        mid.addView(sign); mid.addView(title); mid.addView(why); mid.addView(info);
        sv = new ScrollView(this); sv.setFillViewport(true); sv.addView(mid);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(this);
        bar.addView(btn("Все поля", new View.OnClickListener() { public void onClick(View v) { showDetails(); } }), new LinearLayout.LayoutParams(0, dp(52), 1));
        bar.addView(btn("Настройки", new View.OnClickListener() { public void onClick(View v) { startActivity(new Intent(Main.this, Settings.class)); } }), new LinearLayout.LayoutParams(0, dp(52), 1));
        root.addView(bar);
        if (Scanner.needField(this)) addField();
        setContentView(root); idle();
    }

    /** Невидимое поле в фокусе: сюда вставляют код терминалы, которые не шлют broadcast. */
    void addField() {
        sv.setFocusable(false);
        field = new EditText(this); field.setShowSoftInputOnFocus(false); field.setAlpha(0f); field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { field.removeCallbacks(take); if (e.length() > 0) field.postDelayed(take, e.charAt(e.length() - 1) == '\n' ? 0 : 250); }
        });
        root.addView(field, new LinearLayout.LayoutParams(1, 1));
    }
    final Runnable take = new Runnable() { public void run() {
        String s = field.getText().toString(); if (s.isEmpty()) return;
        field.setText(""); if (s.trim().length() >= 6) scan(s);     // короче — случайные нажатия клавиш
    } };

    @Override protected void onResume() {
        super.onResume();
        if (field != null) { field.setText(""); field.requestFocus(); }
        registerReceiver(rx, Scanner.filter(p));
        if (busy == null && details.isEmpty()) idle();
        if (!p.getString("pass", "").isEmpty()) ex.execute(new Runnable() { public void run() { Direct.warm(p); } });   // токен заранее: 1С бывает отвечает долго
    }
    @Override protected void onPause() { try { unregisterReceiver(rx); } catch (Exception e) { } super.onPause(); }
    @Override protected void onDestroy() { seq++; ex.shutdownNow(); if (tone != null) tone.release(); super.onDestroy(); }

    // Служба сканера после кода может прислать Enter: он не должен нажимать кнопки.
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (field != null && e.getAction() == KeyEvent.ACTION_DOWN) { field.removeCallbacks(take); field.post(take); }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    void idle() {
        if (p.getString("pass", "").isEmpty()) paint(C_GREY, Color.WHITE, "?", "НУЖЕН ПАРОЛЬ 1С", "Нажмите «Настройки» и введите " + (Api.user(p).isEmpty() ? "адрес, пользователя и пароль 1С" : "пароль пользователя " + Api.user(p)), null);
        else paint(C_IDLE, Color.WHITE, "\u25A3", "СКАНИРУЙТЕ МАРКУ", "Наведите сканер на код Честного знака", null);
    }

    void scan(String s) {
        if (s == null) return;
        while (s.endsWith("\n") || s.endsWith("\r")) s = s.substring(0, s.length() - 1);
        if (s.startsWith("]d2") || s.startsWith("]C1") || s.startsWith("]Q3")) s = s.substring(3);
        while (s.startsWith("\u001d") || s.startsWith("\u00e8")) s = s.substring(1);
        if (s.matches("\\(01\\)\\d{14}\\(21\\).+")) s = "01" + s.substring(4, 18) + "21" + s.substring(22);   // запись со скобками
        if (s.isEmpty()) return;
        long t = SystemClock.elapsedRealtime();
        if (s.equals(last) && t - lastAt < 1200) return;     // один скан мог прийти двумя путями
        last = s; lastAt = t;
        if (p.getString("pass", "").isEmpty()) {             // без пароля показываем, что прочитал сканер: удобно для нового терминала
            idle(); int gs = s.length() - s.replace("\u001d", "").length();
            info.setText("Сканер работает\nДлина кода: " + s.length() + ", разделителей GS: " + gs + "\n" + vis(s)); info.setVisibility(View.VISIBLE);
            beep(Verdict.GREY); return;
        }
        final String code = s;
        if (code.equals(busy)) return;                       // та же марка уже проверяется
        final int my = ++seq;
        if (!isMark(code)) {
            busy = null; details = "Прочитан код:\n" + vis(code);
            show(Verdict.error("ЭТО НЕ МАРКА", code.matches("00\\d{18}") ? "Это код транспортной упаковки. Сканируйте марку на товаре"
                    : "Прочитан другой штрихкод. Сканируйте квадратный код Честного знака"), vis(code));
            return;
        }
        if (code.length() > 38 && code.indexOf('\u001d') < 0) {      // без GS нельзя отделить криптохвост: статус был бы неверным
            busy = null; details = "Прочитан код:\n" + vis(code);
            show(Verdict.error("СКАНЕР ТЕРЯЕТ GS", "Код прочитан без разделителей, проверить его нельзя. В настройках сканера включите вывод Broadcast или Clipboard"), vis(code));
            return;
        }
        busy = code; details = "";
        paint(C_BUSY, Color.WHITE, "\u2026", "ПРОВЕРЯЮ", "Жду ответ Честного знака", vis(ki(code)));
        ex.execute(new Runnable() { public void run() {
            if (my != seq) return;                           // уже отсканирована следующая марка
            long t0 = System.currentTimeMillis(); final Api.Result r = Direct.check(p, code);
            android.util.Log.i("MARKCHECK", "TOTAL " + (System.currentTimeMillis() - t0) + " ms");
            runOnUiThread(new Runnable() { public void run() { if (my == seq && !isFinishing()) done(code, r); } });
        } });
    }

    void done(String code, Api.Result r) {
        busy = null;
        StringBuilder d = new StringBuilder("Отправлено (длина " + code.length() + "):\n" + vis(code) + "\n\n");
        d.append("Запрос: ").append(r.spec).append("\nОтвет HTTP ").append(r.http).append(":\n");
        if (!r.cryptoRaw.isEmpty()) d.append("Криптоподпись, cises/check: ").append(vis2(r.cryptoRaw)).append("\n");
        if (r.info != null) { try { d.append(vis2(r.info.toString(2))); } catch (Exception e) { d.append(vis(r.raw)); } }
        else d.append(r.raw.contains("<title>") ? r.raw.replaceAll("(?s)<style.*?</style>|<!--.*?-->|<[^>]+>", " ").replaceAll("\\s+", " ").trim() : r.raw.length() > 4000 ? r.raw.substring(0, 4000) + "…" : r.raw);
        details = d.toString();
        if (r.info == null) save(details);   // на флеш только сбои
        if (r.info != null) { String c = Verdict.str(r.info, "requestedCis"); if (c == null) c = Verdict.str(r.info, "cis");
            if (c != null && !ki(c).equals(ki(code))) { show(Verdict.error("ОТВЕТ НЕ ПРО ЭТУ МАРКУ", "Сервер вернул данные другого кода. Сканируйте ещё раз"), vis(ki(code))); return; }
            Verdict v = Direct.verdict(r, r.serverTime > 0 ? r.serverTime : System.currentTimeMillis());
            // копия настоящей марки проходит любую проверку подписи, её выдаёт только повтор
            String first = seen.get(ki(code)), now = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date());
            if (first == null) { if (seen.size() > 5000) seen.clear(); seen.put(ki(code), now); }
            else v.reasons.add("Эту марку уже сканировали в " + first + ". Если это другой товар, марка скопирована");
            show(v, Direct.table(r, code)); return; }
        show(Verdict.error(r.errorTitle, r.error), vis(ki(code)));
    }

    void save(String s) {
        try { java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(getExternalFilesDir(null), "last.txt")); o.write(s.getBytes("UTF-8")); o.close(); } catch (Exception e) { }
    }
    static void row(StringBuilder s, String k, String v) { if (v != null) s.append(k).append(": ").append(v).append('\n'); }
    void show(Verdict v, String inf) {
        StringBuilder w = new StringBuilder(); for (String x : v.reasons) w.append(w.length() > 0 ? "\n" : "").append(x);
        paint(COL[v.level], v.level == Verdict.YELLOW ? 0xFF212121 : Color.WHITE, SIGN[v.level], v.title, w.toString(), inf);
        beep(v.level);
    }
    void paint(int bg, int fg, String sg, String t, String w, String inf) {
        root.setBackgroundColor(bg); getWindow().setStatusBarColor(bg);
        sign.setTextColor(fg); title.setTextColor(fg); why.setTextColor(fg);
        sign.setText(sg); title.setText(t); why.setText(w); info.setText(inf == null ? "" : inf); info.setVisibility(inf == null ? View.GONE : View.VISIBLE);
        sv.scrollTo(0, 0);
    }
    void beep(int level) {
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
            tone.startTone(level == Verdict.GREEN ? ToneGenerator.TONE_PROP_ACK : level == Verdict.YELLOW ? ToneGenerator.TONE_PROP_BEEP2 : ToneGenerator.TONE_SUP_ERROR, level == Verdict.RED ? 700 : 300);
        } catch (Exception e) { }
        try { Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE); if (v != null) { if (level == Verdict.GREEN) v.vibrate(80); else v.vibrate(new long[]{0, 200, 120, 200}, -1); } } catch (Exception e) { }
    }
    void showDetails() {
        TextView t = new TextView(this); t.setTypeface(Typeface.MONOSPACE); t.setTextSize(12); t.setPadding(dp(12), dp(8), dp(12), dp(8)); t.setTextColor(0xFF212121);
        t.setText(details.isEmpty() ? "Пока ничего не проверено." : details);
        ScrollView s = new ScrollView(this); s.addView(t);
        new AlertDialog.Builder(this).setTitle("Ответ сервера").setView(s).setPositiveButton("Закрыть", null).show();
    }

    /** GS1 с GTIN и серийным номером либо табачная пачка (14 цифр GTIN + серия + МРЦ + крипто, 29 знаков). */
    static boolean isMark(String s) { return s.length() >= 24 && s.substring(0, 18).matches("01\\d{14}21") || s.length() == 29 && s.substring(0, 14).matches("\\d{14}"); }
    /** Код без криптохвоста: всё до первого GS. */
    static String ki(String s) { int g = s.indexOf('\u001d'); return g > 0 ? s.substring(0, g) : s; }
    static String vis(String v) { return v == null ? "" : v.replace("\u001d", "<GS>"); }
    static String vis2(String v) { return v.replace("\\u001d", "<GS>").replace("\\u001D", "<GS>").replace("\\/", "/"); }

    TextView tv(int sp, boolean bold) { TextView t = new TextView(this); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); if (bold) t.setTypeface(Typeface.DEFAULT_BOLD); t.setLayoutParams(new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)); return t; }
    Button btn(String s, View.OnClickListener l) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(16); b.setFocusable(false); b.setOnClickListener(l); return b; }
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
