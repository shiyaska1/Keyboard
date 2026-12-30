package com.shiyas.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.webkit.MimeTypeMap;
import android.widget.EditText;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.IOException;
import java.io.InputStream;

/** Scan a page with the camera, or pick a photo from the gallery; either way its text is read
 *  on-device (ML Kit, no API key, no network), then the user can correct it before it goes into
 *  the keyboard's editable preview box. */
public class OcrActivity extends Activity {
    private static final int REQ_PICK = 501;
    private static final int REQ_CAM = 502;
    private static final int REQ_SCREEN = 503;
    static final String EXTRA_RESULT_TEXT = "resultText";   // ScreenCaptureService re-opens this activity with the text already read

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        String already = in == null ? null : in.getStringExtra(EXTRA_RESULT_TEXT);
        if (already != null) { showResult(already); return; }
        if (in != null && Intent.ACTION_SEND.equals(in.getAction())) {
            // Launched from another app's Share sheet (Gallery/Files/WhatsApp...). An image goes to
            // the paint screen so it can be marked up and uploaded by hand; anything else (a
            // WhatsApp document, a PDF...) is not something to draw on, so it is uploaded straight
            // away with no screen shown at all.
            Uri shared = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (shared == null) { Toast.makeText(this, "Nothing received", Toast.LENGTH_SHORT).show(); finish(); return; }
            String mime = in.getType();
            if (mime != null && mime.startsWith("image/")) {
                Intent d = new Intent(this, DrawActivity.class);
                d.putExtra(DrawActivity.EXTRA_PHOTO_URI, shared);
                startActivity(d);
                finish();
                return;
            }
            uploadShared(shared, mime);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Read text from...")
                .setItems(new CharSequence[]{"Scanner (camera)", "Gallery", "Screen (behind the keyboard)"}, (d, which) -> {
                    if (which == 0) openCamera(); else if (which == 1) openGallery(); else openScreenCapture();
                })
                .setOnCancelListener(d -> finish())
                .show();
    }

