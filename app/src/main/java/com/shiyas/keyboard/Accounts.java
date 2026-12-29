package com.shiyas.keyboard;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A small cash book kept inside the keyboard app itself: Payment and Receipt vouchers (reason,
 *  amount, GPay/Cash), with a month report that totals them against the running balance. */
final class Accounts {
    private static final String KEY = "accounts";

    private Accounts() { }

    static final class Entry {
        boolean receipt;     // true = money in, false = money out
        String reason, mode; // mode is "Cash" or "GPay"
        double amount;
        long time;
    }

    static List<Entry> load(Context c) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry();
                e.receipt = o.optBoolean("r");
                e.reason = o.optString("why");
                e.mode = o.optString("mode", "Cash");
                e.amount = o.optDouble("amt", 0);
                e.time = o.optLong("t", System.currentTimeMillis());
                out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static void save(Context c, List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) {
                a.put(new JSONObject().put("r", e.receipt).put("why", e.reason)
                        .put("mode", e.mode).put("amt", e.amount).put("t", e.time));
            }
        } catch (Exception ignored) { }
        c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply();
    }

    static void add(Context c, Entry e) {
        List<Entry> l = load(c);
        l.add(e);
        save(c, l);
    }

    /** Replaces the entry at this position in the full (unfiltered) list - the caller must pass
     *  the same index load() gave it, not a position inside some other filtered view of the list. */
    static void update(Context c, int index, Entry e) {
        List<Entry> l = load(c);
        if (index >= 0 && index < l.size()) { l.set(index, e); save(c, l); }
    }

    static void remove(Context c, int index) {
        List<Entry> l = load(c);
        if (index >= 0 && index < l.size()) { l.remove(index); save(c, l); }
    }

    /** The running balance of every entry strictly before this moment - receipts add, payments
     *  subtract - so a month's report can show where the balance stood when the month opened. */
    static double balanceBefore(List<Entry> all, long time) {
        double bal = 0;
        for (Entry e : all) if (e.time < time) bal += e.receipt ? e.amount : -e.amount;
        return bal;
    }
}
