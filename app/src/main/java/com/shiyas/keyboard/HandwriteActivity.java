package com.shiyas.keyboard;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.vision.digitalink.DigitalInkRecognition;
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel;
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier;
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer;
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions;
import com.google.mlkit.vision.digitalink.Ink;

import java.util.ArrayList;
import java.util.List;

/** Write English by hand with a finger; each stroke is read on-device (ML Kit) and shown straight
 *  away so a misreading is caught early, not only at the end. A page that fills up starts a new
 *  one ("New page") and every page's text is joined when the final result is inserted or copied. */
public class HandwriteActivity extends Activity {
    private InkView canvas;
    private EditText previewText;
    private TextView pageLabel, numbersBtn;
    private LinearLayout candidatesRow;
    private DigitalInkRecognizer textRecognizer, digitRecognizer;
    private boolean textReady, digitReady, digitFailed;
    private boolean numbersMode;        // true while the "123" toggle is on: strokes are read as digits, not letters
    private final List<String> pageTexts = new ArrayList<>();   // finished pages, oldest first
    private int pageNum = 1;
    private boolean suppressNextAuto;   // true right after a suggestion chip or Paste is appended by hand

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        pageLabel = new TextView(this);
        pageLabel.setText("Page 1");
        pageLabel.setTextColor(Color.WHITE);
        pageLabel.setGravity(Gravity.CENTER_VERTICAL);
        pageLabel.setPadding(dp(10), 0, dp(10), 0);
        top.addView(pageLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        top.addView(barBtn("New page", v -> newPage()));
        top.addView(barBtn("Cancel", v -> finish()));
        top.addView(barBtn("Copy", v -> finishResult(true)));
        top.addView(barBtn("Insert", v -> finishResult(false)));
        root.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        setBg(top, 0xFF1B1D22);

        previewText = new EditText(this);
        previewText.setHint("Write below - the reading appears here. Tap to fix a spelling mistake.");
        previewText.setTextColor(Color.BLACK);
        previewText.setTextSize(18);
        previewText.setPadding(dp(10), dp(6), dp(10), dp(6));
        previewText.setMinHeight(dp(36));
        previewText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        root.addView(previewText, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView candScroll = new HorizontalScrollView(this);
        candidatesRow = new LinearLayout(this);
        candidatesRow.setOrientation(LinearLayout.HORIZONTAL);
        candScroll.addView(candidatesRow);
        root.addView(candScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));

        canvas = new InkView(this);
        root.addView(canvas, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.addView(barBtn("Undo", v -> canvas.undo()));
        bottom.addView(barBtn("Redo", v -> canvas.redo()));
        bottom.addView(barBtn("Clear page", v -> canvas.clearAll()));
        bottom.addView(barBtn("Paste", v -> pasteFromClipboard()));
        numbersBtn = barBtn("123", v -> toggleNumbersMode());
        bottom.addView(numbersBtn);
        root.addView(bottom, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));

        setContentView(root);
        setUpRecognizer("en-US", false);
        setUpRecognizer("zxx-Zxxx-x-digits", true);
    }

