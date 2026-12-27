package com.shiyas.keyboard;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Lets another app read one attached file, only when we hand it that file's address (share, send). */
public class FileShare extends ContentProvider {

    static Uri uri(Context c, Snippets.Att a) {
        return new Uri.Builder().scheme("content").authority(c.getPackageName() + ".files")
                .appendPath(a.id).appendPath(a.name).appendQueryParameter("type", a.mime).build();
    }

    private File file(Uri uri) throws FileNotFoundException {
        List<String> p = uri.getPathSegments();
        if (p.size() != 2 || !Snippets.validId(p.get(0))) throw new FileNotFoundException();
        File f = Snippets.file(getContext(), p.get(0));
        if (!f.isFile()) throw new FileNotFoundException();
        return f;
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("read only");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        String t = uri.getQueryParameter("type");
        return t == null ? "application/octet-stream" : t;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor out = new MatrixCursor(cols);
        try {
            File f = file(uri);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = uri.getLastPathSegment();
                else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
            }
            out.addRow(row);
        } catch (FileNotFoundException ignored) { }
        return out;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
