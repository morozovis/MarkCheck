package ru.tsd.markcheck;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Прямой запрос в Честный знак: True API cises/info и cises/check. Токен берётся из 1С (GetToken) и живёт только в памяти. */
final class Direct {
    static final String BASE = "https://markirovka.crpt.ru/api/v3/true-api/cises/";
    private static String token, inn; private static long until;

    /** Забыть токен: сменились пользователь, пароль или адрес. */
    static synchronized void reset() { token = null; }
    private static boolean fresh() { return token != null && System.currentTimeMillis() < until; }
    static synchronized void warm(SharedPreferences p) { try { if (!fresh()) login(p, new Api.Result()); } catch (Exception e) { } }

    private static final long WAIT = 25000;   // при переходе между точками Wi-Fi ТСД теряет сеть на 5–10 с
    private static boolean offline(Exception e) { return e instanceof java.net.SocketException || e instanceof java.net.UnknownHostException || e instanceof java.io.EOFException
            || e instanceof java.io.IOException && String.valueOf(e.getMessage()).contains("unexpected end of stream"); }   // сервер закрыл простаивающее соединение

    static synchronized Api.Result check(SharedPreferences p, String code) {
        long end = System.currentTimeMillis() + WAIT;
        for (int n = 0; ; n++) {
            Api.Result r = once(p, code);
            if (!r.offline || System.currentTimeMillis() > end) return r;
            try { Thread.sleep(n == 0 ? 200 : 2000); } catch (InterruptedException e) { return r; }
        }
    }
    private static Api.Result once(SharedPreferences p, final String code) {
        Api.Result r = new Api.Result(); r.spec = "Честный знак, cises/info"; String where = "1С"; Api.Result cr = null; Exception cex = null;
        try {
            for (int n = 0; n < 2; n++) {
                where = "1С"; if (!fresh() && !login(p, r)) return r;
                where = "Честным знаком";
                // статус и криптоподпись спрашиваем одновременно
                final Api.Result c = new Api.Result(); final Exception[] ce = new Exception[1]; Thread th = null;
                if (Verdict.hasTail(code)) { th = new Thread(new Runnable() { public void run() { try { sign(c, code); } catch (Exception e) { ce[0] = e; } } }); th.start(); }
                try { call(r, "info", new JSONArray().put(Main.ki(code)).toString()); } finally { if (th != null) th.join(30000); }
                cr = c; cex = ce[0];
                if (r.http != 401) break;
                token = null;                                   // токен отозван: взять новый и повторить один раз
            }
            r.inn = inn;
            if (r.http == 200) {
                r.info = find(r.raw);
                if (r.info != null) crypto(r, code, cr, cex);
                if (r.info == null) { r.errorTitle = "НЕПОНЯТНЫЙ ОТВЕТ"; r.error = "Честный знак не прислал данных по марке. Подробности: кнопка «Все поля»"; }
            } else {
                r.errorTitle = "ОТВЕТ ЧЕСТНОГО ЗНАКА"; String m = null;
                try { JSONObject o = new JSONObject(r.raw); m = Verdict.str(o, "error_message"); if (m == null) m = Verdict.str(o, "description"); if (m == null) m = Verdict.str(o, "message"); } catch (Exception e) { }
                r.error = "HTTP " + r.http + (m != null ? ": " + m : ". Подробности: кнопка «Все поля»");
            }
        } catch (java.net.SocketTimeoutException e) { r.errorTitle = "НЕТ ОТВЕТА"; r.error = (where.equals("1С") ? "1С не выдала токен вовремя" : "Честный знак не ответил вовремя") + ". Сканируйте ещё раз"; r.raw = String.valueOf(e); }
        catch (Exception e) { r.offline = offline(e); r.info = null; r.errorTitle = "НЕТ СВЯЗИ"; r.error = "Нет связи с " + where + ". Проверьте Wi-Fi и сканируйте ещё раз"; r.raw = String.valueOf(e); }
        return r;
    }
    /** Криптоподпись: cises/check, код целиком с GS. Лимит метода — 2 запроса в секунду, при 429 один повтор. */
    private static void sign(Api.Result c, String code) throws Exception {
        String body = new JSONObject().put("codes", new JSONArray().put(code)).toString();
        call(c, "check", body); if (c.http == 429) { Thread.sleep(700); call(c, "check", body); }
    }
    private static void crypto(Api.Result r, String code, Api.Result c, Exception ex) throws Exception {
        if (!Verdict.hasTail(code)) { r.cryptoErr = "в прочитанном коде нет криптохвоста"; return; }
        if (ex != null) { if (offline(ex)) throw ex; r.cryptoErr = "нет ответа"; r.cryptoRaw = String.valueOf(ex); return; }
        r.cryptoRaw = "HTTP " + c.http + " " + Api.brief(c.raw);
        try {
            Object x = c.http == 200 ? new org.json.JSONTokener(c.raw).nextValue() : null;
            if (x instanceof JSONArray && ((JSONArray) x).length() == 1) x = ((JSONArray) x).opt(0);
            if (x instanceof Boolean) r.crypto = (Boolean) x; else if (x instanceof JSONObject) r.crypto = Verdict.bool((JSONObject) x, "result");
        } catch (org.json.JSONException e) { }
        if (r.crypto == null) r.cryptoErr = c.http == 0 ? "нет ответа" : "Честный знак ответил HTTP " + c.http;
    }
    private static boolean login(SharedPreferences p, Api.Result r) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Api.url(p)).openConnection();
        try {
            c.setInstanceFollowRedirects(false); c.setUseCaches(false); c.setConnectTimeout(6000); c.setReadTimeout(60000); c.setRequestProperty("Authorization", Api.auth(p));
            r.http = c.getResponseCode();
            if (r.http != 200) { r.errorTitle = r.http == 401 ? "НЕ ТОТ ПАРОЛЬ" : "1С НЕ ДАЛА ТОКЕН"; r.error = r.http == 401 ? "1С не приняла логин или пароль. Откройте «Настройки»" : "GetToken: HTTP " + r.http; return false; }
            String t = Ping.token(Api.read(c.getInputStream())); JSONObject j = t == null ? null : Ping.jwt(t, 1);
            if (j == null || !t.matches("[A-Za-z0-9_.\\-]+")) { r.errorTitle = "1С НЕ ДАЛА ТОКЕН"; r.error = "В ответе GetToken нет токена Честного знака"; return false; }
            token = t; inn = Verdict.str(j, "inn"); long e = j.optLong("exp") * 1000;
            until = e > 0 ? e - 300000 : System.currentTimeMillis() + 3600000L;
            return true;
        } finally { c.disconnect(); }
    }
    private static void call(Api.Result r, String method, String body) throws Exception {
        long t0 = System.currentTimeMillis();
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + method).openConnection();
        try {
            c.setInstanceFollowRedirects(false); c.setUseCaches(false); c.setConnectTimeout(6000); c.setReadTimeout(20000);
            c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json; charset=utf-8"); c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + token);
            byte[] b = body.getBytes("UTF-8");
            OutputStream o = c.getOutputStream(); o.write(b); o.close();
            r.http = c.getResponseCode(); r.serverTime = c.getDate();
            InputStream in = r.http >= 400 ? c.getErrorStream() : c.getInputStream(); r.raw = in == null ? "" : Api.read(in); if (in != null) in.close();   // прочитано до конца: соединение остаётся для следующего скана
            android.util.Log.i("MARKCHECK", method + " " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) { c.disconnect(); throw e; }
    }
    private static JSONObject find(String b) {
        try {
            JSONArray a = new JSONArray(b); if (a.length() != 1) return null;
            JSONObject o = a.getJSONObject(0), i = o.optJSONObject("cisInfo"); JSONObject x = i != null ? i : o;
            if (i != null) for (String k : new String[]{"errorMessage", "errorCode"}) if (!o.isNull(k) && x.isNull(k)) x.put(k, o.get(k));
            return x;
        } catch (Exception e) { return null; }
    }

    static String status(String s) {
        if (s == null) return "нет данных";
        switch (s) {
            case "INTRODUCED": return "в обороте"; case "RETIRED": case "WITHDRAWN": return "выбыл из оборота"; case "WRITTEN_OFF": return "списан";
            case "EMITTED": return "выпущен, не нанесён"; case "APPLIED": return "нанесён, не введён в оборот"; case "DISAGGREGATION": case "DISAGGREGATED": return "упаковка расформирована";
            default: return s;
        }
    }
    static String reason(String s) {
        if (s == null) return null;
        switch (s) { case "RETAIL": return "розничная продажа"; case "DISTANCE": return "дистанционная продажа"; case "OWN_USE": return "собственные нужды"; default: return s; }
    }
    static Verdict verdict(Api.Result r, long now) {
        JSONObject o = r.info; String inn = r.inn;
        List<String> red = new ArrayList<>(), yel = new ArrayList<>();
        String st = Verdict.str(o, "status"), own = Verdict.str(o, "ownerInn"), err = Verdict.str(o, "errorMessage"), exp = Verdict.str(o, "expirationDate");
        if (st == null) red.add(err != null ? "Честный знак: " + err : "Марка не найдена в Честном знаке");
        else if (st.equals("RETIRED") || st.equals("WITHDRAWN") || st.equals("WRITTEN_OFF")) red.add("Марка выбыла из оборота: товар уже продан или выведен");
        else if (st.equals("APPLIED") || st.equals("EMITTED")) red.add("Марка не введена в оборот");
        else if (st.startsWith("DISAGG")) red.add("Упаковка расформирована");
        else if (!st.equals("INTRODUCED")) yel.add("Незнакомый статус: " + st);
        JSONArray og = o.optJSONArray("ogvs"); if (og != null && og.length() > 0) red.add("Продажа заблокирована госорганом: " + Verdict.join(og));
        if (exp != null) { java.util.Date d = Verdict.date(exp); if (d == null) yel.add("Не удалось прочитать срок годности: " + exp); else if (now >= d.getTime()) red.add("Срок годности истёк " + Verdict.day(exp)); }
        String ex = Verdict.str(o, "statusEx"); if (ex != null && !ex.equals("EMPTY")) yel.add("Особое состояние: " + ex);
        if (st != null) { if (own == null || inn == null) yel.add("Не удалось определить владельца марки"); else if (!own.equals(inn)) yel.add("Марка не числится за нашей организацией. Проверьте, принят ли УПД от поставщика"); }
        if (st != null) { if (r.crypto == null) yel.add("Криптоподпись не проверена: " + r.cryptoErr); else if (!r.crypto) red.add("Криптоподпись неверна: возможна подделка или искажённый код"); }
        Verdict v = new Verdict();
        if (!red.isEmpty()) { v.level = Verdict.RED; v.title = "ПРОДАВАТЬ НЕЛЬЗЯ"; v.reasons.addAll(red); v.reasons.addAll(yel); }
        else if (!yel.isEmpty()) { v.level = Verdict.YELLOW; v.title = "НУЖНА ПРОВЕРКА"; v.reasons.addAll(yel); }
        else { v.level = Verdict.GREEN; v.title = "МОЖНО ПРОДАВАТЬ"; v.reasons.add("Марка в обороте, числится за нами, подпись верна"); }
        return v;
    }
    static String table(Api.Result r, String code) {
        JSONObject o = r.info; String inn = r.inn;
        StringBuilder s = new StringBuilder(); String own = Verdict.str(o, "ownerInn"), e = Verdict.str(o, "expirationDate"), m = Verdict.str(o, "producedDate"), i = Verdict.str(o, "introducedDate");
        Main.row(s, "Товар", Verdict.str(o, "productName")); Main.row(s, "Код", Main.vis(Main.ki(code))); Main.row(s, "Статус", status(Verdict.str(o, "status")));
        Main.row(s, "Причина выбытия", reason(Verdict.str(o, "withdrawReason")));
        if (own != null) Main.row(s, "Владелец", own.equals(inn) ? "наша организация" : (Verdict.str(o, "ownerName") != null ? Verdict.str(o, "ownerName") + ", " : "") + "ИНН " + own);
        if (e != null) Main.row(s, "Годен до", Verdict.day(e)); if (m != null) Main.row(s, "Произведён", Verdict.day(m)); if (i != null) Main.row(s, "Введён в оборот", Verdict.day(i));
        Main.row(s, "Производитель", Verdict.str(o, "producerName")); Main.row(s, "Криптоподпись", r.crypto == null ? "не проверена" : r.crypto ? "верна" : "НЕВЕРНА");
        return s.toString().trim();
    }
}
