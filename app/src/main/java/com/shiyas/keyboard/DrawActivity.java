package com.shiyas.keyboard;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import java.io.InputStream;
import java.io.OutputStream;

/** A simple finger-drawing canvas: keyboard hides, this opens full screen, draw, then Save sends
 *  the picture to the gallery as a PNG and - when the field being typed into accepts a picture
 *  (e.g. a WhatsApp chat box) - inserts it there directly. "Photo" loads a gallery picture to mark. */
public class DrawActivity extends Activity {
    private static final int REQ_PHOTO = 601;
    static final String EXTRA_PHOTO_URI = "photoUri";    // a picture shared in from another app (e.g. WhatsApp)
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
        bar.addView(barBtn("Photo", v -> pickPhoto()));
        TextView clearBtn = barBtn("Clear", v -> canvas.clearOrUndo());
        canvas.clearBtn = clearBtn;
        bar.addView(clearBtn);
        bar.addView(barBtn("Cancel", v -> finish()));
        bar.addView(barBtn("Insert", v -> save()));
        bar.addView(barBtn("Upload", v -> upload()));
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        setContentView(root);

        Uri shared = getIntent() != null ? getIntent().getParcelableExtra(EXTRA_PHOTO_URI) : null;
        if (shared != null) loadSharedPhoto(shared);
    }

    /** A photo shared in from another app (e.g. WhatsApp) - same decode path as picking one from
     *  the gallery, just already handed to us instead of asked for. */
    private void loadSharedPhoto(Uri uri) {
        String mime = getContentResolver().getType(uri);
        new Thread(() -> {
            Bitmap b = loadPhoto(uri);
            runOnUiThread(() -> {
                if (b == null) Toast.makeText(this, "Could not open that image", Toast.LENGTH_SHORT).show();
                else {
                    canvas.setPhoto(b);
                    photoIsJpeg = "image/jpeg".equals(mime);
                }
            });
        }).start();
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
        t.setTextSize(13);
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

    /** Pick a gallery picture to draw marks on. */
    private void pickPhoto() {
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
        } else {
            pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
        }
        try {
            startActivityForResult(pick, REQ_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, "No gallery app found", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final String mime = getContentResolver().getType(uri);
        new Thread(() -> {
            Bitmap b = loadPhoto(uri);
            runOnUiThread(() -> {
                if (b == null) Toast.makeText(this, "Could not open that image", Toast.LENGTH_SHORT).show();
                else {
                    canvas.setPhoto(b);
                    photoIsJpeg = "image/jpeg".equals(mime);
                }
            });
        }).start();
    }

    /** Decode a photo upright and no larger than about 2000 px. */
    private Bitmap loadPhoto(Uri uri) {
        final int max = 2000;
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                return android.graphics.ImageDecoder.decodeBitmap(
                        android.graphics.ImageDecoder.createSource(getContentResolver(), uri), (dec, info, src) -> {
                            dec.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                            float k = max / (float) Math.max(w, h);
                            if (k < 1) dec.setTargetSize(Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)));
                        });
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > max) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap b;
            try (InputStream in = getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
            if (b == null) return null;
            int turn = 0;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                int e = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                turn = e == 6 ? 90 : e == 3 ? 180 : e == 8 ? 270 : 0;
            } catch (Exception ignored) { }
            if (turn == 0) return b;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(turn);
            return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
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
                    if (!KeyboardService.deliverImage(uri))
                        Toast.makeText(this, "Saved to the gallery", Toast.LENGTH_SHORT).show();
                } else {
                    // Older Android: a bare file Uri can't be safely handed to another app here
                    // (FileUriExposedException), so just confirm the gallery save.
                    Toast.makeText(this, "Saved to the gallery", Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        }).start();
    }

    private boolean photoIsJpeg;
    private boolean uploading;

    /** Sends the picture to the upload page from Settings and types its link into the box.
     *  A JPG photo goes up as 1.jpg, anything else as 1.png. */
    private void upload() {
        if (uploading) return;
        android.content.SharedPreferences p = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        String url = p.getString(Uploader.KEY_URL, Uploader.DEFAULT_URL), key = p.getString(Uploader.KEY_KEY, "");
        if (url.isEmpty() || key.isEmpty()) {
            Toast.makeText(this, "Enter the upload URL and key in the keyboard app first", Toast.LENGTH_LONG).show();
            return;
        }
        // a photo with no marks goes up at its own size, not the size of the screen
        Bitmap bmp = canvas.unmarkedPhoto() != null ? canvas.unmarkedPhoto() : canvas.export();
        if (bmp == null) { Toast.makeText(this, "Nothing drawn", Toast.LENGTH_SHORT).show(); return; }
        boolean jpeg = canvas.hasPhoto() && photoIsJpeg;
        uploading = true;
        Toast.makeText(this, "Uploading...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            bmp.compress(jpeg ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG, 90, out);
            String link = null, error = null;
            try {
                link = Uploader.upload(url, key, jpeg ? "1.jpg" : "1.png", out.toByteArray());
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String done = link, failed = error;
            runOnUiThread(() -> {
                uploading = false;
                if (done == null) {      // the window stays open, so the drawing is not lost
                    Toast.makeText(this, "Upload failed: " + failed, Toast.LENGTH_LONG).show();
                    return;
                }
                if (!KeyboardService.deliverText(done)) {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("link", done));
                    Toast.makeText(this, "Uploaded - link copied", Toast.LENGTH_LONG).show();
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
        private Bitmap photo;
        private android.graphics.Rect photoRect;     // where the photo sits on the canvas

        DrawView(android.content.Context c) {
            super(c);
            setBackgroundColor(Color.WHITE);
        }

        void setColor(int c) { color = c; }

        TextView clearBtn;
        private final java.util.List<Path> clearedPaths = new java.util.ArrayList<>();
        private final java.util.List<Integer> clearedColors = new java.util.ArrayList<>();

        /** Clear wipes the marks; the button then reads Undo and brings them back. */
        void clearOrUndo() {
            if (!clearedPaths.isEmpty()) {
                paths.addAll(clearedPaths);
                colors.addAll(clearedColors);
                forgetCleared();
            } else if (!paths.isEmpty()) {
                clearedPaths.addAll(paths);
                clearedColors.addAll(colors);
                paths.clear();
                colors.clear();
                clearBtn.setText("Undo");
            }
            repaint();
        }

        private void forgetCleared() {
            clearedPaths.clear();
            clearedColors.clear();
            clearBtn.setText("Clear");
        }

        /** Put a photo under the drawing; marks default to red so they show up on it. */
        void setPhoto(Bitmap b) {
            photo = b;
            if (color == Color.BLACK) color = 0xFFE5342A;
            repaint();
        }

        /** Rebuild the picture: white, then the photo fitted to the middle, then every stroke. */
        private void repaint() {
            if (backingCanvas == null) return;
            backingCanvas.drawColor(Color.WHITE);
            photoRect = null;
            if (photo != null) {
                int w = backing.getWidth(), h = backing.getHeight();
                float k = Math.min(w / (float) photo.getWidth(), h / (float) photo.getHeight());
                int pw = Math.max(1, Math.round(photo.getWidth() * k)), ph = Math.max(1, Math.round(photo.getHeight() * k));
                int l = Math.max(0, (w - pw) / 2), t = Math.max(0, (h - ph) / 2);
                photoRect = new android.graphics.Rect(l, t, Math.min(w, l + pw), Math.min(h, t + ph));
                backingCanvas.drawBitmap(photo, null, photoRect, new Paint(Paint.FILTER_BITMAP_FLAG));
            }
            for (int i = 0; i < paths.size(); i++) backingCanvas.drawPath(paths.get(i), strokePaint(colors.get(i)));
            invalidate();
        }

        boolean hasPhoto() { return photo != null; }

        Bitmap unmarkedPhoto() { return paths.isEmpty() ? photo : null; }

        Bitmap export() {
            if (backing == null || (paths.isEmpty() && photo == null)) return null;
            if (photoRect == null) return backing;
            return Bitmap.createBitmap(backing, photoRect.left, photoRect.top, photoRect.width(), photoRect.height());
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) {
                backing = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                backingCanvas = new Canvas(backing);
                repaint();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    forgetCleared();
                    current = new Path();
                    current.moveTo(x, y);
                    current.lineTo(x + 0.1f, y);   // so a single touch leaves a dot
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
