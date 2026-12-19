package com.shiyas.keyboard;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A small name+number book kept inside the keyboard app itself (not Android's own Contacts),
 *  so Call/WhatsApp are one tap away without leaving the field being typed into. */
final class Directory {
    private static final String KEY = "directory";

    private Directory() { }

    static List<String[]> load(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new String[]{o.optString("n"), o.optString("p")});
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static void save(Context c, List<String[]> list) {
        JSONArray a = new JSONArray();
        try {
            for (String[] s : list) a.put(new JSONObject().put("n", s[0]).put("p", s[1]));
        } catch (Exception ignored) { }
        c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply();
    }

    static void add(Context c, String name, String phone) {
        List<String[]> l = load(c);
        l.add(0, new String[]{name, phone});
        save(c, l);
    }

    static void remove(Context c, int index) {
        List<String[]> l = load(c);
        if (index >= 0 && index < l.size()) { l.remove(index); save(c, l); }
    }
}
