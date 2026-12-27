package com.shiyas.keyboard;

import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Download, share and upload for a file attached to a snippet. */
final class FileActions {
    private FileActions() { }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    /** Copies the file to the phone's Downloads folder. */
    static void download(Context c, Snippets.Att a) throws IOException {
        File from = Snippets.file(c, a.id);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, a.name);
            cv.put(MediaStore.Downloads.MIME_TYPE, a.mime);
            Uri to = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (to == null) throw new IOException("could not create the file");
            try (InputStream in = new FileInputStream(from); OutputStream out = c.getContentResolver().openOutputStream(to)) {
                copy(in, out);
            }
        } else {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            dir.mkdirs();
            File to = new File(dir, a.name);
            for (int i = 2; to.exists(); i++) to = new File(dir, i + "-" + a.name);
            try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
                copy(in, out);
            }
        }
    }

    /** packageName limits it to one app; null shows the usual chooser. */
    static Intent shareIntent(Context c, Snippets.Att a, String packageName) {
        Uri uri = FileShare.uri(c, a);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(a.mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(ClipData.newRawUri(a.name, uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (packageName != null) send.setPackage(packageName);
        else send = Intent.createChooser(send, "Share " + a.name);
        send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return send;
    }

    /** Blocking; call from a background thread. Returns the link. */
    static String upload(Context c, Snippets.Att a) throws IOException {
        SharedPreferences p = c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        String url = p.getString(Uploader.KEY_URL, Uploader.DEFAULT_URL).trim();
        String key = p.getString(Uploader.KEY_KEY, "").trim();
        if (url.isEmpty() || key.isEmpty()) throw new IOException("set the upload URL and key in the keyboard app");
        File from = Snippets.file(c, a.id);
        byte[] data = new byte[(int) from.length()];
        try (InputStream in = new FileInputStream(from)) {
            int at = 0, n;
            while (at < data.length && (n = in.read(data, at, data.length - at)) > 0) at += n;
        }
        // A few letters of the id in the name, so one upload never replaces another file on the server.
        String safe = a.name.replaceAll("[^A-Za-z0-9._-]", "_");
        int dot = safe.lastIndexOf('.');
        String tag = "-" + a.id.substring(0, 6);
        safe = dot > 0 ? safe.substring(0, dot) + tag + safe.substring(dot) : safe + tag;
        return Uploader.upload(url, key, safe, data);
    }

    /** Stores the link on the attachment, so the same file is not sent twice. */
    static void rememberLink(Context c, String snippetId, String attId, String link) {
        Snippets.Item it = Snippets.find(c, snippetId);
        if (it == null) return;
        for (Snippets.Att x : it.files) if (x.id.equals(attId)) x.link = link;
        Snippets.put(c, it);
    }
}
