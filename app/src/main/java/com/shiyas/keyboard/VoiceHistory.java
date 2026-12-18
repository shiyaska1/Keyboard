package com.shiyas.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Keeps the last 10 recorded voice clips on disk, so a recording that failed to transcribe (or whose
 *  result was not wanted) can be replayed or re-sent later without speaking again. Newest first. */
public class VoiceHistory {
    private static final String PREFS = "kb";
    private static final String KEY = "voiceHistory";   // "name|timestamp" lines, newest first
    private static final int MAX = 10;

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "voices");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Copies the just-recorded file into permanent storage (the original is a cache file and may be
     *  reused for the next recording). Returns the new file, or null if the copy failed. */
    static File add(Context c, File src) {
        try {
            String name = "v" + System.currentTimeMillis() + ".aac";
            File dst = new File(dir(c), name);
            byte[] buf = new byte[8192];
            int n;
            try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            List<String[]> all = load(c);
            all.add(0, new String[]{name, String.valueOf(System.currentTimeMillis())});
            while (all.size() > MAX) {
                String[] drop = all.remove(all.size() - 1);
                new File(dir(c), drop[0]).delete();
            }
            save(c, all);
            return dst;
        } catch (IOException e) {
            return null;
        }
    }

    static List<String[]> load(Context c) {
        List<String[]> out = new ArrayList<>();
        String s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        if (s.isEmpty()) return out;
        for (String part : s.split("\n")) {
            int i = part.indexOf('|');
            if (i > 0) out.add(new String[]{part.substring(0, i), part.substring(i + 1)});
        }
        return out;
    }

    private static void save(Context c, List<String[]> all) {
        StringBuilder sb = new StringBuilder();
        for (String[] e : all) sb.append(e[0]).append('|').append(e[1]).append('\n');
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, sb.toString()).apply();
    }

    static void remove(Context c, String name) {
        List<String[]> all = load(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i)[0].equals(name)) all.remove(i);
        save(c, all);
        new File(dir(c), name).delete();
    }
}
