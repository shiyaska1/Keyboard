package com.shiyas.keyboard;

import android.content.Context;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** A simple running-total adding list kept inside the keyboard: enter a number, add it to the
 *  list, see the grand total - for counting up a day's cash collection etc. without leaving the field. */
final class TallyList {
    private static final String KEY = "tally";

    private TallyList() { }

    static List<String> load(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private static void save(Context c, List<String> list) {
        JSONArray a = new JSONArray();
        for (String s : list) a.put(s);
        c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply();
    }

    static void add(Context c, String amount) {
        List<String> l = load(c);
        l.add(0, amount);
        save(c, l);
    }

    static void remove(Context c, int index) {
        List<String> l = load(c);
        if (index >= 0 && index < l.size()) { l.remove(index); save(c, l); }
    }

    static void clear(Context c) {
        save(c, new ArrayList<>());
    }

    static double total(List<String> list) {
        double sum = 0;
        for (String s : list) {
            try { sum += Double.parseDouble(s); } catch (Exception ignored) { }
        }
        return sum;
    }
}