    private void setUpRecognizer(String languageTag, boolean forDigits) {
        DigitalInkRecognitionModelIdentifier id;
        try {
            id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag);
        } catch (Exception e) {
            if (forDigits) digitFailed = true; else toast("Handwriting recognition is not available");
            return;
        }
        if (id == null) {
            if (forDigits) digitFailed = true; else toast("Handwriting recognition is not available");
            return;
        }
        DigitalInkRecognitionModel model = DigitalInkRecognitionModel.builder(id).build();
        RemoteModelManager mm = RemoteModelManager.getInstance();
        DigitalInkRecognizer r = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build());
        if (forDigits) digitRecognizer = r; else textRecognizer = r;
        mm.isModelDownloaded(model).addOnSuccessListener(downloaded -> {
            if (downloaded) { setReady(forDigits); return; }
            if (!forDigits) toast("Downloading handwriting model (once)...");
            mm.download(model, new DownloadConditions.Builder().build())
                    .addOnSuccessListener(x -> { setReady(forDigits); if (!forDigits) toast("Ready - start writing"); })
                    .addOnFailureListener(e -> {
                        if (forDigits) digitFailed = true;
                        else toast("Could not download the handwriting model: " + e.getMessage());
                    });
        }).addOnFailureListener(e -> {
            if (forDigits) digitFailed = true;
            else toast("Handwriting model check failed: " + e.getMessage());
        });
    }

    private void setReady(boolean forDigits) { if (forDigits) digitReady = true; else textReady = true; }

    private void toggleNumbersMode() {
        if (!numbersMode && digitFailed) { toast("Numbers mode is not available on this device"); return; }
        numbersMode = !numbersMode;
        setBg(numbersBtn, numbersMode ? 0xFF2F9E44 : 0xFF2F6FED);
        toast(numbersMode ? "Numbers mode - write digits" : "Back to letters");
        if (numbersMode && digitRecognizer != null && !digitReady) toast("Digit model is still downloading, one moment");
    }

    /** Adds whatever's on the clipboard to the end of the box, the same way a suggestion chip does. */
    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData d = cm == null ? null : cm.getPrimaryClip();
        if (d == null || d.getItemCount() == 0) { toast("Nothing on the clipboard"); return; }
        CharSequence s = d.getItemAt(0).coerceToText(this);
        if (s == null || s.length() == 0) { toast("Nothing on the clipboard"); return; }
        appendSuggestion(s.toString());
    }

    /** Called after every stroke. Candidates beyond the first are offered as tappable chips, since
     *  a misread letter is often fixed by picking what ML Kit read second-best rather than redrawing. */
    private void recognizeNow() {
        DigitalInkRecognizer recognizer = numbersMode ? digitRecognizer : textRecognizer;
        boolean ready = numbersMode ? digitReady : textReady;
        if (recognizer == null || !ready) return;
        // Don't overwrite a hand correction (typed fix, or an appended suggestion) until a new stroke starts.
        if (previewText.hasFocus() || suppressNextAuto) return;
        Ink ink = canvas.toInk();
        if (ink.getStrokes().isEmpty()) { setPreview(""); return; }
        recognizer.recognize(ink)
                .addOnSuccessListener(result -> {
                    if (result.getCandidates().isEmpty()) return;
                    setPreview(result.getCandidates().get(0).getText());
                    candidatesRow.removeAllViews();
                    for (int i = 1; i < result.getCandidates().size() && i <= 4; i++) {
                        String alt = result.getCandidates().get(i).getText();
                        TextView chip = chip(alt);
                        chip.setOnClickListener(v -> appendSuggestion(alt));
                        candidatesRow.addView(chip);
                    }
                })
                .addOnFailureListener(e -> { /* keep showing the last good reading */ });
    }

    /** Tapping a suggestion chip adds it to what's already in the box instead of replacing it, so
     *  picking the right alternate for one word doesn't throw away the words already accepted. */
    private void appendSuggestion(String alt) {
        String cur = previewText.getText().toString();
        setPreview(cur.trim().isEmpty() ? alt : cur + " " + alt);
        suppressNextAuto = true;
    }

    private void setPreview(String s) { previewText.setText(s); }

    private void newPage() {
        String cur = previewText.getText().toString().trim();
        if (!cur.isEmpty()) pageTexts.add(cur);
        canvas.clearAll();
        candidatesRow.removeAllViews();
        setPreview("");
        pageNum++;
        pageLabel.setText("Page " + pageNum);
    }

    private void finishResult(boolean copyOnly) {
        String cur = previewText.getText().toString().trim();
        if (!cur.isEmpty()) pageTexts.add(cur);
        String all = String.join(" ", pageTexts);
        if (all.isEmpty()) { toast("Nothing written"); return; }
        if (copyOnly) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("handwriting", all));
            toast("Copied");
        } else if (!KeyboardService.deliverText(all)) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("handwriting", all));
            toast("Copied (the keyboard was not active to receive it)");
        }
        finish();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void setBg(View v, int color) { v.setBackgroundColor(color); }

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
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    private TextView chip(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setPadding(dp(12), dp(4), dp(12), dp(4));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFF3A404C);
        g.setCornerRadius(dp(14));
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        t.setLayoutParams(lp);
        return t;
    }

    /** Finger-drawing surface that also keeps every stroke as ML Kit ink points, so a stroke can be
     *  taken back (Undo) and brought back (Redo) without losing the ones before or after it. */
    private class InkView extends View {
        private final List<Path> paths = new ArrayList<>();
        private final List<List<Ink.Point>> strokes = new ArrayList<>();
        private final List<Path> redoPaths = new ArrayList<>();
        private final List<List<Ink.Point>> redoStrokes = new ArrayList<>();
        private Path currentPath;
        private List<Ink.Point> currentStroke;
        private final long startTime = System.currentTimeMillis();

        InkView(Context c) {
            super(c);
            setBackgroundColor(Color.WHITE);
        }

        Ink toInk() {
            Ink.Builder b = Ink.builder();
            for (List<Ink.Point> s : strokes) {
                Ink.Stroke.Builder sb = Ink.Stroke.builder();
                for (Ink.Point p : s) sb.addPoint(p);
                b.addStroke(sb.build());
            }
            return b.build();
        }

        void undo() {
            if (paths.isEmpty()) return;
            redoPaths.add(paths.remove(paths.size() - 1));
            redoStrokes.add(strokes.remove(strokes.size() - 1));
            invalidate();
            recognizeNow();
        }

        void redo() {
            if (redoPaths.isEmpty()) return;
            paths.add(redoPaths.remove(redoPaths.size() - 1));
            strokes.add(redoStrokes.remove(redoStrokes.size() - 1));
            invalidate();
            recognizeNow();
        }

        void clearAll() {
            paths.clear(); strokes.clear(); redoPaths.clear(); redoStrokes.clear();
            invalidate();
        }

        private Paint strokePaint() {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.BLACK);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(6f);
            return p;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            long t = System.currentTimeMillis() - startTime;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    previewText.clearFocus();   // writing more resumes the live reading, overwriting any typed fix
                    suppressNextAuto = false;
                    redoPaths.clear(); redoStrokes.clear();   // a new stroke abandons any redo history
                    currentPath = new Path();
                    currentPath.moveTo(x, y);
                    currentStroke = new ArrayList<>();
                    currentStroke.add(Ink.Point.create(x, y, t));
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (currentPath != null) {
                        currentPath.lineTo(x, y);
                        currentStroke.add(Ink.Point.create(x, y, t));
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (currentPath != null) {
                        paths.add(currentPath);
                        strokes.add(currentStroke);
                        currentPath = null;
                        currentStroke = null;
                        invalidate();
                        recognizeNow();
                    }
                    return true;
                default:
                    return true;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            Paint p = strokePaint();
            for (Path path : paths) c.drawPath(path, p);
            if (currentPath != null) c.drawPath(currentPath, p);
        }
    }
}
