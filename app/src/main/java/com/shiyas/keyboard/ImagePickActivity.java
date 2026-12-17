package com.shiyas.keyboard;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Invisible activity: lets the user pick an image, converts it to Base64 and hands it to the keyboard. */
public class ImagePickActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, 1);
        } catch (Exception e) {
            Toast.makeText(this, "No image picker found", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) { finish(); return; }
        final Uri u = data.getData();
        final boolean prefix = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean("dataUri", true);
        Toast.makeText(this, "Converting image...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String r = null;
            try { r = ImageBase64.convert(this, u, prefix); } catch (Throwable t) { /* reported below */ }
            final String out = r;
            runOnUiThread(() -> {
                if (out == null) Toast.makeText(this, "Could not convert the image", Toast.LENGTH_LONG).show();
                else KeyboardService.deliver(out);
                finish();
            });
        }).start();
    }
}
