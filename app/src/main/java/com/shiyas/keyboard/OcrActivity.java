package com.shiyas.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        if (in != null && Intent.ACTION_SEND.equals(in.getAction())) {
            // Launched from another app's Share sheet (Gallery/Files/WhatsApp...) - the image is
            // already picked, so skip straight to recognizing it instead of asking camera-or-gallery.
            Uri shared = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (shared == null) { Toast.makeText(this, "No image received", Toast.LENGTH_SHORT).show(); finish(); return; }
            Bitmap bmp = decodeDownsampled(shared);
            if (bmp == null) { Toast.makeText(this, "Could not open that image", Toast.LENGTH_SHORT).show(); finish(); return; }
            recognize(bmp);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Read text from...")
                .setItems(new CharSequence[]{"Scanner (camera)", "Gallery"}, (d, which) -> {
                    if (which == 0) openCamera(); else openGallery();
                })
                .setOnCancelListener(d -> finish())
                .show();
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
                .addOnSuccessListener(this::showResult)
                .addOnFailureListener(e -> {
                    Toast.makeText(this, "Could not read text from the image", Toast.LENGTH_SHORT).show();
                    finish();
                });
    }

    private void showResult(Text result) {
        String text = result.getText();
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "No text found in that image", Toast.LENGTH_SHORT).show();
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
