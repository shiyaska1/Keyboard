package com.shiyas.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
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

/** Pick a photo from the gallery, read its text on-device (ML Kit, no API key, no network),
 *  then let the user correct it before it goes into the keyboard's editable preview box. */
public class OcrActivity extends Activity {
    private static final int REQ_PICK = 501;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) {
            finish();
            return;
        }
        Uri uri = data.getData();
        Bitmap bmp = decodeDownsampled(uri);
        if (bmp == null) {
            Toast.makeText(this, "Could not open that image", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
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
                    KeyboardService.deliverOcrText(box.getText().toString());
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
