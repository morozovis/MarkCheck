package ru.tsd.markcheck;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Решение по ответу Честного знака: можно ли оптовику отгружать товар в магазин. Зелёный только если всё подтверждено. */
final class Verdict {
    static final int GREEN = 0, YELLOW = 1, RED = 2, GREY = 3;
    int level; String title; final List<String> reasons = new ArrayList<>();

    static Verdict error(String title, String why) {
        Verdict v = new Verdict(); v.level = GREY; v.title = title; if (why != null) v.reasons.add(why); return v;
    }

    /** Есть ли в коде криптохвост: он всегда идёт после разделителя GS. */
    static boolean hasTail(String cis) { return cis != null && (cis.indexOf('\u001d') >= 0 || cis.length() > 45); }

    static Boolean bool(JSONObject o, String k) {
        Object v = o.opt(k);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            String s = ((String) v).trim().toLowerCase(Locale.ROOT);
            if (s.equals("true") || s.equals("истина") || s.equals("да")) return true;
            if (s.equals("false") || s.equals("ложь") || s.equals("нет")) return false;
        }
        return null;
    }
    static String str(JSONObject o, String k) {
        if (!o.has(k) || o.isNull(k)) return null;
        String s = o.optString(k, ""); return s.isEmpty() ? null : s;
    }
    static Date date(String s) {
        for (String f : new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd", "dd.MM.yyyy"}) {
            SimpleDateFormat df = new SimpleDateFormat(f, Locale.US); df.setTimeZone(TimeZone.getTimeZone("UTC")); df.setLenient(false);
            ParsePosition p = new ParsePosition(0); Date d = df.parse(s, p);
            if (d != null && p.getIndex() == s.length()) return d;
        }
        return null;
    }
    static String day(String s) {
        Date d = date(s); if (d == null) return s;
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy", Locale.US); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.format(d);
    }
    static String join(JSONArray a) { StringBuilder b = new StringBuilder(); for (int i = 0; i < a.length(); i++) b.append(i > 0 ? ", " : "").append(a.opt(i)); return b.toString(); }
}
