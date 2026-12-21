package ru.tsd.markcheck;

import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;

/** Откуда приходит код: службы сканера разных терминалов отдают его через broadcast с разными именами. */
final class Scanner {
    /** Терминал, action, строковое поле, поле с байтами (или null). */
    private static final String[][] KNOWN = {
        {"АТОЛ Smart.Pro", "com.hht.scanwedge", "com.hht.datawedge.data_string", null},
        {"Mindeo", "com.android.scanner.broadcast", "scandata", "scandata_array"},
    };

    static IntentFilter filter(SharedPreferences p) {
        IntentFilter f = new IntentFilter();
        for (String[] k : KNOWN) f.addAction(k[1]);
        String a = p.getString("scan_action", ""); if (!a.isEmpty() && !f.hasAction(a)) f.addAction(a);
        f.addCategory(Intent.CATEGORY_DEFAULT);   // подходит и для сообщений без категории
        return f;
    }

    /** Текст кода из сообщения или null. Свои action и поле из настроек важнее встроенных. */
    static String text(SharedPreferences p, Intent i) {
        String act = String.valueOf(i.getAction());
        if (act.equals(p.getString("scan_action", ""))) { String s = get(i, p.getString("scan_extra", "")); if (s != null) return s; }
        for (String[] k : KNOWN) if (k[1].equals(act)) {
            String s = get(i, k[2]), b = k[3] == null ? null : get(i, k[3]);
            // если в строке разделители GS потеряны, а в байтах есть, берём байты
            return s == null || b != null && s.indexOf('\u001d') < 0 && b.indexOf('\u001d') > 0 ? b : s;
        }
        return null;
    }
    /** На АТОЛ код всегда приходит через broadcast. На остальных терминалах ловим ещё и вставку в поле (режимы Clipboard и Keyboard). */
    static boolean needField(android.content.Context c) {
        try { c.getPackageManager().getPackageInfo("com.hht.scanwedge", 0); return false; } catch (Exception e) { return true; }
    }
    private static String get(Intent i, String key) {
        if (key == null || key.isEmpty() || i.getExtras() == null) return null;
        Object v = i.getExtras().get(key);
        if (v instanceof CharSequence) return v.toString().isEmpty() ? null : v.toString();
        if (v instanceof byte[]) try { String s = new String((byte[]) v, "UTF-8"); int z = s.indexOf('\0'); if (z >= 0) s = s.substring(0, z); return s.isEmpty() ? null : s; } catch (Exception e) { }
        return null;
    }
}
