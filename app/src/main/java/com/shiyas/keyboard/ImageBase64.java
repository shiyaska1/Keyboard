package com.shiyas.keyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Turns a picked image into a Base64 string small enough to type into a text field. */
final class ImageBase64 {
    private ImageBase64() { }

    static String convert(Context c, Uri u, boolean dataUri) throws IOException {
        byte[] raw;
        try (InputStream in = c.getContentResolver().openInputStream(u); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("Cannot open the image");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 40_000_000) throw new IOException("Image is too large");
            }
            raw = bo.toByteArray();
        }
        String mime = c.getContentResolver().getType(u);
        if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
        byte[] out = raw;
        if (raw.length > 250_000) {                       // keep the pasted text manageable
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
            boolean png = mime.equals("image/png");
            int dim = 1280;
            while (true) {
                int sample = 1;
                while (Math.max(bounds.outWidth, bounds.outHeight) / sample > dim * 2) sample *= 2;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                Bitmap bm = BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
                if (bm == null) throw new IOException("Not a readable image");
                float s = Math.min(1f, (float) dim / Math.max(bm.getWidth(), bm.getHeight()));
                if (s < 1f) bm = Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * s), Math.round(bm.getHeight() * s), true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 85, bo);
                out = bo.toByteArray();
                mime = png ? "image/png" : "image/jpeg";
                if (out.length * 4L / 3 <= 500_000 || dim <= 200) break;
                dim = dim * 3 / 4;
            }
        }
        String b64 = Base64.encodeToString(out, Base64.NO_WRAP);
        return dataUri ? "data:" + mime + ";base64," + b64 : b64;
    }
}
