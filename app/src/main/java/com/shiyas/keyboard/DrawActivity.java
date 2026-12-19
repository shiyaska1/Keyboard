package com.shiyas.keyboard;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** A simple finger-drawing canvas: keyboard hides, this opens full screen, draw, then Save sends
 *  the picture to the gallery as a PNG and - when the field being typed into accepts a picture
 *  (e.g. a WhatsApp chat box) - inserts it there directly. */
public class DrawActivity extends Activity {
    private DrawView canvas;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        canvas = new DrawView(this);
        root.addView(canvas, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout colors = new LinearLayout(this);
        colors.setOrientation(LinearLayout.HORIZONTAL);
        colors.setGravity(Gravity.CENTER);
        int[] palette = {0xFF000000, 0xFFE5342A, 0xFF2F6FED, 0xFF1E9E4A, 0xFFE8A200};
        for (int c : palette) colors.addView(colorDot(c));
        root.addView(colors, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(barBtn("Clear", v -> canvas.clear()));
        bar.addView(barBtn("Cancel", v -> finish()));
        bar.addView(barBtn("Save", v -> save()));
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        setContentView(root);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private View colorDot(int color) {
        TextView dot = new TextView(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        dot.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        dot.setLayoutParams(lp);
        dot.setOnClickListener(v -> canvas.setColor(color));
        return dot;
    }

    private TextView barBtn(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFF2F6FED);
        g.setCornerRadius(dp(6));
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    private void save() {
        Bitmap bmp = canvas.export();
        if (bmp == null) { Toast.makeText(this, "Nothing drawn", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            Uri uri = saveToGallery(bmp);
            runOnUiThread(() -> {
                if (uri == null) {
                    Toast.makeText(this, "Could not save the drawing", Toast.LENGTH_SHORT).show();
                } else if (Build.VERSION.SDK_INT >= 29) {
                    // A MediaStore content:// Uri can be safely shared into another app's field.
                    KeyboardService.deliverImage(uri);
                } else {
                    // Older Android: a bare file Uri can't be safely handed to another app here
                    // (FileUriExposedException), so just confirm the gallery save.
                    Toast.makeText(this, "Saved to the gallery", Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        }).start();
    }

    @SuppressWarnings("deprecation")
    private Uri saveToGallery(Bitmap bmp) {
        try {
            String name = "DRAW_" + System.currentTimeMillis() + ".png";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RedPencil");
                Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) return null;
                try (OutputStream o = getContentResolver().openOutputStream(u)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, o); }
                return u;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "RedPencil");
                dir.mkdirs();
                File f = new File(dir, name);
                try (FileOutputStream o = new FileOutputStream(f)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, o); }
                android.media.MediaScannerConnection.scanFile(this, new String[]{f.getAbsolutePath()}, null, null);
                return Uri.fromFile(f);
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Finger-drawing surface: a list of colored paths, redrawn on every stroke. */
    private static class DrawView extends View {
        private final java.util.List<Path> paths = new java.util.ArrayList<>();
        private final java.util.List<Integer> colors = new java.util.ArrayList<>();
        private Path current;
        private int color = Color.BLACK;
        private Bitmap backing;
        private Canvas backingCanvas;

        DrawView(android.content.Context c) {
            super(c);
            setBackgroundColor(Color.WHITE);
        }

        void setColor(int c) { color = c; }

        void clear() {
            paths.clear();
            colors.clear();
            if (backingCanvas != null) backingCanvas.drawColor(Color.WHITE);
            invalidate();
        }

        Bitmap export() {
            return backing;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) {
                backing = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                backingCanvas = new Canvas(backing);
                backingCanvas.drawColor(Color.WHITE);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    current = new Path();
                    current.moveTo(x, y);
                    paths.add(current);
                    colors.add(color);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (current != null) current.lineTo(x, y);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (current != null && backingCanvas != null) {
                        Paint p = strokePaint(color);
                        backingCanvas.drawPath(current, p);
                    }
                    current = null;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private Paint strokePaint(int c) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(8f);
            return p;
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (backing != null) c.drawBitmap(backing, 0, 0, null);
            if (current != null) c.drawPath(current, strokePaint(color));
        }
    }
}