    /** The actual capture happens in ScreenCaptureService, not here - a MediaProjection has to live
     *  in a foreground service, and this activity needs to finish() (so its own window stops covering
     *  the real screen) before the frame that matters can be grabbed. */
    private void openScreenCapture() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm == null) { Toast.makeText(this, "Screen capture is not available", Toast.LENGTH_SHORT).show(); finish(); return; }
        try {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SCREEN);
        } catch (Exception e) {
            Toast.makeText(this, "Could not request screen capture", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void openGallery() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
        }
        try {
            startActivityForResult(pick, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "No gallery app found", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    /** No EXTRA_OUTPUT, so the camera app hands back a small preview bitmap in the result instead of
     *  a file Uri - good enough for OCR, and avoids needing a FileProvider for this feature. */
    private void openCamera() {
        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        try {
            startActivityForResult(cam, REQ_CAM);
        } catch (Exception e) {
            Toast.makeText(this, "No camera app found", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCREEN) {
            if (resultCode != RESULT_OK || data == null) {
                Toast.makeText(this, "Screen capture was not granted", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            Intent svc = new Intent(this, ScreenCaptureService.class);
            svc.putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode);
            svc.putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
            finish();   // get our own window out of the way so the service captures the real screen, not this dialog
            return;
        }
        if (resultCode != RESULT_OK || data == null) { finish(); return; }
        if (requestCode == REQ_PICK) {
            if (data.getData() == null) { finish(); return; }
            Bitmap bmp = decodeDownsampled(data.getData());
            if (bmp == null) {
                Toast.makeText(this, "Could not open that image", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            recognize(bmp);
        } else if (requestCode == REQ_CAM) {
            Object extra = data.getExtras() != null ? data.getExtras().get("data") : null;
            if (!(extra instanceof Bitmap)) {
                Toast.makeText(this, "Could not read the photo", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            recognize((Bitmap) extra);
        } else {
            finish();
        }
    }

    private void recognize(Bitmap bmp) {
        Toast.makeText(this, "Reading text...", Toast.LENGTH_SHORT).show();
        TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        InputImage image = InputImage.fromBitmap(bmp, 0);
        recognizer.process(image)
                .addOnSuccessListener(result -> showResult(result.getText()))
                .addOnFailureListener(e -> {
                    Toast.makeText(this, "Could not read text from the image", Toast.LENGTH_SHORT).show();
                    finish();
                });
    }

    private void showResult(String text) {
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "No text found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        final EditText box = new EditText(this);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        box.setMinLines(4);
        box.setMaxLines(12);
        box.setText(text);
        box.setSelection(box.getText().length());
        int pad = (int) (16 * getResources().getDisplayMetrics().density + 0.5f);
        box.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle("Recognized text - correct if needed")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("Use this text", (d, w) -> {
                    String finalText = box.getText().toString();
                    boolean delivered = KeyboardService.deliverOcrText(finalText);
                    // Also always copy to the clipboard - the keyboard may not be the active input
                    // right now (e.g. when opened via Share from Gallery/WhatsApp), so this is the
                    // one path that always works: paste it in wherever is needed next.
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Recognized text", finalText));
                    Toast.makeText(this, delivered ? "Copied, and added to the keyboard" : "Copied to clipboard", Toast.LENGTH_SHORT).show();
                    finish();
                })
                .setNegativeButton("Cancel", (d, w) -> finish())
                .show();
    }

    private static final long NAME_RESET_MS = 60000;      // a share within this long after the last one gets name "2" instead of "1"
    private static final String KEY_LAST_SHARE_UPLOAD = "lastShareUploadTime";

    /** Uploads whatever was shared as-is (no screen, no editing) and types the link into the
     *  keyboard. The server keeps only one file at a time per name, so a second share arriving
     *  within a minute of the first is named "2.ext" instead of overwriting "1.ext" before the
     *  first link has likely even been used; after that gap it goes back to "1.ext". */
    private void uploadShared(Uri uri, String mime) {
        android.content.SharedPreferences p = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        String url = p.getString(Uploader.KEY_URL, Uploader.DEFAULT_URL), key = p.getString(Uploader.KEY_KEY, "");
        if (url.isEmpty() || key.isEmpty()) {
            Toast.makeText(this, "Enter the upload URL and key in the keyboard app first", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        long now = System.currentTimeMillis();
        long last = p.getLong(KEY_LAST_SHARE_UPLOAD, 0);
        String slot = (now - last) < NAME_RESET_MS ? "2" : "1";
        p.edit().putLong(KEY_LAST_SHARE_UPLOAD, now).apply();
        String name = slot + "." + extensionFor(uri, mime);
        Toast.makeText(this, "Uploading...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            byte[] data;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("could not open the shared file");
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                data = out.toByteArray();
            } catch (IOException e) {
                runOnUiThread(() -> { Toast.makeText(this, "Could not read that file", Toast.LENGTH_LONG).show(); finish(); });
                return;
            }
            String link = null, error = null;
            try {
                link = Uploader.upload(url, key, name, data);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String done = link, failed = error;
            runOnUiThread(() -> {
                if (done == null) {
                    Toast.makeText(this, "Upload failed: " + failed, Toast.LENGTH_LONG).show();
                } else if (!KeyboardService.deliverText(done)) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("link", done));
                    Toast.makeText(this, "Uploaded - link copied", Toast.LENGTH_LONG).show();
                }
                finish();
            });
        }).start();
    }

    /** The real file name (if the content provider offers one) wins over guessing from the mime
     *  type, since "document" mime types are often generic (application/octet-stream). */
    private String extensionFor(Uri uri, String mime) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) {
                    String dn = c.getString(i);
                    int dot = dn == null ? -1 : dn.lastIndexOf('.');
                    if (dot > 0 && dot < dn.length() - 1) return dn.substring(dot + 1).toLowerCase();
                }
            }
        } catch (Exception ignored) { }
        String ext = mime == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        return ext != null ? ext : "bin";
    }

    /** Keeps memory use sane for a camera-resolution photo; OCR needs no more than this. */
    private Bitmap decodeDownsampled(Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            int sample = 1;
            while (bounds.outWidth / sample > 2000 || bounds.outHeight / sample > 2000) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                return BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (IOException | SecurityException e) {
            return null;
        }
    }
}
