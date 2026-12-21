package ru.tsd.markcheck;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.net.URL;

/** Адрес, пользователь и пароль 1С. Пароль хранится только в закрытых данных программы и на экран не выводится. */
public class Settings extends Activity {
    SharedPreferences p; EditText url, user, pass, act, ext;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); setTitle("Настройки");
        p = getSharedPreferences("c", 0);
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); int d = Math.round(12 * getResources().getDisplayMetrics().density); l.setPadding(d, d, d, d);
        boolean has = !p.getString("pass", "").isEmpty();
        pass = field(l, "Пароль 1С", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setHint(has ? "сохранён, оставьте пустым" : "введите пароль");
        user = field(l, "Пользователь 1С", Api.user(p), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        url = field(l, "Адрес GetToken в 1С", Api.url(p), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        Button s = new Button(this); s.setText("Сохранить"); s.setAllCaps(false); s.setTextSize(18); s.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { save(); } }); l.addView(s);
        final Button g = new Button(this); g.setText("Проверить связь"); g.setAllCaps(false); g.setTextSize(18); l.addView(g);
        g.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            g.setEnabled(false); g.setText("Проверяю…");
            new Thread(new Runnable() { public void run() { final String m = Ping.run(p); runOnUiThread(new Runnable() { public void run() {
                if (isFinishing()) return; g.setEnabled(true); g.setText("Проверить связь");
                new android.app.AlertDialog.Builder(Settings.this).setTitle("Связь").setMessage(m).setPositiveButton("Закрыть", null).show();
            } }); } }).start();
        } });
        label(l, "\nСканер. АТОЛ Smart.Pro и Mindeo работают сами, для них поля оставьте пустыми");
        act = field(l, "Broadcast action", p.getString("scan_action", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ext = field(l, "Поле с кодом (extra)", p.getString("scan_extra", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ScrollView sv = new ScrollView(this); sv.addView(l); setContentView(sv);
        if (!has) pass.requestFocus();
    }
    void save() {
        String u = url.getText().toString().trim(), n = user.getText().toString().trim(), w = pass.getText().toString();
        String h;
        try { URL x = new URL(u); if (!x.getProtocol().startsWith("http") || x.getHost().isEmpty()) throw new Exception(); h = x.getAuthority(); }
        catch (Exception e) { toast("Неверный адрес сервиса"); return; }
        if (n.isEmpty()) { toast("Укажите пользователя 1С"); return; }
        String sa = act.getText().toString().trim(), se = ext.getText().toString().trim();
        if (sa.isEmpty() != se.isEmpty()) { toast("Для своего сканера заполните оба поля: action и extra"); return; }
        SharedPreferences.Editor e = p.edit().putString("url", u).putString("user", n).putString("scan_action", sa).putString("scan_extra", se).remove("spec").remove("direct").remove("format");
        String oldH = ""; try { oldH = new URL(p.getString("url", Api.DEF_URL)).getAuthority(); } catch (Exception x) { }
        if (!w.isEmpty()) e.putString("pass", w);
        else if (!h.equals(oldH)) { e.remove("pass"); toast("Сервер изменён: введите пароль заново"); }   // не отправлять старый пароль на другой сервер
        e.apply(); Direct.reset(); finish();
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    void label(LinearLayout l, String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(15); l.addView(t); }
    EditText field(LinearLayout l, String cap, String v, int type) { label(l, cap); EditText e = new EditText(this); e.setInputType(type); e.setSingleLine(); e.setInputType(type); e.setText(v); e.setTextSize(17); l.addView(e); return e; }
}
