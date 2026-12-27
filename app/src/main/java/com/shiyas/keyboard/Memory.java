package com.shiyas.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** E-mail addresses and sentences typed before, newest first. Kept in its own preferences file
 *  ("kbhist"), so it is in neither the downloaded backup nor Android's cloud backup. */
public class Memory {
    private static final String EMAILS = "emails", TEXTS = "texts";
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\d(?:[ -]?\\d){5,}");   // card, account, OTP...

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("kbhist", Context.MODE_PRIVATE); }

    private static List<String> load(Context c, String key) {
        List<String> out = new ArrayList<>();
        for (String line : prefs(c).getString(key, "").split("\n")) if (!line.isEmpty()) out.add(line);
        return out;
    }

    private static void store(Context c, String key, List<String> list, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < max; i++) sb.append(list.get(i)).append('\n');
        prefs(c).edit().putString(key, sb.toString()).apply();
    }

    static void rememberEmails(Context c, CharSequence text) {
        Matcher m = EMAIL.matcher(text);
        while (m.find()) {
            String e = m.group();
            List<String> all = load(c, EMAILS);
            if (!all.isEmpty() && all.get(0).equalsIgnoreCase(e)) continue;
            for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).equalsIgnoreCase(e)) all.remove(i);
            all.add(0, e);
            store(c, EMAILS, all, 10);
        }
    }

    static void rememberText(Context c, String text) {
        String s = text.trim();
        if (s.length() < 8 || s.length() > 200 || s.indexOf(' ') < 0 || LONG_NUMBER.matcher(s).find()) return;
        List<String> all = load(c, TEXTS);
        String low = s.toLowerCase();
        // also drops half-written versions of the same sentence
        for (int i = all.size() - 1; i >= 0; i--) if (low.startsWith(all.get(i).toLowerCase())) all.remove(i);
        all.add(0, s);
        store(c, TEXTS, all, 40);
    }

    /** Saved addresses that continue what is typed; all of them when nothing is typed. */
    static List<String> emails(Context c, String typed) { return matching(load(c, EMAILS), typed, 10); }

    static List<String> texts(Context c, String typed) { return matching(load(c, TEXTS), typed, 8); }

    private static List<String> matching(List<String> all, String typed, int max) {
        List<String> out = new ArrayList<>();
        String p = typed.toLowerCase();
        for (String s : all)
            if (out.size() < max && s.length() > p.length() && s.toLowerCase().startsWith(p)) out.add(s);
        return out;
    }

    static void forget(Context c, String item) {
        for (String key : new String[]{EMAILS, TEXTS}) {
            List<String> all = load(c, key);
            if (all.remove(item)) store(c, key, all, 100);
        }
    }

    static void clear(Context c) { prefs(c).edit().clear().apply(); }
}
