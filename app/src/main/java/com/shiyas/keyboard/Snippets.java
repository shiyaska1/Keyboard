package com.shiyas.keyboard;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Saved title + content pairs, kept in SharedPreferences as JSON. */
final class Snippets {
    private static final String KEY = "snips";

    private Snippets() { }

    static List<String[]> load(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new String[]{o.optString("t"), o.optString("c")});
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void save(Context c, List<String[]> list) {
        JSONArray a = new JSONArray();
        try {
            for (String[] s : list) a.put(new JSONObject().put("t", s[0]).put("c", s[1]));
        } catch (Exception ignored) { }
        c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply();
    }

    static void add(Context c, String title, String content) {
        List<String[]> l = load(c);
        l.add(0, new String[]{title, content});
        save(c, l);
    }

    static void remove(Context c, int index) {
        List<String[]> l = load(c);
        if (index >= 0 && index < l.size()) { l.remove(index); save(c, l); }
    }
}
