package ru.tsd.markcheck;

import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Общее для запросов. От 1С нужен только токен Честного знака (GetToken), марки в 1С не отправляются. */
final class Api {
    /** Значения по умолчанию задаются при сборке, см. markcheck.properties.example. */
    static final String DEF_URL = BuildConfig.DEF_URL, DEF_USER = BuildConfig.DEF_USER;
    private static final int MAX = 512 * 1024;

    static final class Result { JSONObject info; String inn, cryptoRaw = "", cryptoErr; Boolean crypto; boolean offline; int http; String raw = "", error, errorTitle, spec = ""; long serverTime; }

    /** Адрес GetToken. В старых версиях хранился адрес CheckMarks: заменяем последнюю часть. */
    static String url(SharedPreferences p) {
        String u = p.getString("url", DEF_URL); return u.endsWith("/CheckMarks") ? u.substring(0, u.length() - 10) + "GetToken" : u;
    }
    static String user(SharedPreferences p) { return p.getString("user", DEF_USER); }
    static String auth(SharedPreferences p) throws Exception {
        return "Basic " + Base64.encodeToString((user(p) + ":" + p.getString("pass", "")).getBytes("UTF-8"), Base64.NO_WRAP);
    }
    /** Суть ответа одной строкой: у HTML-страниц IIS — заголовок, иначе начало текста. */
    static String brief(String s) {
        int a = s.indexOf("<title>"), b = s.indexOf("</title>");
        String t = a >= 0 && b > a ? s.substring(a + 7, b) : s;
        t = t.replaceAll("\\s+", " ").trim(); return t.length() > 600 ? t.substring(0, 600) + "…" : t;
    }
    static String read(InputStream in) throws java.io.IOException {
        if (in == null) return "";
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0 && o.size() < MAX) o.write(b, 0, n);
        String s = o.toString("UTF-8"); return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }
}
