package com.shiyas.keyboard;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Saved snippets (title, content, attached files). The list is JSON in SharedPreferences; each
 *  attached file is a private copy in files/snipfiles, so it stays even if the original is deleted. */
final class Snippets {
    private static final String KEY = "snips";
    static final long MAX_FILE = 20L * 1024 * 1024;

    static final class Att {
        String id = newId(), name = "file", mime = "application/octet-stream", link = "";
    }

    static final class Item {
        String id = newId(), title = "", content = "";
        String location = "";     // "lat,lng", or empty if none attached
        final List<Att> files = new ArrayList<>();
    }

    private Snippets() { }

    static String newId() { return UUID.randomUUID().toString().replace("-", ""); }

    /** Only ids made by newId() name a file, so nothing from a backup can point outside the folder. */
    static boolean validId(String id) { return id != null && id.matches("[0-9a-f]{32}"); }

    static File file(Context c, String id) {
        File dir = new File(c.getFilesDir(), "snipfiles");
        dir.mkdirs();
        return new File(dir, id);
    }

    static List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        boolean upgraded = false;
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                if (validId(o.optString("id"))) it.id = o.optString("id"); else upgraded = true;
                it.title = o.optString("t");
                it.content = o.optString("c");
                it.location = o.optString("loc");
                JSONArray f = o.optJSONArray("f");
                for (int j = 0; f != null && j < f.length(); j++) {
                    JSONObject x = f.getJSONObject(j);
                    if (!validId(x.optString("id"))) continue;
                    Att at = new Att();
                    at.id = x.optString("id");
                    at.name = x.optString("n", "file");
                    at.mime = x.optString("m", at.mime);
                    at.link = x.optString("u");
                    it.files.add(at);
                }
                out.add(it);
            }
        } catch (Exception ignored) { }
        if (upgraded) save(c, out);     // snippets saved by older versions have no id yet
        return out;
    }

    static void save(Context c, List<Item> list) {
        JSONArray a = new JSONArray();
        try {
            for (Item s : list) {
                JSONArray f = new JSONArray();
                for (Att x : s.files)
                    f.put(new JSONObject().put("id", x.id).put("n", x.name).put("m", x.mime).put("u", x.link));
                a.put(new JSONObject().put("id", s.id).put("t", s.title).put("c", s.content).put("loc", s.location).put("f", f));
            }
        } catch (Exception ignored) { }
        c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply();
    }

    static Item find(Context c, String id) {
        for (Item it : load(c)) if (it.id.equals(id)) return it;
        return null;
    }

    /** Replaces the snippet with the same id, or puts a new one on top. */
    static void put(Context c, Item item) {
        List<Item> l = load(c);
        for (int i = 0; i < l.size(); i++)
            if (l.get(i).id.equals(item.id)) { l.set(i, item); save(c, l); return; }
        l.add(0, item);
        save(c, l);
    }

    static void add(Context c, String title, String content) {
        Item it = new Item();
        it.title = title;
        it.content = content;
        put(c, it);
    }

    static void remove(Context c, String id) {
        List<Item> l = load(c);
        for (int i = 0; i < l.size(); i++) {
            if (!l.get(i).id.equals(id)) continue;
            for (Att x : l.get(i).files) file(c, x.id).delete();
            l.remove(i);
            save(c, l);
            return;
        }
    }

    /** Copies a picked file into the app. */
    static Att attach(Context c, Uri uri) throws IOException {
        ContentResolver cr = c.getContentResolver();
        Att at = new Att();
        try (Cursor q = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) at.name = q.getString(0);
        }
        at.name = at.name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        String mime = cr.getType(uri);
        if (mime == null) {
            int dot = at.name.lastIndexOf('.');
            if (dot >= 0) mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(at.name.substring(dot + 1).toLowerCase());
        }
        if (mime != null) at.mime = mime;
        File to = file(c, at.id);
        boolean done = false;
        try (InputStream in = cr.openInputStream(uri); OutputStream out = new FileOutputStream(to)) {
            if (in == null) throw new IOException("cannot open that file");
            byte[] buf = new byte[65536];
            long size = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                size += n;
                if (size > MAX_FILE) throw new IOException("the file is bigger than 20 MB");
                out.write(buf, 0, n);
            }
            done = true;
        } finally {
            if (!done) to.delete();
        }
        return at;
    }
}
