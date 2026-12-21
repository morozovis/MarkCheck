package ru.tsd.markcheck;

import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;

/** Проверка связи: 1С (GetToken) и доступность Честного знака с ТСД. Сам токен нигде не показывается и не сохраняется. */
final class Ping {
    static String run(SharedPreferences p) {
        StringBuilder s = new StringBuilder("1С, GetToken\n"); long t0 = System.currentTimeMillis(); HttpURLConnection c = null;
        try {
            c = open(new URL(Api.url(p))); c.setRequestProperty("Authorization", Api.auth(p));
            int h = c.getResponseCode(); String b = Api.read(h >= 400 ? c.getErrorStream() : c.getInputStream()).trim();
            s.append("HTTP ").append(h).append(", ").append(System.currentTimeMillis() - t0).append(" мс\n");
            if (h == 200) s.append(describe(b)); else s.append(h == 401 ? "Неверный логин или пароль 1С" : h == 404 ? "Метода GetToken нет по этому адресу" : Api.brief(b));
        } catch (Exception e) { s.append("Нет связи: ").append(e.getClass().getSimpleName()); }
        finally { if (c != null) c.disconnect(); }
        s.append("\n\nЧестный знак с ТСД (без токена)\n"); t0 = System.currentTimeMillis(); c = null;
        try {
            c = open(new URL("https://markirovka.crpt.ru/api/v3/true-api/auth/key")); int h = c.getResponseCode();
            s.append(h == 401 || h == 200 ? "Доступен" : "Ответил").append(": HTTP ").append(h).append(", ").append(System.currentTimeMillis() - t0).append(" мс");
        } catch (Exception e) { s.append("Недоступен: ").append(e.getClass().getSimpleName()).append(' ').append(e.getMessage()); }
        finally { if (c != null) c.disconnect(); }
        return s.toString();
    }
    private static HttpURLConnection open(URL u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) u.openConnection(); c.setConnectTimeout(6000); c.setReadTimeout(40000); c.setInstanceFollowRedirects(false); c.setUseCaches(false); return c;
    }
    /** Достать токен из ответа 1С: {"status":…,"data":"токен"}, {"token":"…"} или просто текст. null — токена нет. */
    static String token(String b) {
        try {
            Object x = new JSONTokener(b).nextValue();
            if (x instanceof JSONObject) return pick((JSONObject) x, 0);
            if (x instanceof String && b.trim().startsWith("\"")) return (String) x;
        } catch (Exception e) { }
        return b.trim().isEmpty() || b.trim().startsWith("{") ? null : b.trim();
    }
    private static String pick(JSONObject o, int depth) {
        for (Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); Object v = o.opt(k);
            if (k.toLowerCase(Locale.ROOT).matches(".*(token|токен).*") && v instanceof String && !((String) v).isEmpty()) return (String) v; }
        Object d = o.opt("data");
        if (d instanceof JSONObject && depth < 3) return pick((JSONObject) d, depth + 1);
        if (d instanceof String && !((String) d).isEmpty()) return ((String) d).trim().startsWith("{") ? token((String) d) : (String) d;
        return null;
    }
    static boolean isUuid(String t) { return t.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"); }
    static JSONObject jwt(String t, int part) {
        try { return new JSONObject(new String(Base64.decode(t.split("\\.")[part], Base64.URL_SAFE), "UTF-8")); } catch (Exception e) { return null; }
    }
    /** Описать токен, не раскрывая его. */
    static String describe(String b) {
        String st = "";
        try { JSONObject o = new JSONObject(b); Object d = o.opt("data"); st = "status: " + o.opt("status") + ", data: " + (d == null ? "нет" : d instanceof JSONObject ? "объект " + ((JSONObject) d).names() : d.getClass().getSimpleName()) + "\n"; } catch (Exception e) { }
        String tok = token(b);
        if (tok == null) return st + "Токена в ответе нет";
        StringBuilder s = new StringBuilder(st + "Токен получен, длина " + tok.length());
        JSONObject h = tok.split("\\.").length == 3 ? jwt(tok, 0) : null, j = h == null ? null : jwt(tok, 1);
        if (isUuid(tok)) s.append("\nВид: UUID");
        else if (j != null) {
            s.append("\nВид: JWT ").append(h.optString("alg")).append("\nПоля: ").append(j.names());
            long e = j.optLong("exp") * 1000;
            if (e > 0) s.append(e < System.currentTimeMillis() ? "\nПРОСРОЧЕН с " : "\nДействует до ").append(new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(new Date(e)));
        } else s.append("\nВид: не похож на токен Честного знака").append(tok.matches("[A-Za-z0-9+/=_.\\-]+") ? " (латиница и цифры)" : " (есть пробелы или другие символы)");
        return s.toString();
    }
}