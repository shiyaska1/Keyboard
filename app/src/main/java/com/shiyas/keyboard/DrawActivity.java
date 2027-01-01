package com.shiyas.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.pdf.PdfDocument;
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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** A finger-drawing notepad: keyboard hides, this opens full screen, draw on any of several pages
 *  (like the Handwriting pad's multi-screen notepad), then either Insert the current page straight
 *  into whatever field is being typed into, or Download/Upload every page together - as one tall
 *  PNG or as a proper multi-page PDF, the user's choice each time. "Photo" loads a gallery picture
 *  onto the current page to mark. */
public class DrawActivity extends Activity {
    private static final int REQ_PHOTO = 601;
    static final String EXTRA_PHOTO_URI = "photoUri";    // a picture shared in from another app (e.g. WhatsApp)
    private DrawView canvas;
    private TextView pageLabel;
    private TextView undoBtn, redoBtn;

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
        root.addView(colors, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));

        // Page navigation + per-page edit actions - small icons, kept deliberately compact (every
        // dp spent here is a dp less to draw on), same reasoning as the Handwriting pad's own
        // bottom row.
        LinearLayout pageRow = new LinearLayout(this);
        pageRow.setOrientation(LinearLayout.HORIZONTAL);
        pageRow.setGravity(Gravity.CENTER_VERTICAL);
        pageRow.addView(iconBtn("\u25C0", "Previous page", v -> { canvas.prevPage(); refreshPageUi(); }));
        pageLabel = new TextView(this);
        pageLabel.setGravity(Gravity.CENTER);
        pageLabel.setTextColor(Color.BLACK);
        pageLabel.setTextSize(12);
        pageRow.addView(pageLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        undoBtn = iconBtn("\u21B6", "Undo", v -> { canvas.undo(); refreshPageUi(); });
        pageRow.addView(undoBtn);
        redoBtn = iconBtn("\u21B7", "Redo", v -> { canvas.redo(); refreshPageUi(); });
        pageRow.addView(redoBtn);
        pageRow.addView(iconBtn("\uD83E\uDDF9", "Clear this page", v -> confirmClearPage()));
        pageRow.addView(iconBtn("\uD83D\uDDD1", "Delete this page", v -> confirmDeletePage()));
        // Next if there's already a later page, otherwise a fresh one - same "Next/New" idea as
        // the Handwriting pad's own page button, so moving through several pages doesn't mean a
        // separate blank one every tap.
        pageRow.addView(iconBtn("\u25B6", "Next / new page", v -> { canvas.nextOrNewPage(); refreshPageUi(); }));
        root.addView(pageRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(barBtn("Photo", v -> pickPhoto()));
        bar.addView(barBtn("Cancel", v -> finish()));
        bar.addView(barBtn("Insert", v -> save()));
        bar.addView(barBtn("Download", v -> downloadAll()));
        bar.addView(barBtn("Upload", v -> uploadAll()));
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));

        setContentView(root);
        refreshPageUi();

        Uri shared = getIntent() != null ? getIntent().getParcelableExtra(EXTRA_PHOTO_URI) : null;
        if (shared != null) loadSharedPhoto(shared);
    }

    /** Keeps the page counter and Undo/Redo enabled-state in step with the canvas. */
    private void refreshPageUi() {
        pageLabel.setText((canvas.currentIndex() + 1) + "/" + canvas.pageCount());
        undoBtn.setAlpha(canvas.canUndo() ? 1f : 0.35f);
        redoBtn.setAlpha(canvas.canRedo() ? 1f : 0.35f);
    }

    private void confirmClearPage() {
        if (!canvas.pageHasContent()) return;
        new AlertDialog.Builder(this)
                .setTitle("Clear this page?")
                .setMessage("The drawing and picture on this page will be removed.")
                .setPositiveButton("Clear", (d, w) -> { canvas.clearPage(); refreshPageUi(); })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDeletePage() {
        if (canvas.pageCount() == 1) { confirmClearPage(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Delete this page?")
                .setMessage("Page " + (canvas.currentIndex() + 1) + " of " + canvas.pageCount() + " will be removed. This can't be undone.")
                .setPositiveButton("Delete", (d, w) -> { canvas.deletePage(); refreshPageUi(); })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** A photo shared in from another app (e.g. WhatsApp) - same decode path as picking one from
     *  the gallery, just already handed to us instead of asked for. */
    private void loadSharedPhoto(Uri uri) {
        String mime = getContentResolver().getType(uri);
        new Thread(() -> {
            Bitmap b = loadPhoto(uri);
            runOnUiThread(() -> {
                if (b == null) Toast.makeText(this, "Could not open that image", Toast.LENGTH_SHORT).show();
                else canvas.setPhoto(b, "image/jpeg".equals(mime));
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
        lp.setMargins(dp(5), dp(5), dp(5), dp(5));
        dot.setLayoutParams(lp);
        dot.setOnClickListener(v -> canvas.setColor(color));
        return dot;
    }

    /** A small square glyph button for the page-nav row - same idea as {@link #barBtn}, just
     *  compact and unlabelled so the row stays short and leaves more height for the canvas. */
    private TextView iconBtn(String glyph, String description, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setContentDescription(description);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.BLACK);
        t.setTextSize(15);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(32), dp(32));
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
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
                else canvas.setPhoto(b, "image/jpeg".equals(mime));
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

    /** Inserts just the CURRENT page into whatever field is being typed into (a multi-page PDF
     *  can't be "inserted" the same way) - unchanged from the single-page version. */
    private void save() {
        Bitmap bmp = canvas.export();
        if (bmp == null) { Toast.makeText(this, "Nothing drawn on this page", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            Uri uri = saveImageToGallery(bmp, "DRAW_" + System.currentTimeMillis() + ".png");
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

    private boolean uploading;

    /** "Download all pages" - every page, in one of two ways the user picks each time: one PDF
     *  with a page per screen, or one tall PNG with every screen stacked. Either way it is saved to
     *  the gallery/Downloads, not inserted into a field - multi-page content has nowhere sane to go
     *  in a single text field. */
    private void downloadAll() {
        if (!canvas.hasAnyContent()) { Toast.makeText(this, "Nothing drawn yet", Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Download all " + canvas.pageCount() + " page(s)")
                .setMessage("Either way, every page together.")
                .setPositiveButton("As a PDF (one page each)", (d, w) -> new Thread(() -> {
                    byte[] pdf = buildPdf();
                    File file = writeDownloadFile(pdf, "DRAW_" + System.currentTimeMillis() + ".pdf", "application/pdf");
                    runOnUiThread(() -> toastSaved(file != null));
                }).start())
                .setNegativeButton("As one tall image", (d, w) -> new Thread(() -> {
                    Bitmap combined = canvas.renderAllStacked();
                    Uri uri = saveImageToGallery(combined, "DRAW_" + System.currentTimeMillis() + ".png");
                    runOnUiThread(() -> toastSaved(uri != null));
                }).start())
                .show();
    }

    private void toastSaved(boolean ok) {
        Toast.makeText(this, ok ? "Saved" : "Could not save", Toast.LENGTH_SHORT).show();
    }

    /** "Upload all pages" - same PDF/image choice as Download, sent to the server set up in
     *  Settings instead of saved locally. */
    private void uploadAll() {
        if (uploading) return;
        if (!canvas.hasAnyContent()) { Toast.makeText(this, "Nothing drawn yet", Toast.LENGTH_SHORT).show(); return; }
        android.content.SharedPreferences p = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        String url = p.getString(Uploader.KEY_URL, Uploader.DEFAULT_URL), key = p.getString(Uploader.KEY_KEY, "");
        if (url.isEmpty() || key.isEmpty()) {
            Toast.makeText(this, "Enter the upload URL and key in the keyboard app first", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Upload all " + canvas.pageCount() + " page(s)")
                .setPositiveButton("As a PDF (one page each)", (d, w) -> doUpload(url, key, buildPdf(), "1.pdf"))
                .setNegativeButton("As one tall image", (d, w) -> {
                    Bitmap combined = canvas.renderAllStacked();
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    combined.compress(Bitmap.CompressFormat.PNG, 90, out);
                    doUpload(url, key, out.toByteArray(), "1.png");
                })
                .show();
    }

    private void doUpload(String url, String key, byte[] data, String name) {
        uploading = true;
        Toast.makeText(this, "Uploading...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String link = null, error = null;
            try {
                link = Uploader.upload(url, key, name, data);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String done = link, failed = error;
            runOnUiThread(() -> {
                uploading = false;
                if (done == null) {      // the drawing is not lost - the window stays open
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

    /** Every page rendered and laid into a PDF, one page per screen - blank trailing/empty pages
     *  left out, same as the Handwriting pad's own PDF export. */
    private byte[] buildPdf() {
        List<Bitmap> pages = canvas.renderEachPage(true);
        PdfDocument document = new PdfDocument();
        try {
            for (int i = 0; i < pages.size(); i++) {
                Bitmap b = pages.get(i);
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(b.getWidth(), b.getHeight(), i + 1).create());
                page.getCanvas().drawBitmap(b, 0, 0, null);
                document.finishPage(page);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.writeTo(out);
            return out.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        } finally {
            document.close();
            for (Bitmap b : pages) b.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private Uri saveImageToGallery(Bitmap bmp, String name) {
        try {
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

    /** A PDF isn't an "Image", so it goes to Downloads instead of Pictures. */
    @SuppressWarnings("deprecation")
    private File writeDownloadFile(byte[] data, String name, String mime) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/RedPencil");
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return null;
                try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(data); }
                return new File(name);   // only used as a non-null "it worked" marker above
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "RedPencil");
                dir.mkdirs();
                File f = new File(dir, name);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                android.media.MediaScannerConnection.scanFile(this, new String[]{f.getAbsolutePath()}, null, null);
                return f;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** One undo-able action on a page: either one stroke added, or a whole batch cleared at once. */
    private static class Action {
        final boolean isClear;
        final Path path;
        final int color;
        final List<Path> clearedPaths;
        final List<Integer> clearedColors;
        Action(Path p, int c) { isClear = false; path = p; color = c; clearedPaths = null; clearedColors = null; }
        Action(List<Path> cp, List<Integer> cc) { isClear = true; path = null; color = 0; clearedPaths = cp; clearedColors = cc; }
    }

    /** One screen of the notepad: its own strokes, its own undo/redo history, its own photo. */
    private static class Page {
        final List<Path> paths = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();
        final Deque<Action> undo = new ArrayDeque<>();
        final Deque<Action> redo = new ArrayDeque<>();
        Bitmap photo;
        boolean photoIsJpeg;
    }

    /** Finger-drawing surface: several pages, one showing at a time, each its own list of colored
     *  paths redrawn on every stroke. */
    private static class DrawView extends View {
        private final List<Page> pages = new ArrayList<>();
        private int pageIndex = 0;
        private Path current;
        private int color = Color.BLACK;
        private Bitmap backing;
        private Canvas backingCanvas;
        private android.graphics.Rect photoRect;     // where the current page's photo sits on the canvas

        DrawView(android.content.Context c) {
            super(c);
            setBackgroundColor(Color.WHITE);
            pages.add(new Page());
        }

        private Page page() { return pages.get(pageIndex); }

        void setColor(int c) { color = c; }

        int pageCount() { return pages.size(); }
        int currentIndex() { return pageIndex; }
        boolean pageHasContent() { return !page().paths.isEmpty() || page().photo != null; }
        boolean hasAnyContent() { for (Page p : pages) if (!p.paths.isEmpty() || p.photo != null) return true; return false; }
        boolean canUndo() { return !page().undo.isEmpty(); }
        boolean canRedo() { return !page().redo.isEmpty(); }

        void prevPage() {
            if (pageIndex > 0) { pageIndex--; repaint(); }
        }

        /** On the last page this adds a fresh one, same as the Handwriting pad's own "Next"/"New". */
        void nextOrNewPage() {
            if (pageIndex < pages.size() - 1) pageIndex++; else { pages.add(new Page()); pageIndex = pages.size() - 1; }
            repaint();
        }

        void deletePage() {
            if (pages.size() == 1) { clearPage(); return; }
            pages.remove(pageIndex);
            if (pageIndex >= pages.size()) pageIndex = pages.size() - 1;
            repaint();
        }

        /** Clears the writing AND the picture on just this page - recorded on this page's own undo
         *  stack, so a single Undo right after brings it straight back, same as any other action. */
        void clearPage() {
            Page pg = page();
            if (!pg.paths.isEmpty()) {
                pg.undo.push(new Action(new ArrayList<>(pg.paths), new ArrayList<>(pg.colors)));
                pg.paths.clear();
                pg.colors.clear();
                pg.redo.clear();
            }
            pg.photo = null;
            repaint();
        }

        void undo() {
            Page pg = page();
            if (pg.undo.isEmpty()) return;
            Action a = pg.undo.pop();
            if (a.isClear) {
                pg.paths.addAll(a.clearedPaths);
                pg.colors.addAll(a.clearedColors);
            } else {
                pg.paths.remove(pg.paths.size() - 1);
                pg.colors.remove(pg.colors.size() - 1);
            }
            pg.redo.push(a);
            repaint();
        }

        void redo() {
            Page pg = page();
            if (pg.redo.isEmpty()) return;
            Action a = pg.redo.pop();
            if (a.isClear) {
                pg.paths.clear();
                pg.colors.clear();
            } else {
                pg.paths.add(a.path);
                pg.colors.add(a.color);
            }
            pg.undo.push(a);
            repaint();
        }

        /** Put a photo under the drawing on the current page; marks default to red so they show up on it. */
        void setPhoto(Bitmap b, boolean jpeg) {
            Page pg = page();
            pg.photo = b;
            pg.photoIsJpeg = jpeg;
            if (color == Color.BLACK) color = 0xFFE5342A;
            repaint();
        }

        /** Rebuild the on-screen picture for whichever page is showing: white, then its photo
         *  fitted to the middle, then every one of its strokes. */
        private void repaint() {
            if (backingCanvas == null) return;
            photoRect = drawPageInto(backingCanvas, page(), backing.getWidth(), backing.getHeight());
            invalidate();
        }

        /** The actual drawing logic, shared between the live on-screen canvas and exporting any
         *  page (current or not) to its own bitmap for Download/Upload. Returns where the page's
         *  photo ended up, or null if it has none. */
        private static android.graphics.Rect drawPageInto(Canvas c, Page pg, int w, int h) {
            c.drawColor(Color.WHITE);
            android.graphics.Rect rect = null;
            if (pg.photo != null) {
                float k = Math.min(w / (float) pg.photo.getWidth(), h / (float) pg.photo.getHeight());
                int pw = Math.max(1, Math.round(pg.photo.getWidth() * k)), ph = Math.max(1, Math.round(pg.photo.getHeight() * k));
                int l = Math.max(0, (w - pw) / 2), t = Math.max(0, (h - ph) / 2);
                rect = new android.graphics.Rect(l, t, Math.min(w, l + pw), Math.min(h, t + ph));
                c.drawBitmap(pg.photo, null, rect, new Paint(Paint.FILTER_BITMAP_FLAG));
            }
            for (int i = 0; i < pg.paths.size(); i++) c.drawPath(pg.paths.get(i), strokePaint(pg.colors.get(i)));
            return rect;
        }

        boolean hasPhoto() { return page().photo != null; }

        Bitmap unmarkedPhoto() { return page().paths.isEmpty() ? page().photo : null; }

        /** The current page only, cropped to its photo if it has one - used by Insert. */
        Bitmap export() {
            if (backing == null || (page().paths.isEmpty() && page().photo == null)) return null;
            if (photoRect == null) return backing;
            return Bitmap.createBitmap(backing, photoRect.left, photoRect.top, photoRect.width(), photoRect.height());
        }

        /** Every page (optionally skipping blank ones), each its own bitmap at this view's own
         *  size - for a multi-page PDF. Caller recycles them. */
        List<Bitmap> renderEachPage(boolean skipBlank) {
            List<Bitmap> out = new ArrayList<>();
            int w = getWidth(), h = getHeight();
            for (Page pg : pages) {
                if (skipBlank && pg.paths.isEmpty() && pg.photo == null) continue;
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                drawPageInto(new Canvas(b), pg, w, h);
                out.add(b);
            }
            if (out.isEmpty()) {
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                drawPageInto(new Canvas(b), pages.get(0), w, h);
                out.add(b);
            }
            return out;
        }

        /** Every non-blank page stacked top to bottom as one tall image - the "one picture" download/upload choice. */
        Bitmap renderAllStacked() {
            List<Bitmap> each = renderEachPage(true);
            int w = getWidth();
            int totalH = 0;
            for (Bitmap b : each) totalH += b.getHeight();
            Bitmap combined = Bitmap.createBitmap(w, Math.max(1, totalH), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(combined);
            c.drawColor(Color.WHITE);
            int y = 0;
            for (Bitmap b : each) {
                c.drawBitmap(b, 0, y, null);
                y += b.getHeight();
                b.recycle();
            }
            return combined;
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
                case MotionEvent.ACTION_DOWN: {
                    current = new Path();
                    current.moveTo(x, y);
                    current.lineTo(x + 0.1f, y);   // so a single touch leaves a dot
                    Page pg = page();
                    pg.paths.add(current);
                    pg.colors.add(color);
                    pg.undo.push(new Action(current, color));
                    pg.redo.clear();
                    return true;
                }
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

        private static Paint strokePaint(int c) {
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
