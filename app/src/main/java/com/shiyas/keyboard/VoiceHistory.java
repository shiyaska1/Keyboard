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
            all.add(0, new String[]{name, String.valueOf(System.currentTimeMillis()), "", "", ""});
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

    /** Each entry: {fileName, timestamp, title, note, text}. Title/note are empty until the user sets them,
     *  text until the recording has been transcribed. */
    static List<String[]> load(Context c) {
        List<String[]> out = new ArrayList<>();
        String s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        if (s.isEmpty()) return out;
        for (String part : s.split("\n")) {
            String[] f = part.split("\\|", -1);
            if (f.length >= 2) out.add(new String[]{f[0], f[1], f.length >= 3 ? f[2] : "", f.length >= 4 ? f[3] : "", f.length >= 5 ? f[4] : ""});
        }
        return out;
    }

    private static void save(Context c, List<String[]> all) {
        StringBuilder sb = new StringBuilder();
        for (String[] e : all) {
            String title = e.length >= 3 && e[2] != null ? e[2].replace('|', ' ').replace('\n', ' ') : "";
            String note = e.length >= 4 && e[3] != null ? e[3].replace('|', ' ').replace('\n', ' ') : "";
            String text = e.length >= 5 && e[4] != null ? e[4].replace('|', ' ').replace('\n', ' ') : "";
            sb.append(e[0]).append('|').append(e[1]).append('|').append(title).append('|').append(note).append('|').append(text).append('\n');
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, sb.toString()).apply();
    }

    static void remove(Context c, String name) {
        List<String[]> all = load(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i)[0].equals(name)) all.remove(i);
        save(c, all);
        new File(dir(c), name).delete();
    }

    static void setTitle(Context c, String name, String title) {
        List<String[]> all = load(c);
        for (String[] e : all) if (e[0].equals(name)) { e[2] = title; break; }
        save(c, all);
    }

    static void setText(Context c, String name, String text) {
        List<String[]> all = load(c);
        for (String[] e : all) if (e[0].equals(name)) { e[4] = text; break; }
        save(c, all);
    }

    static void setNote(Context c, String name, String note) {
        List<String[]> all = load(c);
        for (String[] e : all) if (e[0].equals(name)) { e[3] = note; break; }
        save(c, all);
    }
}
