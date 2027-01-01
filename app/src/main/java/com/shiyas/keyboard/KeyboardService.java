package com.shiyas.keyboard;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.widget.inline.InlinePresentationSpec;
import androidx.autofill.inline.UiVersions;
import androidx.autofill.inline.v1.InlineSuggestionUi;
import android.widget.ScrollView;
import java.util.List;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Red Pencil keyboard: QWERTY + number row, paste / copy / clear, AssemblyAI voice typing. */
public class KeyboardService extends InputMethodService {
    private static final int BG = 0xFF1B1D22, KEY = 0xFF2B2F38, SPECIAL = 0xFF3A404C,
            ACCENT = 0xFF2F6FED, REC = 0xFFE5342A;
    private static final String KEY_WIDE = "kbWide", KEY_ROTATE = "kbRotate",
            KEY_SUGG_HIDDEN = "kbSuggOff", KEY_PREVIEW_HIDDEN = "kbPreviewOff";   // new names, so both start on again

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout keysArea;
    private TextView micKey, camKey, provKey, moreKey, wideKey, rotKey, suggKey, previewKey;
    private HorizontalScrollView moreScroll;
    private LinearLayout moreRow;
    private boolean moreMode;
    private LinearLayout dirPanel, dirList;
    private TextView dirQueryView;
    private HorizontalScrollView dirQueryScroll;
    private boolean dirMode;
    private String dirQuery = "";
    private LinearLayout acctPanel, acctList;
    private TextView acctQueryView, acctBalanceView, acctTabPay, acctTabRcpt, acctTabReport, acctModeCash, acctModeGpay;
    private HorizontalScrollView acctQueryScroll;
    private boolean acctMode;
    private int acctTab;            // 0 = Payment, 1 = Receipt, 2 = Report
    private String acctQuery = "";
    private String acctModeSel = "Cash";
    private int acctEditIndex = -1; // -1 = a new voucher; else the index (in Accounts.load's order) being corrected
    private LinearLayout vhistPanel, vhistList;
    private TextView vhistQueryView;
    private HorizontalScrollView vhistQueryScroll;
    private boolean vhistMode;
    private String vhistQuery = "";
    private LinearLayout tallyPanel;
    private TextView tallyQueryView;
    private HorizontalScrollView tallyQueryScroll;
    private boolean tallyMode;
    private MediaPlayer vPlayer;
    private String layer = "abc";
    private boolean shift, caps, land;
    private boolean wideMode;        // manual "Wide" toggle: shorter/wider keys without the screen or app rotating
    private boolean rotateMode;      // the whole keyboard turned 90 degrees in place; phone and app stay exactly as they are
    private boolean suggHidden;      // manual "hide suggestions" toggle, to get the row's space back
    private boolean previewHidden;   // manual "hide typed-text preview" toggle, to get that row's space back
    private long lastShiftTap;
    private EditorInfo editor;
    private Runnable repeat;

    private static KeyboardService instance;
    private LinearLayout snipPanel, snipList;
    private TextView queryView;
    private boolean snipMode;
    private String filesOpen;                        // id of the snippet whose files are listed
    private String pendingVoice;
    private boolean voiceReplace;                    // the next transcript replaces the preview instead of joining it
    private LinearLayout voiceRow;
    private TextView voiceText;
    private ScrollView voiceScroll;
    private int vCursor;
    private String query = "";

    private MediaRecorder recorder;
    private File recFile;
    private boolean recording, busy;

    private void commitLong(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) { toast("Tap a text field first"); return; }
        ic.finishComposingText();       // nothing half-typed may be left for the app to merge with this text
        if (pasteField()) { pasteLong(ic, s); return; }
        ic.beginBatchEdit();
        for (int i = 0; i < s.length(); i += 30000) ic.commitText(s.substring(i, Math.min(s.length(), i + 30000)), 1);
        ic.endBatchEdit();
    }

    /** The Claude app and web-page editors can repeat words when a long text arrives as typing; a paste
     *  reaches them as one single edit. */
    private boolean pasteField() {
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null) return false;
        if ("com.anthropic.claude".equals(ei.packageName)) return true;
        return (ei.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
                && (ei.inputType & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT;
    }

    /** Never followed by an automatic commitText: some apps paste and still report false, and a second
     *  insert would be the very repetition this avoids. The text stays on the clipboard instead. */
    private void pasteLong(InputConnection ic, String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) { ic.commitText(s, 1); return; }
        cm.setPrimaryClip(ClipData.newPlainText("text", s));
        ic.performContextMenuAction(android.R.id.paste);
        toast("Pasted - if it did not appear, long-press the box and choose Paste");
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    /* ---------- lifecycle ---------- */

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        wideMode = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean(KEY_WIDE, false);
        rotateMode = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean(KEY_ROTATE, false);
        suggHidden = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean(KEY_SUGG_HIDDEN, false);
        previewHidden = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean(KEY_PREVIEW_HIDDEN, false);
    }

    @Override
    public View onCreateInputView() { return build(); }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        setInputView(build());
    }

    @Override
    public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        if (!restarting) { autofillRound++; autofill.clear(); showAutofill(); }
        if (pendingImage != null || pendingText != null) schedulePendingImage(300);
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        editor = info;
        if (!restarting) forgetCleared();           // never put one box's text into another
        if (pendingImage != null || pendingText != null) schedulePendingImage(300);
        if (!restarting) {
            flushLine();
            typedSinceSave = false;
            int cls = info == null ? 0 : (info.inputType & InputType.TYPE_MASK_CLASS);
            boolean numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE
                    || cls == InputType.TYPE_CLASS_DATETIME;
            layer = numeric ? "pad" : "abc"; shift = false; caps = false;
            typedHere.setLength(0);
        }
        if (keysArea != null) render();
        if (suggest != null) suggest.load();
        scheduleSuggest();
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacks(suggestNow);
        if (suggest != null) suggest.save();
        stopRepeat();
        releaseRecorder();
        if (vrecording) { try { vrec.stop(); } catch (RuntimeException ignored) { } }
        releaseVideo();
        if (vPlayer != null) { try { vPlayer.release(); } catch (Exception ignored) { } vPlayer = null; }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    /* ---------- word suggestions (top row) ---------- */

    private Suggest suggest;
    private LinearLayout suggestRow;
    private LinearLayout autofillBox, wordBox;
    private HorizontalScrollView suggestScroll;
    private String shownKey;
    private final Runnable suggestNow = this::refreshSuggest;
    /** Chips from the phone's autofill service (Google, password manager), Android 11 and newer. */
    private final java.util.List<View> autofill = new java.util.ArrayList<>();
    private int autofillRound;
    /** The line last seen in the box, remembered once it is sent or the box is left. */
    private String lastLine = "";
    private boolean typedSinceSave;

    /* ---------- preview of what is already typed (so Rotate's own window, which covers
     * the app's text box, still lets you see your own text) ---------- */

    private TextView previewText;
    private HorizontalScrollView previewScroll;
    private LinearLayout previewRow;
    private TextView previewClearKey, previewCopyKey, previewEndKey;

    private TextView clearKey;
    private String[] cleared;                        // text before and after the cursor, kept for Undo

    /** Clear empties the box; the key then reads Undo and puts the text back. */
    private void clearOrUndo(InputConnection ic) {
        if (ic == null) return;
        if (cleared != null) {
            ic.beginBatchEdit();
            ic.commitText(cleared[0] + cleared[1], 1);
            if (!cleared[1].isEmpty()) {
                CharSequence b = ic.getTextBeforeCursor(100000, 0);
                if (b != null && b.length() >= cleared[1].length())
                    ic.setSelection(b.length() - cleared[1].length(), b.length() - cleared[1].length());
            }
            ic.endBatchEdit();
            forgetCleared();
        } else {
            CharSequence b = ic.getTextBeforeCursor(100000, 0), a = ic.getTextAfterCursor(100000, 0);
            String before = b == null ? typedHere.toString() : b.toString(), after = a == null ? "" : a.toString();
            ic.deleteSurroundingText(100000, 100000);
            typedHere.setLength(0);
            if (!before.isEmpty() || !after.isEmpty()) {
                cleared = new String[]{before, after};
                if (clearKey != null) clearKey.setText("Undo");
            }
        }
        scheduleSuggest();
    }

    private void forgetCleared() {
        if (cleared == null) return;
        cleared = null;
        if (clearKey != null) clearKey.setText("Clear");
    }

    private View previewBar() {
        previewRow = new LinearLayout(this);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);

        previewClearKey = previewIcon("\u2715");       // small X: clears the whole field, same as the CLEAR tool key
        previewClearKey.setOnClickListener(v -> clearOrUndo(getCurrentInputConnection()));
        previewRow.addView(previewClearKey, new LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.MATCH_PARENT));

        previewScroll = new HorizontalScrollView(this);
        previewScroll.setHorizontalScrollBarEnabled(false);
        previewText = new TextView(this);
        previewText.setTextColor(Color.WHITE);
        previewText.setTextSize(land ? 13 : 15);
        previewText.setSingleLine(true);               // no ellipsis - the row itself scrolls left/right to review it
        previewText.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(8);
        previewText.setPadding(pad, 0, pad, 0);
        // Tap a letter in the preview to put the REAL cursor there, so a misspelled word can be
        // fixed without deleting everything typed after it - backspace alone could only ever
        // reach the very end of the field.
        previewText.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return true;
            int tapOffset = previewText.getOffsetForPosition(e.getX(), e.getY());
            CharSequence shown = previewText.getText();
            CharSequence fullBefore = ic.getTextBeforeCursor(100000, 0);
            int fullLen = fullBefore == null ? 0 : fullBefore.length();
            int shownLen = shown == null ? 0 : shown.length();
            int abs = Math.max(0, Math.min(fullLen, (fullLen - shownLen) + tapOffset));
            ic.setSelection(abs, abs);
            scheduleSuggest();
            return true;
        });
        previewScroll.addView(previewText, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setBg(previewScroll, KEY);
        previewRow.addView(previewScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        previewCopyKey = previewIcon("\u2398");        // small copy glyph: copies the whole field, same as the COPY tool key
        previewCopyKey.setOnClickListener(v -> copyAll(getCurrentInputConnection()));
        previewRow.addView(previewCopyKey, new LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.MATCH_PARENT));

        previewEndKey = previewIcon("\u21E5");         // small "to end" arrow: jumps the cursor past all typed text
        previewEndKey.setOnClickListener(v -> {
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return;
            CharSequence b = ic.getTextBeforeCursor(100000, 0);
            CharSequence a = ic.getTextAfterCursor(100000, 0);
            int end = (b == null ? 0 : b.length()) + (a == null ? 0 : a.length());
            ic.setSelection(end, end);
            scheduleSuggest();
        });
        previewRow.addView(previewEndKey, new LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.MATCH_PARENT));

        return previewRow;
    }

    private TextView previewIcon(String glyph) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        setBg(t, KEY);
        return t;
    }

    private boolean passwordField() {
        if (editor == null) return false;
        switch (editor.inputType & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
                return true;
            default:
                return (editor.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER
                        && (editor.inputType & InputType.TYPE_NUMBER_VARIATION_PASSWORD) != 0;
        }
    }

    private void refreshPreview() {
        if (previewRow == null) return;
        boolean on = typingInField() && !passwordField() && !previewHidden;
        previewRow.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        InputConnection ic = getCurrentInputConnection();
        CharSequence b = textBefore(ic);
        previewText.setText(b == null || b.length() == 0 ? " " : b.toString());
        previewScroll.post(() -> previewScroll.fullScroll(View.FOCUS_RIGHT));   // land on the cursor end by default
    }

    private void togglePreview() {
        previewHidden = !previewHidden;
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PREVIEW_HIDDEN, previewHidden).apply();
        toast(previewHidden ? "Text preview hidden" : "Text preview shown");
        setInputView(build());
    }

    private void toggleSugg() {
        suggHidden = !suggHidden;
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit().putBoolean(KEY_SUGG_HIDDEN, suggHidden).apply();
        toast(suggHidden ? "Suggestions hidden" : "Suggestions shown");
        setInputView(build());
    }

    private View suggestBar() {
        if (suggest == null) suggest = new Suggest(this);
        suggest.load();
        suggestScroll = new HorizontalScrollView(this);
        suggestScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        autofillBox = new LinearLayout(this);
        autofillBox.setGravity(Gravity.CENTER_VERTICAL);
        wordBox = new LinearLayout(this);
        row.addView(autofillBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        row.addView(wordBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        suggestScroll.addView(row, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        suggestRow = new LinearLayout(this);
        suggestRow.addView(suggestScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        shownKey = null;
        showAutofill();
        suggestRow.setVisibility(!suggHidden && (suggestField() || emailField()) ? View.VISIBLE : View.GONE);
        scheduleSuggest();
        return suggestRow;
    }

    private void showAutofill() {
        if (autofillBox == null) return;
        autofillBox.removeAllViews();
        for (View v : autofill) {
            if (v == null) continue;
            if (v.getParent() != null) ((android.view.ViewGroup) v.getParent()).removeView(v);
            autofillBox.addView(v);
        }
    }

    private void addChip(String text, int minWidth, View.OnClickListener use, Runnable forget) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(230));
        t.setMinWidth(minWidth);
        t.setPadding(dp(10), 0, dp(10), 0);
        setBg(t, KEY);
        t.setOnClickListener(use);
        t.setOnLongClickListener(v -> {
            forget.run();
            toast("Forgot \"" + text + "\"");
            shownKey = null;
            scheduleSuggest();
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        wordBox.addView(t, lp);
    }

    private boolean emailField() {
        if (editor == null || (editor.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        int v = editor.inputType & InputType.TYPE_MASK_VARIATION;
        return v == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || v == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
    }

    private boolean mayRemember() {
        return editor != null && (editor.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }

    /** Text on the cursor's line, up to the cursor. */
    private String lineBefore(InputConnection ic) {
        CharSequence b = ic == null ? null : ic.getTextBeforeCursor(400, 0);
        String s = (b != null ? b : typedHere).toString();
        return s.substring(s.lastIndexOf('\n') + 1);
    }

    /** The unbroken run of characters at the end, e.g. a half-typed e-mail address. */
    private static String lastToken(String s) {
        int i = s.length();
        while (i > 0 && !Character.isWhitespace(s.charAt(i - 1))) i--;
        return s.substring(i);
    }

    private void flushLine() {
        if (typedSinceSave && !lastLine.isEmpty()) {
            Memory.rememberEmails(this, lastLine);
            Memory.rememberText(this, lastLine);
            typedSinceSave = false;
        }
        lastLine = "";
    }

    /** Keeps lastLine up to date; an emptied box means the message was sent. */
    private void watchLine(InputConnection ic) {
        if (ic == null || !mayRemember() || !(mayLearn() || emailField())) return;
        String line = lineBefore(ic);
        if (!line.isEmpty()) { lastLine = line; return; }
        CharSequence after = ic.getTextAfterCursor(1, 0);
        if (after == null || after.length() == 0) flushLine();
    }

    /** Swaps what is typed (the last "typed" characters) for the full text. */
    private void replaceTyped(int typed, String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(typed, 0);
        ic.commitText(text, 1);
        ic.endBatchEdit();
        typedHere.setLength(0);
        typedHere.append(text);
        typedSinceSave = true;
        scheduleSuggest();
    }

    @Override
    @android.annotation.TargetApi(30)
    public InlineSuggestionsRequest onCreateInlineSuggestionsRequest(android.os.Bundle uiExtras) {
        UiVersions.StylesBuilder styles = UiVersions.newStylesBuilder();
        styles.addStyle(InlineSuggestionUi.newStyleBuilder().build());
        InlinePresentationSpec spec = new InlinePresentationSpec.Builder(
                new android.util.Size(dp(40), dp(24)), new android.util.Size(dp(260), dp(48)))
                .setStyle(styles.build()).build();
        return new InlineSuggestionsRequest.Builder(java.util.Collections.singletonList(spec))
                .setMaxSuggestionCount(6).build();
    }

    @Override
    @android.annotation.TargetApi(30)
    public boolean onInlineSuggestionsResponse(InlineSuggestionsResponse response) {
        final int round = ++autofillRound;
        java.util.List<InlineSuggestion> got = response.getInlineSuggestions();
        autofill.clear();
        for (int i = 0; i < got.size(); i++) autofill.add(null);       // keeps the service's order
        showAutofill();
        scheduleSuggest();
        android.util.Size size = new android.util.Size(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, dp(land ? 28 : 36));
        for (int i = 0; i < got.size(); i++) {
            final int at = i;
            got.get(i).inflate(this, size, getMainExecutor(), view -> {
                if (view == null || round != autofillRound) return;
                autofill.set(at, view);
                showAutofill();
            });
        }
        return true;
    }

    /** Ordinary text only: never passwords, e-mail or web addresses, or numbers. */
    private boolean suggestField() {
        if (editor == null || (editor.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        switch (editor.inputType & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_URI:
                return false;
            default:
                return true;
        }
    }

    /** Keys pressed since the box was opened, for apps that will not tell the keyboard what is in the box. */
    private final StringBuilder typedHere = new StringBuilder();

    private CharSequence textBefore(InputConnection ic) {
        CharSequence b = ic == null ? null : ic.getTextBeforeCursor(80, 0);
        return b != null ? b : typedHere.toString();
    }

    private boolean typingInField() {
        return pendingVoice == null && !snipMode && !dirMode && !vhistMode && !tallyMode && !acctMode;
    }

    private void scheduleSuggest() {
        ui.removeCallbacks(suggestNow);
        ui.postDelayed(suggestNow, 60);
    }

    private void refreshSuggest() {
        refreshPreview();
        if (suggestRow == null) return;
        InputConnection ic = getCurrentInputConnection();
        watchLine(ic);
        boolean words = suggestField(), email = emailField();
        boolean on = typingInField() && !suggHidden && (!autofill.isEmpty() || (words || email) && !layer.equals("pad"));
        suggestRow.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;

        java.util.List<String> emails = new java.util.ArrayList<>(), next = new java.util.ArrayList<>(),
                texts = new java.util.ArrayList<>();
        String line = words || email ? lineBefore(ic) : "";
        String token = lastToken(line);
        CharSequence a = ic == null ? null : ic.getTextAfterCursor(1, 0);
        boolean atEnd = a == null || a.length() == 0 || !Suggest.wordChar(a.charAt(0));      // not inside a word
        if (atEnd && !layer.equals("pad")) {
            if (email || words && token.length() >= 2) emails = Memory.emails(this, token);
            if (words) {
                CharSequence b = textBefore(ic);
                String[] t = Suggest.tail(b);
                next = suggest.get(t[0], t[1]);
                texts = Memory.texts(this, line);
            }
        }

        // unchanged: leave the row where the finger scrolled it
        String key = token + emails + next + line + texts;
        if (key.equals(shownKey)) return;
        shownKey = key;
        wordBox.removeAllViews();
        int third = getResources().getDisplayMetrics().widthPixels / 3 - dp(6);
        final int tokenLength = token.length(), lineLength = line.length();
        for (String e : emails)
            addChip(e, third, v -> replaceTyped(tokenLength, e), () -> Memory.forget(this, e));
        // a sentence being retyped comes right after the two best words, in sight without swiping
        int before = line.length() < 2 ? next.size() : Math.min(2, next.size());
        for (String w : next.subList(0, before))
            addChip(w, third, v -> useSuggestion(w), () -> suggest.forget(w));
        for (String s : texts)
            addChip(s, third, v -> replaceTyped(lineLength, s), () -> Memory.forget(this, s));
        for (String w : next.subList(before, next.size()))
            addChip(w, third, v -> useSuggestion(w), () -> suggest.forget(w));
        suggestScroll.scrollTo(0, 0);
    }

    private void useSuggestion(String word) {
        InputConnection ic = getCurrentInputConnection();
        CharSequence b = ic == null || word.isEmpty() ? null : textBefore(ic);
        if (b == null) return;
        String[] t = Suggest.tail(b);
        String typed = t[1];
        if (word.toLowerCase().startsWith(typed.toLowerCase())) {
            ic.commitText(word.substring(typed.length()) + " ", 1);       // only add the rest, nothing to delete
        } else {
            ic.beginBatchEdit();
            ic.deleteSurroundingText(typed.length(), 0);
            ic.commitText(word + " ", 1);
            ic.endBatchEdit();
        }
        typedHere.setLength(0);
        typedHere.append(word).append(' ');
        typedSinceSave = true;
        if (mayLearn()) suggest.learn(t[0], word);
        if (shift && !caps) { shift = false; render(); }
        scheduleSuggest();
    }

    private boolean mayLearn() {
        return suggest != null && suggestField()
                && (editor.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
                && (editor.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }

    /** Called just before a space, full stop, Enter... ends the word at the cursor. */
    private void learnTyped(InputConnection ic) {
        if (ic == null || !mayLearn()) return;
        CharSequence b = textBefore(ic);
        if (b == null) return;
        String[] t = Suggest.tail(b);
        if (!t[1].isEmpty()) suggest.learn(t[0], t[1]);
    }

    private void rememberEmailNow(InputConnection ic) {
        if (mayRemember() && (emailField() || suggestField())) Memory.rememberEmails(this, lineBefore(ic));
    }

    @Override
    public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        scheduleSuggest();
    }

    @Override
    public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        flushLine();
        autofillRound++;
        autofill.clear();
        showAutofill();
        if (suggest != null) suggest.save();
    }

    /* ---------- building the keyboard ---------- */

    private View build() {
        // "Wide" is a manual stand-in for real landscape: the phone and the app stay portrait,
        // but the keys get the same shorter rows/bigger-feeling layout as true landscape would give.
        land = wideMode || getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(3), dp(4), dp(3), dp(4));

        root.addView(previewBar(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 28 : 34)));
        root.addView(suggestBar(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 32 : 40)));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(tools, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 36 : 40)));
        tools.addView(makeKey("PASTE", "Paste", 1f, true));
        tools.addView(makeKey("COPY", "Copy", 1f, true));
        clearKey = makeKey("CLEAR", cleared == null ? "Clear" : "Undo", 1f, true);
        tools.addView(clearKey);
        micKey = makeKey("MIC", "🎤", 1f, true);
        if (recording) setBg(micKey, REC);
        tools.addView(micKey);
        tools.addView(makeKey("PAD", "123", 1f, true));
        tools.addView(makeKey("GLOBE", "\uD83C\uDF10", 0.9f, true));
        moreKey = makeKey("MORE", moreMode ? "\u25B2" : "\u25CF\u25CF\u25CF", 0.9f, true);
        tools.addView(moreKey);

        moreScroll = new HorizontalScrollView(this);
        moreScroll.setHorizontalScrollBarEnabled(false);
        moreScroll.setVisibility(moreMode ? View.VISIBLE : View.GONE);
        moreRow = new LinearLayout(this);
        moreRow.setOrientation(LinearLayout.HORIZONTAL);
        moreScroll.addView(moreRow);
        root.addView(moreScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 36 : 40)));
        provKey = overflowKey(moreRow, "PROV", providerShort());
        // The note-taking keys (read text from a picture, draw, handwrite) are the ones in active
        // daily use, so they sit right after PROV - first in the scrollable row - instead of after
        // VHIST/SNIP/DIR/ACCT/TALLY/CAM, which used to push them off the visible edge.
        addOverflow(moreRow, "OCR", "\uD83D\uDDBC");
        addOverflow(moreRow, "DRAW", "\uD83C\uDFA8");
        addOverflow(moreRow, "HWRITE", "\u270D");
        addOverflow(moreRow, "VHIST", "\uD83D\uDCC2");
        addOverflow(moreRow, "SNIP", "\uD83D\uDCDD");
        addOverflow(moreRow, "DIR", "\uD83D\uDCD1");
        addOverflow(moreRow, "ACCT", "\uD83D\uDCB0");
        addOverflow(moreRow, "TALLY", "\uD83E\uDDEE");
        camKey = overflowKey(moreRow, "CAM", "\uD83D\uDCF7");
        if (vrecording) setBg(camKey, REC);
        wideKey = overflowKey(moreRow, "WIDE", "\u2194");          // "Wide": shorter, roomier keys, screen stays put
        if (wideMode) setBg(wideKey, ACCENT);
        rotKey = overflowKey(moreRow, "ROTATE", "\u21BB");         // turns the whole keyboard 90 degrees in place
        if (rotateMode) setBg(rotKey, ACCENT);
        suggKey = overflowKey(moreRow, "SUGG", "\uD83D\uDCAC");    // hides the word-suggestions row to free up space
        if (!suggHidden) setBg(suggKey, ACCENT);              // blue = on
        previewKey = overflowKey(moreRow, "PREVTOG", "\uD83D\uDC41");  // hides the typed-text preview row to free up space
        if (!previewHidden) setBg(previewKey, ACCENT);

        voiceRow = new LinearLayout(this);
        voiceRow.setOrientation(LinearLayout.HORIZONTAL);
        voiceText = new TextView(this);
        voiceText.setTextSize(16);
        voiceText.setTextColor(Color.WHITE);
        voiceText.setPadding(dp(10), dp(6), dp(10), dp(6));
        voiceText.setClickable(true);
        setBg(voiceText, 0xFF14301F);
        final float[] down = new float[2];
        voiceText.setOnTouchListener((v, e) -> {              // tap in the text = move the cursor there
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { down[0] = e.getX(); down[1] = e.getY(); }
            else if (e.getActionMasked() == MotionEvent.ACTION_UP && pendingVoice != null
                    && Math.abs(e.getX() - down[0]) < dp(8) && Math.abs(e.getY() - down[1]) < dp(8)) {
                int off = voiceText.getOffsetForPosition(e.getX(), e.getY());
                if (off > vCursor) off--;                    // the cursor mark itself takes one character
                vCursor = Math.max(0, Math.min(pendingVoice.length(), off));
                updateVoice(false);
            }
            return false;
        });
        voiceScroll = new ScrollView(this);
        voiceScroll.addView(voiceText);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 5f);
        vlp.setMargins(dp(2), dp(2), dp(2), dp(2));
        voiceRow.addView(voiceScroll, vlp);
        voiceRow.addView(makeKey("VLEFT", "\u25C0", 0.6f, true));
        voiceRow.addView(makeKey("VRIGHT", "\u25B6", 0.6f, true));
        voiceRow.addView(makeKey("VCOPY", "Copy", 1.2f, true));
        voiceRow.addView(makeKey("VAPPLY", "Apply", 1.2f, true));
        voiceRow.addView(makeKey("VDISCARD", "\u2715", 0.6f, true));
        root.addView(voiceRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 56 : 92)));
        updateVoice(false);

        snipPanel = new LinearLayout(this);
        snipPanel.setOrientation(LinearLayout.VERTICAL);
        snipPanel.setVisibility(snipMode ? View.VISIBLE : View.GONE);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        queryView = new TextView(this);
        queryView.setTextSize(15);
        queryView.setGravity(Gravity.CENTER_VERTICAL);
        queryView.setPadding(dp(10), 0, dp(10), 0);
        queryView.setSingleLine(true);
        setBg(queryView, 0xFF101217);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 3f);
        qlp.setMargins(dp(2), dp(2), dp(2), dp(2));
        top.addView(queryView, qlp);
        top.addView(makeKey("SNIPNEW", "+ New", 1f, true));
        top.addView(makeKey("SNIPSAVE", "+ Save", 1f, true));
        top.addView(makeKey("SNIP", "\u2715", 0.6f, true));
        snipPanel.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 34 : 40)));
        ScrollView sv = new ScrollView(this);
        snipList = new LinearLayout(this);
        snipList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(snipList);
        snipPanel.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 72 : 130)));
        root.addView(snipPanel);
        refreshSnips();

        dirPanel = new LinearLayout(this);
        dirPanel.setOrientation(LinearLayout.VERTICAL);
        dirPanel.setVisibility(dirMode ? View.VISIBLE : View.GONE);
        LinearLayout dtop = new LinearLayout(this);
        dtop.setOrientation(LinearLayout.HORIZONTAL);
        dirQueryScroll = new HorizontalScrollView(this);
        dirQueryScroll.setHorizontalScrollBarEnabled(false);
        setBg(dirQueryScroll, 0xFF101217);
        dirQueryView = new TextView(this);
        dirQueryView.setTextSize(14);
        dirQueryView.setGravity(Gravity.CENTER_VERTICAL);
        dirQueryView.setPadding(dp(10), 0, dp(10), 0);
        dirQueryView.setSingleLine(true);
        dirQueryScroll.addView(dirQueryView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams dqlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 3f);
        dqlp.setMargins(dp(2), dp(2), dp(2), dp(2));
        dtop.addView(dirQueryScroll, dqlp);
        dtop.addView(makeKey("DIRSAVE", "+ Add", 1f, true));
        dtop.addView(makeKey("DIR", "\u2715", 0.6f, true));
        dirPanel.addView(dtop, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 34 : 40)));
        ScrollView dsv = new ScrollView(this);
        dirList = new LinearLayout(this);
        dirList.setOrientation(LinearLayout.VERTICAL);
        dsv.addView(dirList);
        dirPanel.addView(dsv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 56 : 100)));
        root.addView(dirPanel);
        refreshDir();

        acctPanel = new LinearLayout(this);
        acctPanel.setOrientation(LinearLayout.VERTICAL);
        acctPanel.setVisibility(acctMode ? View.VISIBLE : View.GONE);

        LinearLayout atabs = new LinearLayout(this);
        atabs.setOrientation(LinearLayout.HORIZONTAL);
        acctTabPay = makeKey("ACCTTAB0", "Payment", 1f, true);
        acctTabRcpt = makeKey("ACCTTAB1", "Receipt", 1f, true);
        acctTabReport = makeKey("ACCTTAB2", "Report", 1f, true);
        atabs.addView(acctTabPay);
        atabs.addView(acctTabRcpt);
        atabs.addView(acctTabReport);
        atabs.addView(makeKey("ACCT", "\u2715", 0.6f, true));
        acctPanel.addView(atabs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 34 : 40)));

        LinearLayout aentry = new LinearLayout(this);
        aentry.setOrientation(LinearLayout.HORIZONTAL);
        acctQueryScroll = new HorizontalScrollView(this);
        acctQueryScroll.setHorizontalScrollBarEnabled(false);
        setBg(acctQueryScroll, 0xFF101217);
        acctQueryView = new TextView(this);
        acctQueryView.setTextSize(15);
        acctQueryView.setGravity(Gravity.CENTER_VERTICAL);
        acctQueryView.setPadding(dp(10), 0, dp(10), 0);
        acctQueryView.setSingleLine(true);
        acctQueryScroll.addView(acctQueryView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams aqlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 3f);
        aqlp.setMargins(dp(2), dp(2), dp(2), dp(2));
        aentry.addView(acctQueryScroll, aqlp);
        acctModeCash = makeKey("ACCTCASH", "Cash", 0.8f, true);
        acctModeGpay = makeKey("ACCTGPAY", "GPay", 0.8f, true);
        aentry.addView(acctModeCash);
        aentry.addView(acctModeGpay);
        aentry.addView(makeKey("ACCTSAVE", "+ Add", 1f, true));
        acctPanel.addView(aentry, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 34 : 40)));

        acctBalanceView = new TextView(this);
        acctBalanceView.setTextColor(Color.WHITE);
        acctBalanceView.setTextSize(14);
        acctBalanceView.setPadding(dp(10), 0, dp(10), 0);
        acctBalanceView.setGravity(Gravity.CENTER_VERTICAL);
        setBg(acctBalanceView, SPECIAL);
        acctPanel.addView(acctBalanceView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28)));

        ScrollView asv = new ScrollView(this);
        acctList = new LinearLayout(this);
        acctList.setOrientation(LinearLayout.VERTICAL);
        asv.addView(acctList);
        acctPanel.addView(asv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 56 : 92)));
        root.addView(acctPanel);
        refreshAcct();

        tallyPanel = new LinearLayout(this);
        tallyPanel.setOrientation(LinearLayout.VERTICAL);
        tallyPanel.setVisibility(tallyMode ? View.VISIBLE : View.GONE);
        LinearLayout ttop = new LinearLayout(this);
        ttop.setOrientation(LinearLayout.HORIZONTAL);
        tallyQueryScroll = new HorizontalScrollView(this);
        tallyQueryScroll.setHorizontalScrollBarEnabled(false);
        setBg(tallyQueryScroll, 0xFF101217);
        tallyQueryView = new TextView(this);
        tallyQueryView.setTextSize(22);
        tallyQueryView.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        tallyQueryView.setPadding(dp(10), 0, dp(10), 0);
        tallyQueryView.setSingleLine(true);
        tallyQueryScroll.addView(tallyQueryView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams tqlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 3f);
        tqlp.setMargins(dp(2), dp(2), dp(2), dp(2));
        ttop.addView(tallyQueryScroll, tqlp);
        ttop.addView(makeKey("CALCINS", "\u2398", 0.7f, true));   // commits the result into the real text box
        ttop.addView(makeKey("CALCGPAY", "GPay", 0.9f, true));
        ttop.addView(makeKey("CALCPPE", "Phe", 0.9f, true));
        ttop.addView(makeKey("TALLY", "\u2715", 0.6f, true));
        tallyPanel.addView(ttop, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 34 : 40)));
        int ch = dp(land ? 32 : 40);
        String[][] calcRows = {
                {"CALCCLR:C", "CALCBACK:\u232B", "CALCPCT:%", "CALCDIV:\u00F7"},
                {"CALC7:7", "CALC8:8", "CALC9:9", "CALCMUL:\u00D7"},
                {"CALC4:4", "CALC5:5", "CALC6:6", "CALCSUB:\u2212"},
                {"CALC1:1", "CALC2:2", "CALC3:3", "CALCADD:+"},
                {"CALCDOT:.", "CALC0:0", "CALCSIGN:\u00B1", "CALCEQ:="},
        };
        for (String[] row : calcRows) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (String cell : row) {
                String[] p = cell.split(":", 2);
                boolean op = !Character.isDigit(p[1].charAt(0)) && !p[1].equals(".");
                r.addView(makeKey(p[0], p[1], 1f, op));
            }
            tallyPanel.addView(r, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ch));
        }
        root.addView(tallyPanel);
        refreshTally();

        vhistPanel = new LinearLayout(this);
        vhistPanel.setOrientation(LinearLayout.VERTICAL);
        vhistPanel.setVisibility(vhistMode ? View.VISIBLE : View.GONE);
        LinearLayout vtop = new LinearLayout(this);
        vtop.setOrientation(LinearLayout.HORIZONTAL);
        vhistQueryScroll = new HorizontalScrollView(this);
        vhistQueryScroll.setHorizontalScrollBarEnabled(false);
        setBg(vhistQueryScroll, 0xFF101217);
        vhistQueryView = new TextView(this);
        vhistQueryView.setTextSize(13);
        vhistQueryView.setGravity(Gravity.CENTER_VERTICAL);
        vhistQueryView.setPadding(dp(10), 0, dp(10), 0);
        vhistQueryView.setSingleLine(true);
        vhistQueryScroll.addView(vhistQueryView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams vtlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        vtop.addView(vhistQueryScroll, vtlp);
        vtop.addView(makeKey("VHIST", "\u2715", 0.6f, true));
        vhistPanel.addView(vtop, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 34 : 40)));
        ScrollView vsv = new ScrollView(this);
        vhistList = new LinearLayout(this);
        vhistList.setOrientation(LinearLayout.VERTICAL);
        vsv.addView(vhistList);
        vhistPanel.addView(vsv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(land ? 56 : 100)));
        root.addView(vhistPanel);
        refreshVhist();

        keysArea = new LinearLayout(this);
        keysArea.setOrientation(LinearLayout.VERTICAL);
        keysArea.setVisibility(tallyMode ? View.GONE : View.VISIBLE);
        root.addView(keysArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        render();
        return rotateMode ? wrapRotated(root) : root;
    }

    /** Turns the whole keyboard 90 degrees in place: the phone and the app above it do not move or
     *  resize at all, only this view's own content is rotated inside the same bottom strip of the
     *  screen the keyboard always occupies.
     *  Two earlier attempts both broke because they forced content's own LAYOUT width down to a
     *  square box before rotating it. That shrank the real measured width every row - including the
     *  scrollable "more tools" row (Paste/Copy/Clear/camera/gallery/...) - was laid out at, so that
     *  row reflowed/overlapped instead of just turning sideways, and the reserved window height no
     *  longer matched what actually got painted, letting the result bleed up over the app above it.
     *  The fix: never touch content's own width or height at all - let it measure and lay out exactly
     *  as it does normally, at the phone's full width. Only the PAINTING is transformed: shrink it
     *  horizontally and stretch it vertically by the inverse amounts (so every row, including the
     *  scrollable one, still measures and renders at its true, working width), then rotate 90 degrees
     *  about its own true centre. That maps content's own (full-width, normal-height) box exactly
     *  onto itself turned sideways - filling the phone's full width with no gap and no overflow,
     *  because the reserved window height is content's own untouched natural height. */
    private View wrapRotated(final View content) {
        final FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(BG);
        content.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        wrap.addView(content);
        wrap.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                int screenW = content.getWidth(), naturalH = content.getHeight();
                if (screenW == 0 || naturalH == 0) return;        // not measured yet - wait for the next pass
                wrap.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                // The rotated result is exactly content's own natural box turned sideways, so the
                // window only ever needs to be as tall as that natural box already was.
                ViewGroup.LayoutParams wlp = wrap.getLayoutParams();
                if (wlp == null) wlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, naturalH);
                else wlp.height = naturalH;
                wrap.setLayoutParams(wlp);
                // content's own LayoutParams/measured size is left exactly as it already is (full
                // width, natural height) - nothing here ever shrinks what any row measures against.
                content.setPivotX(screenW / 2f);
                content.setPivotY(naturalH / 2f);
                content.setScaleX(naturalH / (float) screenW);   // shrinks the painted width down to naturalH...
                content.setScaleY(screenW / (float) naturalH);   // ...and stretches the painted height up to screenW
                content.setRotation(90f);                         // so the 90-degree turn swaps them back to (screenW, naturalH)
            }
        });
        return wrap;
    }

    private String[] rowsFor() {
        String digits = "1 2 3 4 5 6 7 8 9 0";
        switch (layer) {
            case "pad":
                return new String[]{"1 2 3 BACK", "4 5 6 +", "7 8 9 -", "ABC , 0 . ENTER", "CALL WA"};
            case "num":
                return new String[]{digits, "@ # ₹ _ & - + ( ) /", "SYM * \" ' : ; ! ? BACK", "ABC , SPACE . ENTER"};
            case "sym":
                return new String[]{digits, "~ ` | • √ π ÷ × ¶ ∆", "NUM £ € $ ¢ ^ ° = % BACK", "ABC , SPACE . ENTER"};
            default:
                return new String[]{digits, "q w e r t y u i o p", "a s d f g h j k l",
                        "SHIFT z x c v b n m BACK", "NUM , SPACE . ENTER"};
        }
    }

    private void render() {
        keysArea.removeAllViews();
        int h = layer.equals("pad") ? dp(land ? 50 : 68) : dp(land ? 44 : 56);
        for (String row : rowsFor()) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            boolean callRow = row.equals("CALL WA");
            for (String tok : row.split(" ")) {
                float w = 1f;
                if (tok.equals("SPACE")) w = 4.5f;
                else if (callRow) w = 1f;
                else if (tok.length() > 1) w = 1.5f;
                r.addView(makeKey(tok, labelFor(tok), w, callRow));
            }
            keysArea.addView(r, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, callRow ? dp(land ? 32 : 38) : h));
        }
    }

    private String labelFor(String tok) {
        switch (tok) {
            case "SHIFT": return caps ? "⇪" : "⇧";
            case "BACK": return "⌫";
            case "SPACE": return "";
            case "ENTER": return pendingVoice != null ? "\u2713" : "\u21B5";
            case "NUM": return "?123";
            case "SYM": return "=\\<";
            case "ABC": return "ABC";
            case "CALL": return "\uD83D\uDCDE Call";
            case "WA": return "\uD83D\uDCAC WhatsApp";
            default:
                if (layer.equals("abc") && tok.length() == 1 && Character.isLetter(tok.charAt(0)) && (shift || caps)) {
                    return tok.toUpperCase();
                }
                return tok;
        }
    }

    private void setBg(View v, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(6));
        v.setBackground(g);
        v.setTag(color);        // remembered so a press-highlight can restore the real color afterward
    }

    /** Visible press feedback so the user can tell which key registered: lights up + shrinks briefly. */
    private void highlightKey(View v) {
        v.animate().cancel();
        v.animate().scaleX(0.88f).scaleY(0.82f).setDuration(45).start();
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (bg instanceof GradientDrawable) ((GradientDrawable) bg).setColor(ACCENT);
    }

    /** Overflow-row icon: same look/feel as a toolbar key, fixed width since it sits in a scroll row. */
    private TextView overflowKey(LinearLayout row, String token, String label) {
        TextView t = makeKey(token, label, 1f, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), LinearLayout.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        row.addView(t, lp);
        return t;
    }

    private void addOverflow(LinearLayout row, String token, String label) {
        overflowKey(row, token, label);
    }

    private void toggleMore() {
        moreMode = !moreMode;
        if (moreScroll != null) moreScroll.setVisibility(moreMode ? View.VISIBLE : View.GONE);
        if (moreKey != null) moreKey.setText(moreMode ? "\u25B2" : "\u25CF\u25CF\u25CF");
    }

    /** Manual "Wide" layout: screen and app stay exactly as they are, only the keyboard's own
     *  rows get shorter and roomier - the same look it already gets automatically when the phone
     *  is physically turned sideways, just triggered by this button instead. */
    private void toggleWide() {
        wideMode = !wideMode;
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit().putBoolean(KEY_WIDE, wideMode).apply();
        toast(wideMode ? "Wide keys on" : "Wide keys off");
        setInputView(build());
    }

    /** Experimental: the whole keyboard turned 90 degrees, same screen position - see wrapRotated(). */
    private void toggleRotate() {
        rotateMode = !rotateMode;
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ROTATE, rotateMode).apply();
        toast(rotateMode ? "Keyboard rotated" : "Keyboard back to normal");
        setInputView(build());
    }

    private void unhighlightKey(View v) {
        v.animate().cancel();
        v.animate().scaleX(1f).scaleY(1f).setDuration(90).start();
        android.graphics.drawable.Drawable bg = v.getBackground();
        Object orig = v.getTag();
        if (bg instanceof GradientDrawable && orig instanceof Integer) ((GradientDrawable) bg).setColor((Integer) orig);
    }

    private TextView makeKey(final String token, String label, float weight, boolean tool) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.WHITE);
        t.setTextSize(tool ? 15 : (layer.equals("pad") ? 30 : (land ? 20 : 24)));   // letters always big, not just on request
        boolean special = tool || token.length() > 1;
        int color = special ? SPECIAL : KEY;
        if (token.equals("ENTER") || (token.equals("SHIFT") && (shift || caps))) color = ACCENT;
        setBg(t, color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        if (token.equals("CAM")) {          // tap = photo, long press = start video, tap again = stop and save
            final boolean[] fired = new boolean[1];
            final Runnable lp2 = () -> { fired[0] = true; if (!vrecording) toggleVideo(); };
            t.setOnTouchListener((v, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        fired[0] = false;
                        highlightKey(v);
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        ui.postDelayed(lp2, 600);
                        return true;
                    case MotionEvent.ACTION_UP:
                        ui.removeCallbacks(lp2);
                        unhighlightKey(v);
                        if (!fired[0]) { if (vrecording) stopVideo(); else press("CAM"); }   // tap while recording = stop
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        ui.removeCallbacks(lp2);
                        unhighlightKey(v);
                        return true;
                    default:
                        return true;
                }
            });
            return t;
        }
        t.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    highlightKey(v);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    press(token);
                    if (token.equals("BACK")) startRepeat();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    unhighlightKey(v);
                    stopRepeat();
                    return true;
                default:
                    return true;
            }
        });
        return t;
    }

    /* ---------- key handling ---------- */

    private void startRepeat() {
        stopRepeat();
        repeat = new Runnable() {
            @Override public void run() {
                if (pendingVoice != null) voiceBack();
                else if (snipMode) backQuery();
                else if (dirMode) dirKey("BACK");
                else if (vhistMode) vhistKey("BACK");
                else if (tallyMode) calcBack();
                else if (acctMode) acctKey("BACK");
                else { backspace(getCurrentInputConnection()); scheduleSuggest(); }
                ui.postDelayed(this, 55);
            }
        };
        ui.postDelayed(repeat, 400);
    }

    private void stopRepeat() {
        if (repeat != null) { ui.removeCallbacks(repeat); repeat = null; }
    }

    private void press(String tok) {
        InputConnection ic = getCurrentInputConnection();
        scheduleSuggest();
        // Typing something new ends the chance to undo a Clear.
        if (tok.length() == 1 || tok.equals("SPACE") || tok.equals("ENTER") || tok.equals("BACK") || tok.equals("PASTE"))
            forgetCleared();
        if (tok.equals("ENTER") && pendingVoice != null) {      // voice text goes into the field only on Enter
            String v = pendingVoice;
            pendingVoice = null;
            updateVoice(true);
            commitLong(v);
            return;
        }
        if (tok.equals("VAPPLY")) {
            if (pendingVoice != null) { String v = pendingVoice; pendingVoice = null; updateVoice(true); commitLong(v); }
            return;
        }
        if (tok.equals("VCOPY")) {
            if (pendingVoice != null) { copyText(pendingVoice); voiceReplace = true; }   // already used
            return;
        }
        if (pendingVoice != null && voiceKey(tok)) return;
        if (tok.equals("VDISCARD")) { pendingVoice = null; updateVoice(true); return; }
        if (tok.equals("DIRSAVE")) { saveDirEntry(); return; }
        if (tok.equals("CALCINS")) { insertCalcResult(); return; }
        if (tok.equals("CALCGPAY")) { launchPayApp("com.google.android.apps.nbu.paisa.user", "GPay"); return; }
        if (tok.equals("CALCPPE")) { launchPayApp("com.phonepe.app", "PhonePe"); return; }
        if (tallyMode && tok.startsWith("CALC")) {
            String c = tok.substring(4);
            if (c.length() == 1 && Character.isDigit(c.charAt(0))) calcDigit(c);
            else switch (c) {
                case "DOT": calcDot(); break;
                case "BACK": calcBack(); break;
                case "CLR": calcClear(); break;
                case "SIGN": calcSign(); break;
                case "PCT": calcPercent(); break;
                case "ADD": calcOperator('+'); break;
                case "SUB": calcOperator('-'); break;
                case "MUL": calcOperator('\u00D7'); break;
                case "DIV": calcOperator('\u00F7'); break;
                case "EQ": calcEquals(); break;
            }
            return;
        }
        if (tok.startsWith("ACCTTAB")) { acctTab = tok.charAt(7) - '0'; acctEditIndex = -1; acctQuery = ""; refreshAcct(); return; }
        if (tok.equals("ACCTCASH")) { acctModeSel = "Cash"; refreshAcct(); return; }
        if (tok.equals("ACCTGPAY")) { acctModeSel = "GPay"; refreshAcct(); return; }
        if (tok.equals("ACCTSAVE")) { saveAcctEntry(); return; }
        if (dirMode && dirKey(tok)) return;
        if (vhistMode && vhistKey(tok)) return;
        if (tallyMode && !tok.equals("TALLY")) return;   // the calculator grid above already handled its own CALC* tokens
        if (acctMode && acctKey(tok)) return;
        if (snipMode && snipKey(tok)) return;
        switch (tok) {
            case "MORE": toggleMore(); return;
            case "WIDE": toggleWide(); return;
            case "ROTATE": toggleRotate(); return;
            case "SUGG": toggleSugg(); return;
            case "PREVTOG": togglePreview(); return;
            case "VHIST": toggleVhist(); return;
            case "DIR": toggleDir(); return;
            case "ACCT": toggleAcct(); return;
            case "TALLY": toggleTally(); return;
            case "DRAW": {
                imageTarget = editor == null ? null : editor.packageName;
                pendingImage = null;
                pendingText = null;
                Intent di = new Intent(this, DrawActivity.class);
                di.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(di);
                return;
            }
            case "HWRITE": {
                imageTarget = editor == null ? null : editor.packageName;
                pendingImage = null;
                pendingText = null;
                Intent hi = new Intent(this, HandwriteActivity.class);
                hi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(hi);
                return;
            }
            case "SNIP": toggleSnip(); return;
            case "SNIPSAVE": saveSnip(ic); return;
            case "SNIPNEW": editSnip(null); return;
            case "CALL": dialFieldNumber(ic, false); return;
            case "WA": dialFieldNumber(ic, true); return;
            case "SHIFT": {
                long now = System.currentTimeMillis();
                if (now - lastShiftTap < 350) { caps = true; shift = false; }
                else if (caps) { caps = false; shift = false; }
                else shift = !shift;
                lastShiftTap = now;
                render();
                return;
            }
            case "BACK":
                if (typedHere.length() > 0) typedHere.setLength(typedHere.length() - 1);
                backspace(ic);
                scheduleSuggest();     // the app's own onUpdateSelection callback is not reliable enough to depend on
                return;
            case "SPACE": learnTyped(ic); rememberEmailNow(ic); typedSinceSave = true; typedHere.append(' '); if (ic != null) ic.commitText(" ", 1); scheduleSuggest(); return;
            case "ENTER": enter(ic); return;
            case "CAM": {
                Intent ci = new Intent(this, SnapActivity.class);
                ci.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(ci);
                return;
            }
            case "OCR": {
                Intent oi = new Intent(this, OcrActivity.class);
                oi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(oi);
                return;
            }
            case "PAD": layer = layer.equals("pad") ? "abc" : "pad"; render(); return;
            case "NUM": layer = "num"; render(); return;
            case "SYM": layer = "sym"; render(); return;
            case "ABC": layer = "abc"; render(); return;
            case "PASTE": paste(ic); scheduleSuggest(); return;
            case "COPY": copyAll(ic); return;
            case "CLEAR": clearOrUndo(ic); return;
            case "MIC": toggleMic(); return;
            case "PROV": cycleProvider(); return;
            case "GLOBE": switchKeyboard(); return;
            default:
                if (ic == null) return;
                String ch = tok;
                if (tok.length() == 1 && !Suggest.wordChar(tok.charAt(0))) learnTyped(ic);
                if (layer.equals("abc") && (shift || caps)) ch = tok.toUpperCase();
                typedHere.append(ch);
                typedSinceSave = true;
                ic.commitText(ch, 1);
                scheduleSuggest();
                if (shift && !caps) { shift = false; render(); }
        }
    }

    /* ---------- saved voice recordings (last 10) ---------- */

    private void toggleVhist() {
        vhistMode = !vhistMode;
        vhistQuery = "";
        if (vhistPanel != null) vhistPanel.setVisibility(vhistMode ? View.VISIBLE : View.GONE);
        refreshVhist();
    }

    /** While the voice-history panel is open, typing searches by title (or sets one - see TITLE below). */
    private boolean vhistKey(String tok) {
        switch (tok) {
            case "BACK": if (!vhistQuery.isEmpty()) { vhistQuery = vhistQuery.substring(0, vhistQuery.length() - 1); refreshVhist(); } return true;
            case "SPACE": vhistQuery += " "; refreshVhist(); return true;
            case "ENTER": return true;
            default:
                if (tok.length() != 1) return false;
                String ch = (layer.equals("abc") && (shift || caps)) ? tok.toUpperCase() : tok;
                vhistQuery += ch;
                if (shift && !caps) { shift = false; render(); }
                refreshVhist();
                return true;
        }
    }

    private TextView smallBtn(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(15);
        setBg(t, SPECIAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(36));
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        return t;
    }

    /** Wider, text-labelled button for the voice-history row, so its action is unambiguous (unlike a bare icon). */
    private TextView wideBtn(String label, int color) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(12);
        setBg(t, color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(78), dp(36));
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        return t;
    }

    private void copyText(String text) {
        if (text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("text", text));
        toast("Copied");
    }

    private void refreshVhist() {
        if (vhistList == null || vhistQueryView == null) return;
        if (vhistQuery.isEmpty()) {
            vhistQueryView.setText("Search by title, or type one then tap Title/Note on an entry");
            vhistQueryView.setTextColor(0xFF8A90A0);
        } else { vhistQueryView.setText(vhistQuery); vhistQueryView.setTextColor(Color.WHITE); }
        if (vhistQueryScroll != null) vhistQueryScroll.post(() -> vhistQueryScroll.fullScroll(View.FOCUS_RIGHT));
        vhistList.removeAllViews();
        if (!vhistMode) return;
        List<String[]> all = VoiceHistory.load(this);
        String q = vhistQuery.trim().toLowerCase();
        if (all.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("No saved recordings yet. Each voice typing recording is kept here automatically.");
            none.setTextColor(0xFF8A90A0);
            none.setTextSize(13);
            none.setPadding(dp(10), dp(6), dp(10), dp(6));
            vhistList.addView(none);
            return;
        }
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd MMM, HH:mm:ss", java.util.Locale.getDefault());
        int shown = 0;
        for (final String[] e : all) {
            final String name = e[0];
            final String title = e.length >= 3 ? e[2] : "";
            final String note = e.length >= 4 ? e[3] : "";
            final String said = e.length >= 5 ? e[4] : "";   // the transcribed text, once there is one
            if (!q.isEmpty() && !title.toLowerCase().contains(q)) continue;
            shown++;
            long when = 0;
            try { when = Long.parseLong(e[1]); } catch (Exception ignored) { }
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            TextView ts = new TextView(this);
            ts.setText((title.isEmpty() ? "" : title + "  \u00b7  ") + fmt.format(new java.util.Date(when)));
            ts.setSingleLine(true);
            ts.setTextColor(Color.WHITE);
            ts.setTextSize(13);
            ts.setPadding(dp(10), dp(4), dp(10), dp(2));
            setBg(ts, KEY);
            block.addView(ts, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28)));
            if (!note.isEmpty()) {
                TextView nv = new TextView(this);
                nv.setText(note);
                nv.setTextColor(0xFFB9C0CC);
                nv.setTextSize(12);
                nv.setMaxLines(3);
                nv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                nv.setPadding(dp(10), dp(2), dp(10), dp(4));
                setBg(nv, KEY);
                block.addView(nv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            if (!said.isEmpty()) {
                TextView tv = new TextView(this);
                tv.setText(said);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(14);
                tv.setMaxLines(4);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tv.setPadding(dp(10), dp(4), dp(10), dp(6));
                setBg(tv, 0xFF14301F);
                block.addView(tv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            HorizontalScrollView btnScroll = new HorizontalScrollView(this);
            btnScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            TextView play = smallBtn("▶");
            TextView stop = smallBtn("⏹");
            TextView retry = wideBtn("Transcribe", ACCENT);
            TextView titleBtn = wideBtn("Title", SPECIAL);
            TextView noteBtn = wideBtn("Note", SPECIAL);
            TextView del = smallBtn("✕");
            play.setOnClickListener(v -> playVoice(name));
            stop.setOnClickListener(v -> stopVoicePlay());
            retry.setOnClickListener(v -> retryVoice(name));
            titleBtn.setOnClickListener(v -> {
                VoiceHistory.setTitle(this, name, vhistQuery.trim());
                toast(vhistQuery.trim().isEmpty() ? "Title cleared" : "Title saved");
                vhistQuery = "";
                refreshVhist();
            });
            noteBtn.setOnClickListener(v -> {
                VoiceHistory.setNote(this, name, vhistQuery.trim());
                toast(vhistQuery.trim().isEmpty() ? "Note cleared" : "Note saved");
                vhistQuery = "";
                refreshVhist();
            });
            armDelete(del, () -> { VoiceHistory.remove(this, name); refreshVhist(); });
            btns.addView(play);
            btns.addView(stop);
            btns.addView(retry);
            if (!said.isEmpty()) {
                TextView copy = wideBtn("Copy", ACCENT);
                copy.setOnClickListener(v -> copyText(said));
                btns.addView(copy);
            }
            btns.addView(titleBtn);
            btns.addView(noteBtn);
            btns.addView(del);
            btnScroll.addView(btns);
            block.addView(btnScroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(dp(2), dp(2), dp(2), dp(4));
            vhistList.addView(block, rlp);
        }
        if (shown == 0) {
            TextView none = new TextView(this);
            none.setText("No match");
            none.setTextColor(0xFF8A90A0);
            none.setTextSize(13);
            none.setPadding(dp(10), dp(6), dp(10), dp(6));
            vhistList.addView(none);
        }
    }

    private void playVoice(String name) {
        try {
            if (vPlayer != null) { vPlayer.release(); vPlayer = null; }
            File f = new File(VoiceHistory.dir(this), name);
            if (!f.exists()) { toast("Recording missing"); return; }
            vPlayer = new MediaPlayer();
            vPlayer.setDataSource(f.getAbsolutePath());
            vPlayer.setAudioStreamType(AudioManager.STREAM_MUSIC);
            vPlayer.setOnCompletionListener(mp -> { mp.release(); if (vPlayer == mp) vPlayer = null; });
            vPlayer.prepare();
            vPlayer.start();
        } catch (Exception e) {
            toast("Could not play the recording");
        }
    }

    private void stopVoicePlay() {
        if (vPlayer != null) {
            try { if (vPlayer.isPlaying()) vPlayer.stop(); } catch (Exception ignored) { }
            try { vPlayer.release(); } catch (Exception ignored) { }
            vPlayer = null;
        }
    }

    private void retryVoice(String name) {
        if (busy) { toast("Please wait"); return; }
        File f = new File(VoiceHistory.dir(this), name);
        if (!f.exists()) { toast("Recording missing"); return; }
        voiceReplace = true;
        transcribeFileAsync(f);
    }

    /* ---------- snippets (title + content) ---------- */

    private void voiceBack() {
        if (pendingVoice == null || vCursor <= 0) return;
        int n = (vCursor >= 2 && Character.isLowSurrogate(pendingVoice.charAt(vCursor - 1))) ? 2 : 1;
        pendingVoice = pendingVoice.substring(0, vCursor - n) + pendingVoice.substring(vCursor);
        vCursor -= n;
        updateVoice(false);
    }

    private void voiceInsert(String x) {
        pendingVoice = pendingVoice.substring(0, vCursor) + x + pendingVoice.substring(vCursor);
        vCursor += x.length();
        updateVoice(false);
    }

    /** While the voice preview is open, the keys edit the preview text instead of the app's field. */
    private boolean voiceKey(String tok) {
        switch (tok) {
            case "VLEFT": if (vCursor > 0) { vCursor--; updateVoice(false); } return true;
            case "VRIGHT": if (vCursor < pendingVoice.length()) { vCursor++; updateVoice(false); } return true;
            case "BACK": voiceBack(); return true;
            case "SPACE": voiceInsert(" "); return true;
            default:
                if (tok.length() != 1) return false;
                String ch = (layer.equals("abc") && (shift || caps)) ? tok.toUpperCase() : tok;
                voiceInsert(ch);
                if (shift && !caps) { shift = false; render(); }
                return true;
        }
    }

    private void updateVoice(boolean rerender) {
        if (voiceRow == null) return;
        voiceRow.setVisibility(pendingVoice == null ? View.GONE : View.VISIBLE);
        if (pendingVoice != null) {
            vCursor = Math.max(0, Math.min(pendingVoice.length(), vCursor));
            android.text.SpannableString sp = new android.text.SpannableString(
                    pendingVoice.substring(0, vCursor) + "|" + pendingVoice.substring(vCursor));
            sp.setSpan(new android.text.style.ForegroundColorSpan(0xFF5BC0FF), vCursor, vCursor + 1, 0);
            sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), vCursor, vCursor + 1, 0);
            voiceText.setText(sp);
            voiceText.post(() -> {
                android.text.Layout l = voiceText.getLayout();
                if (l == null || voiceScroll == null) return;
                voiceScroll.scrollTo(0, Math.max(0, l.getLineTop(l.getLineForOffset(vCursor)) - dp(8)));
            });
        }
        if (rerender && keysArea != null) render();
    }

    /* ---------- phone directory (name + number, with Call / WhatsApp) ---------- */

    private void toggleDir() {
        dirMode = !dirMode;
        dirQuery = "";
        if (dirPanel != null) dirPanel.setVisibility(dirMode ? View.VISIBLE : View.GONE);
        refreshDir();
    }

    /** While the directory panel is open, typing goes into its own search/entry box. */
    private boolean dirKey(String tok) {
        switch (tok) {
            case "BACK": if (!dirQuery.isEmpty()) { dirQuery = dirQuery.substring(0, dirQuery.length() - 1); refreshDir(); } return true;
            case "SPACE": dirQuery += " "; refreshDir(); return true;
            case "ENTER": return true;
            default:
                if (tok.length() != 1) return false;
                String ch = (layer.equals("abc") && (shift || caps)) ? tok.toUpperCase() : tok;
                dirQuery += ch;
                if (shift && !caps) { shift = false; render(); }
                refreshDir();
                return true;
        }
    }

    private void saveDirEntry() {
        int comma = dirQuery.indexOf(',');
        if (comma <= 0 || comma == dirQuery.length() - 1) {
            toast("Type: Name, Number  then tap + Add");
            return;
        }
        String name = dirQuery.substring(0, comma).trim();
        String phone = dirQuery.substring(comma + 1).trim();
        if (name.isEmpty() || phone.isEmpty()) { toast("Type: Name, Number  then tap + Add"); return; }
        Directory.add(this, name, phone);
        dirQuery = "";
        refreshDir();
        toast("Saved");
    }

    private void refreshDir() {
        if (dirList == null || dirQueryView == null) return;
        if (dirQuery.isEmpty()) { dirQueryView.setText("Search, or type: Name, Number"); dirQueryView.setTextColor(0xFF8A90A0); }
        else { dirQueryView.setText(dirQuery); dirQueryView.setTextColor(Color.WHITE); }
        if (dirQueryScroll != null) dirQueryScroll.post(() -> dirQueryScroll.fullScroll(View.FOCUS_RIGHT));
        dirList.removeAllViews();
        if (!dirMode) return;
        String q = dirQuery.trim().toLowerCase();
        boolean isEntryDraft = q.contains(",");
        List<String[]> all = Directory.load(this);
        int shown = 0;
        for (int i = 0; i < all.size(); i++) {
            final String[] e = all.get(i);
            final int idx = i;
            if (!isEntryDraft && !q.isEmpty() && !e[0].toLowerCase().contains(q) && !e[1].toLowerCase().contains(q)) continue;
            shown++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView info = new TextView(this);
            info.setText(e[0] + "  " + e[1]);
            info.setSingleLine(true);
            info.setTextColor(Color.WHITE);
            info.setTextSize(14);
            info.setPadding(dp(10), 0, dp(6), 0);
            setBg(info, KEY);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            row.addView(info, ilp);
            TextView insert = smallBtn("\u2398");
            TextView call = smallBtn("\uD83D\uDCDE");
            TextView wa = smallBtn("\uD83D\uDCAC");
            TextView del = smallBtn("✕");
            insert.setOnClickListener(v -> {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.commitText(e[0] + ": " + e[1] + " ", 1);
                scheduleSuggest();
            });
            call.setOnClickListener(v -> {
                Intent ci = new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + android.net.Uri.encode(e[1])));
                ci.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(ci); } catch (Exception ex) { toast("No dialer app found"); }
            });
            wa.setOnClickListener(v -> {
                String digits = e[1].replaceAll("[^0-9+]", "");
                Intent wi = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/" + digits));
                wi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(wi); } catch (Exception ex) { toast("WhatsApp not available"); }
            });
            armDelete(del, () -> { Directory.remove(this, idx); refreshDir(); });
            row.addView(insert);
            row.addView(call);
            row.addView(wa);
            row.addView(del);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
            rlp.setMargins(dp(2), dp(2), dp(2), dp(2));
            dirList.addView(row, rlp);
        }
        if (shown == 0) {
            TextView none = new TextView(this);
            none.setText(all.isEmpty() ? "No contacts yet. Type Name, Number (e.g. Jenson, 0501234567) and tap + Add."
                    : "No match");
            none.setTextColor(0xFF8A90A0);
            none.setTextSize(13);
            none.setPadding(dp(10), dp(6), dp(10), dp(6));
            dirList.addView(none);
        }
    }

    /* ---------- simple accounts: Payment / Receipt vouchers + a month report ---------- */

    private void toggleAcct() {
        acctMode = !acctMode;
        acctQuery = ""; acctEditIndex = -1;
        if (acctPanel != null) acctPanel.setVisibility(acctMode ? View.VISIBLE : View.GONE);
        refreshAcct();
    }

    /** Only digits/comma/decimal point go into the reason-and-amount draft; everything else is
     *  swallowed so a stray tap on the real keyboard underneath (hidden by the tabs/list above it)
     *  can't type into the real field. The Report tab has no draft at all, so it swallows every key. */
    private boolean acctKey(String tok) {
        if (acctTab == 2) return tok.length() == 1 || tok.equals("BACK") || tok.equals("SPACE") || tok.equals("ENTER");
        switch (tok) {
            case "BACK": if (!acctQuery.isEmpty()) { acctQuery = acctQuery.substring(0, acctQuery.length() - 1); refreshAcct(); } return true;
            case "SPACE": acctQuery += " "; refreshAcct(); return true;
            case "ENTER": return true;
            default:
                if (tok.length() != 1) return false;   // not ours - let it fall through (e.g. "ACCT", the close button)
                acctQuery += tok; refreshAcct(); return true;
        }
    }

    private void saveAcctEntry() {
        int comma = acctQuery.indexOf(',');
        if (comma < 0) { toast("Type: Reason, Amount"); return; }
        String reason = acctQuery.substring(0, comma).trim();
        double amt;
        try { amt = Double.parseDouble(acctQuery.substring(comma + 1).trim()); } catch (Exception e) { toast("Amount is not a number"); return; }
        if (reason.isEmpty() || amt == 0) { toast("Type: Reason, Amount"); return; }
        Accounts.Entry e = new Accounts.Entry();
        e.receipt = acctTab == 1;
        e.reason = reason;
        e.amount = amt;
        e.mode = acctModeSel;
        if (acctEditIndex >= 0) {
            e.time = Accounts.load(this).get(acctEditIndex).time;   // an edit keeps its original date
            Accounts.update(this, acctEditIndex, e);
        } else {
            e.time = System.currentTimeMillis();
            Accounts.add(this, e);
        }
        acctQuery = ""; acctEditIndex = -1;
        refreshAcct();
    }

    private void editAcctEntry(int index, Accounts.Entry e) {
        acctTab = e.receipt ? 1 : 0;
        acctQuery = e.reason + ", " + trimZeros(e.amount);
        acctModeSel = e.mode;
        acctEditIndex = index;
        refreshAcct();
    }

    private void refreshAcct() {
        if (acctList == null) return;
        boolean form = acctTab != 2;
        if (acctTabPay != null) {
            setBg(acctTabPay, acctTab == 0 ? ACCENT : SPECIAL);
            setBg(acctTabRcpt, acctTab == 1 ? ACCENT : SPECIAL);
            setBg(acctTabReport, acctTab == 2 ? ACCENT : SPECIAL);
            setBg(acctModeCash, acctModeSel.equals("Cash") ? ACCENT : SPECIAL);
            setBg(acctModeGpay, acctModeSel.equals("GPay") ? ACCENT : SPECIAL);
        }
        if (acctQueryView != null) {
            ((View) acctQueryScroll.getParent()).setVisibility(form ? View.VISIBLE : View.GONE);
            if (acctQuery.isEmpty()) { acctQueryView.setText("Reason, Amount"); acctQueryView.setTextColor(0xFF8A90A0); }
            else { acctQueryView.setText(acctQuery); acctQueryView.setTextColor(Color.WHITE); }
            acctQueryScroll.post(() -> acctQueryScroll.fullScroll(View.FOCUS_RIGHT));
        }
        acctBalanceView.setVisibility(acctTab == 2 ? View.VISIBLE : View.GONE);
        acctList.removeAllViews();
        if (!acctMode) return;
        List<Accounts.Entry> all = Accounts.load(this);
        if (acctTab == 2) { renderAcctReport(all); return; }
        boolean wantReceipt = acctTab == 1;
        for (int i = all.size() - 1; i >= 0; i--) {
            Accounts.Entry e = all.get(i);
            if (e.receipt != wantReceipt) continue;
            addAcctRow(i, e, false);
        }
        if (acctList.getChildCount() == 0) addAcctPlaceholder("No " + (wantReceipt ? "receipts" : "payments") + " yet.");
    }

    private void renderAcctReport(List<Accounts.Entry> all) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1);
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0);
        long monthStart = cal.getTimeInMillis();
        double opening = Accounts.balanceBefore(all, monthStart);
        double closing = opening;
        int shown = 0;
        for (int i = 0; i < all.size(); i++) {
            Accounts.Entry e = all.get(i);
            if (e.time < monthStart) continue;
            closing += e.receipt ? e.amount : -e.amount;
            addAcctRow(i, e, true);
            shown++;
        }
        if (shown == 0) addAcctPlaceholder("No entries this month.");
        acctBalanceView.setText("Opening: " + trimZeros(opening) + "    Closing: " + trimZeros(closing));
    }

    private void addAcctRow(int index, Accounts.Entry e, boolean withType) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView info = new TextView(this);
        String sign = e.receipt ? "+" : "-";
        info.setText((withType ? (e.receipt ? "Rcpt " : "Pay ") : "") + e.reason + "  " + sign + trimZeros(e.amount) + " (" + e.mode + ")");
        info.setSingleLine(true);
        info.setTextColor(e.receipt ? 0xFF3DDC84 : 0xFFFF6B6B);
        info.setTextSize(14);
        info.setPadding(dp(10), 0, dp(6), 0);
        setBg(info, KEY);
        row.addView(info, new LinearLayout.LayoutParams(0, dp(34), 1f));
        TextView edit = smallBtn("\u270E");
        edit.setOnClickListener(v -> editAcctEntry(index, e));
        TextView del = smallBtn("\u2715");
        armDelete(del, () -> { Accounts.remove(this, index); refreshAcct(); });
        row.addView(edit);
        row.addView(del);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        rlp.setMargins(dp(2), dp(2), dp(2), dp(2));
        acctList.addView(row, rlp);
    }

    private void addAcctPlaceholder(String msg) {
        TextView none = new TextView(this);
        none.setText(msg);
        none.setTextColor(0xFF8A90A0);
        none.setTextSize(13);
        none.setPadding(dp(10), dp(6), dp(10), dp(6));
        acctList.addView(none);
    }

    /** First tap arms a "Sure?" confirm instead of deleting right away; a second tap within the
     *  window actually deletes. Avoids a stray tap wiping a directory/voice/tally entry with no undo. */
    private void armDelete(TextView del, Runnable action) {
        final boolean[] armed = {false};
        del.setOnClickListener(v -> {
            if (armed[0]) { action.run(); return; }
            armed[0] = true;
            del.setText("Sure?");
            setBg(del, REC);
            ui.postDelayed(() -> {
                if (armed[0]) { armed[0] = false; del.setText("\u2715"); setBg(del, SPECIAL); }
            }, 2500);
        });
    }

    /* ---------- calculator (phone-style: +, -, x, /, %, +/-, running chained result) ---------- */

    private String calcDisplay = "0";     // the number currently being typed/shown
    private Double calcAcc;               // the running result so far, or null if nothing pending
    private Character calcOp;             // the operator waiting to be applied to calcAcc, or null
    private boolean calcFresh = true;      // next digit starts a brand-new number instead of extending this one

    private void toggleTally() {
        tallyMode = !tallyMode;
        calcDisplay = "0"; calcAcc = null; calcOp = null; calcFresh = true;
        if (tallyPanel != null) tallyPanel.setVisibility(tallyMode ? View.VISIBLE : View.GONE);
        if (keysArea != null) keysArea.setVisibility(tallyMode ? View.GONE : View.VISIBLE);
        refreshTally();
    }

    private void calcDigit(String d) {
        if (calcFresh) { calcDisplay = d; calcFresh = false; }
        else if (calcDisplay.equals("0")) calcDisplay = d;
        else if (calcDisplay.length() < 15) calcDisplay += d;
        refreshTally();
    }

    private void calcDot() {
        if (calcFresh) { calcDisplay = "0."; calcFresh = false; }
        else if (!calcDisplay.contains(".")) calcDisplay += ".";
        refreshTally();
    }

    private void calcBack() {
        if (calcFresh) return;
        calcDisplay = calcDisplay.length() > 1 ? calcDisplay.substring(0, calcDisplay.length() - 1) : "0";
        refreshTally();
    }

    private void calcClear() {
        calcDisplay = "0"; calcAcc = null; calcOp = null; calcFresh = true;
        refreshTally();
    }

    private void calcSign() {
        if (calcDisplay.equals("0")) return;
        calcDisplay = calcDisplay.startsWith("-") ? calcDisplay.substring(1) : "-" + calcDisplay;
        refreshTally();
    }

    private void calcPercent() {
        double v = parseCalc(calcDisplay);
        // 20% of whatever is already accumulated, same as a real calculator - plain 20% with nothing
        // pending would otherwise always collapse to 0.2, which is rarely what "%" is pressed for.
        v = calcAcc != null ? calcAcc * (v / 100.0) : v / 100.0;
        calcDisplay = trimZeros(v);
        refreshTally();
    }

    /** Applies whatever operator is still pending (if any) between calcAcc and the number just
     *  typed, then arms the next operator - this is how +,-,x,/ chain without a full expression
     *  parser: each operator press settles the previous one immediately, like a real calculator. */
    private void calcOperator(char op) {
        double cur = parseCalc(calcDisplay);
        if (calcOp != null && !calcFresh) cur = applyOp(calcAcc, cur, calcOp);
        else if (calcAcc != null && calcFresh) cur = calcAcc;    // pressing another operator before typing a number just swaps it
        calcAcc = cur;
        calcOp = op;
        calcDisplay = trimZeros(cur);
        calcFresh = true;
        refreshTally();
    }

    private void calcEquals() {
        double cur = parseCalc(calcDisplay);
        if (calcOp != null) { cur = applyOp(calcAcc, cur, calcOp); calcAcc = null; calcOp = null; }
        calcDisplay = trimZeros(cur);
        calcFresh = true;
        refreshTally();
    }

    private double applyOp(double a, double b, char op) {
        switch (op) {
            case '+': return a + b;
            case '-': return a - b;
            case '\u00D7': return a * b;
            case '\u00F7': return b == 0 ? 0 : a / b;
            default: return b;
        }
    }

    private double parseCalc(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    private void insertCalcResult() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.commitText(calcDisplay, 1);
        scheduleSuggest();
    }

    /** There is no contact/UPI-ID on hand here to build a "pay to X" deep link, so this copies the
     *  amount and just opens the app's own home screen - the user picks who to pay there and pastes
     *  the amount in when it asks. */
    private void launchPayApp(String pkg, String label) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("amount", calcDisplay));
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { toast(label + " is not installed"); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); toast("Copied " + calcDisplay + " - paste it in " + label); }
        catch (Exception ex) { toast("Could not open " + label); }
    }

    private void refreshTally() {
        if (tallyQueryView == null) return;
        tallyQueryView.setText(calcDisplay);
        tallyQueryView.setTextColor(Color.WHITE);
        if (tallyQueryScroll != null) tallyQueryScroll.post(() -> tallyQueryScroll.fullScroll(View.FOCUS_RIGHT));
    }

    /** Drops a trailing ".00" so whole-number totals don't show fake decimal precision. */
    private String trimZeros(double v) {
        if (v == Math.rint(v) && !Double.isInfinite(v)) return String.valueOf((long) v);
        return String.format(java.util.Locale.getDefault(), "%.2f", v);
    }

    private void toggleSnip() {
        snipMode = !snipMode;
        query = "";
        filesOpen = null;
        if (snipPanel != null) snipPanel.setVisibility(snipMode ? View.VISIBLE : View.GONE);
        refreshSnips();
    }

    private void backQuery() {
        if (!query.isEmpty()) { query = query.substring(0, query.length() - 1); refreshSnips(); }
    }

    /** While the snippet panel is open, typing goes to the search box instead of the field. */
    private boolean snipKey(String tok) {
        switch (tok) {
            case "BACK": backQuery(); return true;
            case "SPACE": query += " "; refreshSnips(); return true;
            case "ENTER": return true;
            default:
                if (tok.length() != 1) return false;
                String ch = (layer.equals("abc") && (shift || caps)) ? tok.toUpperCase() : tok;
                query += ch;
                if (shift && !caps) { shift = false; render(); }
                refreshSnips();
                return true;
        }
    }

    private void refreshSnips() {
        if (snipList == null || queryView == null) return;
        if (query.isEmpty()) { queryView.setText("Search title..."); queryView.setTextColor(0xFF8A90A0); }
        else { queryView.setText(query); queryView.setTextColor(Color.WHITE); }
        snipList.removeAllViews();
        if (!snipMode) return;
        String q = query.trim().toLowerCase();
        List<Snippets.Item> all = Snippets.load(this);
        int shown = 0;
        for (final Snippets.Item sn : all) {
            if (!q.isEmpty() && !sn.title.toLowerCase().contains(q) && !sn.content.toLowerCase().contains(q)) continue;
            shown++;
            TextView row = new TextView(this);
            String prev = sn.content.replace('\n', ' ');
            if (prev.length() > 50) prev = prev.substring(0, 50) + "...";
            row.setText(prev.isEmpty() ? sn.title : sn.title + "  -  " + prev);
            row.setSingleLine(true);
            row.setTextColor(Color.WHITE);
            row.setTextSize(15);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), 0, dp(10), 0);
            setBg(row, KEY);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.setOnClickListener(v -> {
                if (sn.content.isEmpty()) { showFiles(sn.id); return; }
                commitLong(sn.content);
                toggleSnip();
            });
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.addView(row, new LinearLayout.LayoutParams(0, dp(38), 1f));
            if (!sn.files.isEmpty()) {
                TextView clip = smallBtn("\uD83D\uDCCE" + sn.files.size());
                clip.setOnClickListener(v -> showFiles(sn.id));
                line.addView(clip);
            }
            TextView edit = smallBtn("\u270E");
            edit.setOnClickListener(v -> editSnip(sn.id));
            line.addView(edit);
            lp.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            snipList.addView(line, lp);
            if (sn.id.equals(filesOpen)) for (Snippets.Att a : sn.files) addFileRows(sn.id, a);
        }
        if (shown == 0) {
            TextView none = new TextView(this);
            none.setText(all.isEmpty()
                    ? "No snippets yet. Tap + New, or type the content in the field, then type a title here and tap + Save."
                    : "No match");
            none.setTextColor(0xFF8A90A0);
            none.setTextSize(13);
            none.setPadding(dp(10), dp(6), dp(10), dp(6));
            snipList.addView(none);
        }
    }

    /** The editor is a normal page, so this keyboard can type into it. */
    private void editSnip(String id) {
        if (snipMode) toggleSnip();
        Intent i = new Intent(this, SnippetActivity.class);
        if (id != null) i.putExtra(SnippetActivity.EXTRA_ID, id);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
    }

    private void showFiles(String id) {
        filesOpen = id.equals(filesOpen) ? null : id;
        refreshSnips();
    }

    /** A file's name, then what can be done with it. */
    private void addFileRows(String snippetId, Snippets.Att a) {
        TextView name = new TextView(this);
        name.setText(a.name);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setTextColor(0xFFC8CCD8);
        name.setTextSize(13);
        name.setPadding(dp(12), dp(4), dp(8), 0);
        snipList.addView(name);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        fileButton(line, "Send", () -> sendFile(a));
        fileButton(line, "Download", () -> {
            try { FileActions.download(this, a); toast("Saved to Downloads"); }
            catch (Exception e) { toast("Download failed - open the snippet with \u270E and download there"); }
        });
        fileButton(line, "Share", () -> {
            try { startActivity(FileActions.shareIntent(this, a, null)); }
            catch (Exception e) { toast("Cannot share this file"); }
        });
        fileButton(line, "Link", () -> insertLink(snippetId, a));
        snipList.addView(line);
    }

    private void fileButton(LinearLayout line, String label, Runnable action) {
        TextView b = smallBtn(label);
        b.setTextSize(13);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1f);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        line.addView(b, lp);
    }

    /** Into the box when it takes this kind of file from a keyboard, otherwise shared to the same app. */
    private void sendFile(Snippets.Att a) {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (Build.VERSION.SDK_INT >= 25 && ic != null && ei != null && ei.contentMimeTypes != null) {
            for (String m : ei.contentMimeTypes) {
                if (m == null || !android.content.ClipDescription.compareMimeTypes(a.mime, m)) continue;
                try {
                    if (ic.commitContent(new android.view.inputmethod.InputContentInfo(FileShare.uri(this, a),
                                    new android.content.ClipDescription(a.name, new String[]{a.mime}), null),
                            InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)) return;
                } catch (Exception ignored) { }
                break;
            }
        }
        String app = ei == null ? null : ei.packageName;
        if (app != null && !app.equals(getPackageName())) {
            try { startActivity(FileActions.shareIntent(this, a, app)); return; }
            catch (Exception ignored) { }
        }
        try { startActivity(FileActions.shareIntent(this, a, null)); }
        catch (Exception e) { toast("Cannot send this file"); }
    }

    /** Types the file's link, uploading it first if it has none. */
    private void insertLink(String snippetId, Snippets.Att a) {
        if (!a.link.isEmpty()) { commitLong(a.link); return; }
        toast("Uploading...");
        EditorInfo from = getCurrentInputEditorInfo();
        String app = from == null ? null : from.packageName;
        new Thread(() -> {
            try {
                String url = FileActions.upload(this, a);
                ui.post(() -> {
                    FileActions.rememberLink(this, snippetId, a.id, url);
                    refreshSnips();
                    EditorInfo now = getCurrentInputEditorInfo();
                    if (getCurrentInputConnection() != null && now != null && app != null && app.equals(now.packageName)
                            && isInputViewShown()) commitLong(url);
                    else { copyText(url); toast("Link copied"); }
                });
            } catch (Exception e) {
                ui.post(() -> toast("Upload failed: " + e.getMessage()));
            }
        }).start();
    }

    private void saveSnip(InputConnection ic) {
        String text = fieldText(ic);
        if (text.trim().isEmpty()) { toast("Type the content in the text field first"); return; }
        String title = query.trim();
        if (title.isEmpty()) {
            title = text.trim().replace('\n', ' ');
            if (title.length() > 25) title = title.substring(0, 25);
        }
        Snippets.add(this, title, text);
        query = "";
        refreshSnips();
        toast("Saved");
    }

    private String fieldText(InputConnection ic) {
        if (ic == null) return "";
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) return sel.toString();
        CharSequence b = ic.getTextBeforeCursor(100000, 0);
        CharSequence a = ic.getTextAfterCursor(100000, 0);
        return (b == null ? "" : b.toString()) + (a == null ? "" : a.toString());
    }

    /** Number-pad helper: call, or open WhatsApp with, the phone number currently in the field. */
    private void dialFieldNumber(InputConnection ic, boolean whatsapp) {
        String raw = fieldText(ic).trim();
        String digits = raw.replaceAll("[^0-9+]", "");
        if (digits.isEmpty()) { toast("Type the number in the field first"); return; }
        try {
            if (whatsapp) {
                Intent wi = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/" + digits));
                wi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(wi);
            } else {
                Intent ci = new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + android.net.Uri.encode(digits)));
                ci.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(ci);
            }
        } catch (Exception e) {
            toast(whatsapp ? "WhatsApp not available" : "No dialer app found");
        }
    }

    private void enter(InputConnection ic) {
        learnTyped(ic);
        rememberEmailNow(ic);
        if (ic != null && mayRemember() && mayLearn()) lastLine = lineBefore(ic);
        flushLine();
        typedHere.setLength(0);
        if (editor != null && ic != null) {
            int action = editor.imeOptions & EditorInfo.IME_MASK_ACTION;
            boolean multi = (editor.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
            boolean noAction = (editor.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
            if (!multi && !noAction && action != EditorInfo.IME_ACTION_NONE
                    && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(action);
                return;
            }
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    /** sendDownUpKeyEvents(KEYCODE_DEL) alone only works in apps that bother to turn a raw key
     *  event back into a delete - several modern text boxes (Compose, WebView, custom editors)
     *  don't, and the backspace key silently does nothing in them. Deleting through the
     *  InputConnection directly is the documented, always-supported way to do this. */
    private void backspace(InputConnection ic) {
        if (ic == null) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); return; }
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) { ic.commitText("", 1); return; }
        CharSequence before = ic.getTextBeforeCursor(2, 0);
        int n = (before != null && before.length() == 2
                && Character.isSurrogatePair(before.charAt(0), before.charAt(1))) ? 2 : 1;
        ic.deleteSurroundingText(n, 0);
    }

    private void paste(InputConnection ic) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData d = cm == null ? null : cm.getPrimaryClip();
        if (d == null || d.getItemCount() == 0 || ic == null) return;
        android.net.Uri u = d.getItemAt(0).getUri();
        if (u != null && d.getDescription() != null && d.getDescription().hasMimeType("image/*")) {
            // coerceToText would read the picture file itself and type its raw bytes ("PNG...")
            insertImage(ic, getCurrentInputEditorInfo(), u);
            return;
        }
        CharSequence s = d.getItemAt(0).coerceToText(this);
        if (s != null && s.length() > 0) ic.commitText(s, 1);
    }

    private void copyAll(InputConnection ic) {
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        String text;
        if (sel != null && sel.length() > 0) {
            text = sel.toString();
        } else {
            CharSequence b = ic.getTextBeforeCursor(100000, 0);
            CharSequence a = ic.getTextAfterCursor(100000, 0);
            text = (b == null ? "" : b.toString()) + (a == null ? "" : a.toString());
        }
        if (text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", text));
        toast("Copied");
    }

    private void switchKeyboard() {
        if (Build.VERSION.SDK_INT >= 28 && switchToPreviousInputMethod()) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /** Called by OcrActivity once the user approves the recognized (and possibly corrected) text;
     *  it reuses the same editable preview box as voice typing (Apply / Copy / Discard). Returns
     *  false when the keyboard isn't the active input right now (e.g. opened via Share from another
     *  app) - OcrActivity falls back to the clipboard in that case. */
    static boolean deliverOcrText(String text) {
        KeyboardService s = instance;
        if (s == null || text == null || text.trim().isEmpty()) return false;
        s.ui.post(() -> {
            s.pendingVoice = s.pendingVoice == null ? text.trim() : s.pendingVoice + " " + text.trim();
            s.vCursor = s.pendingVoice.length();
            s.updateVoice(true);
        });
        return true;
    }

    /* The drawing page has the focus when Insert is pressed, so the picture has to wait until the
     * field it was opened from (e.g. the WhatsApp message box) is connected to the keyboard again. */
    private static final long IMAGE_WAIT_MS = 30000;
    private android.net.Uri pendingImage;
    private long pendingImageUntil;
    private String pendingText;                      // waits for the box the same way a picture does
    private String imageTarget;                      // package of the field the drawing page was opened from
    private final Runnable insertPending = this::tryPendingImage;
    private final Runnable imageHint = () -> { if (pendingImage != null) toast("Tap the message box to insert the picture"); };

    /** Called by DrawActivity after it has saved the drawing to the gallery. False = keyboard not running. */
    static boolean deliverImage(android.net.Uri uri) {
        KeyboardService s = instance;
        if (s == null || uri == null) return false;
        s.ui.post(() -> {
            s.pendingImage = uri;
            s.pendingImageUntil = System.currentTimeMillis() + IMAGE_WAIT_MS;
            s.schedulePendingImage(700);
            s.ui.removeCallbacks(s.imageHint);
            s.ui.postDelayed(s.imageHint, 2500);
        });
        return true;
    }

    /** Like deliverImage, for text to be typed into that box. */
    static boolean deliverText(String text) {
        KeyboardService s = instance;
        if (s == null) return false;
        s.ui.post(() -> {
            s.pendingText = text;
            s.pendingImageUntil = System.currentTimeMillis() + IMAGE_WAIT_MS;
            s.schedulePendingImage(700);
        });
        return true;
    }

    private void schedulePendingImage(long delay) {
        ui.removeCallbacks(insertPending);
        ui.postDelayed(insertPending, delay);
    }

    private void tryPendingImage() {
        android.net.Uri uri = pendingImage;
        String text = pendingText;
        if (uri == null && text == null) return;
        EditorInfo ei = getCurrentInputEditorInfo();
        InputConnection ic = getCurrentInputConnection();
        boolean expired = System.currentTimeMillis() > pendingImageUntil;
        // Not back in the original app's text field yet: onStartInput calls this again when it is.
        boolean ready = !expired && ic != null && ei != null && ei.inputType != InputType.TYPE_NULL
                && (imageTarget == null || imageTarget.equals(ei.packageName));
        if (!ready) {
            if (!expired) return;    // still waiting - onStartInput will call this again when the field is back
            pendingImage = null;
            pendingText = null;
            if (text != null) {     // never silently drop typed text - at worst, hand it over via the clipboard
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", text));
                toast("Could not reach the text box - copied instead");
            }
            return;
        }
        pendingImage = null;
        pendingText = null;
        if (text != null) commitLong(text);
        else insertImage(ic, ei, uri);
    }

    /** Straight into the box when it takes pictures from a keyboard (WhatsApp...); otherwise handed to the
     *  same app through Share, which attaches it. Never left on the clipboard: apps that only paste text
     *  (the Claude app) type out the file's bytes. */
    private void insertImage(InputConnection ic, EditorInfo ei, android.net.Uri uri) {
        String type = null;
        try { type = getContentResolver().getType(uri); } catch (Exception ignored) { }
        if (type == null || !type.startsWith("image/")) type = "image/png";
        if (Build.VERSION.SDK_INT >= 25 && ei != null && ei.contentMimeTypes != null) {
            for (String m : ei.contentMimeTypes) {
                if (m == null || !android.content.ClipDescription.compareMimeTypes(type, m)) continue;
                try {
                    if (ic.commitContent(new android.view.inputmethod.InputContentInfo(uri,
                                    new android.content.ClipDescription("drawing", new String[]{type}), null),
                            InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)) {
                        toast("Picture inserted");
                        return;
                    }
                } catch (Exception ignored) { }
                break;
            }
        }
        try {
            if (ei == null || ei.packageName == null || ei.packageName.equals(getPackageName())) throw new IllegalStateException();
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(type);
            send.setPackage(ei.packageName);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri("drawing", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(send);
            toast("This box takes no picture from a keyboard - sharing it to the app instead");
        } catch (Exception e) {
            toast("This app can't take the picture - it is in the gallery, attach it from there");
        }
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    /* ---------- hidden video recording (long press the camera key) ---------- */

    private android.hardware.Camera vcam;
    private MediaRecorder vrec;
    private File vfile;
    private boolean vrecording;

    @SuppressWarnings("deprecation")
    private void toggleVideo() {
        if (vrecording) { stopVideo(); return; }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Allow camera and microphone");
            Intent pi = new Intent(this, SnapActivity.class);
            pi.putExtra("permOnly", true);
            pi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(pi);
            return;
        }
        try {
            int id = 0;
            android.hardware.Camera.CameraInfo ci = new android.hardware.Camera.CameraInfo();
            for (int i = 0; i < android.hardware.Camera.getNumberOfCameras(); i++) {
                android.hardware.Camera.getCameraInfo(i, ci);
                if (ci.facing == android.hardware.Camera.CameraInfo.CAMERA_FACING_BACK) { id = i; break; }
            }
            vcam = android.hardware.Camera.open(id);
            if (Build.VERSION.SDK_INT >= 17) { try { vcam.enableShutterSound(false); } catch (Exception ignored) { } }
            vcam.setPreviewTexture(new android.graphics.SurfaceTexture(11));    // hidden, nothing is shown
            vcam.startPreview();
            vcam.unlock();
            vfile = new File(getCacheDir(), "video.mp4");
            vrec = new MediaRecorder();
            vrec.setCamera(vcam);
            vrec.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            vrec.setVideoSource(MediaRecorder.VideoSource.CAMERA);
            int q = android.media.CamcorderProfile.hasProfile(id, android.media.CamcorderProfile.QUALITY_720P)
                    ? android.media.CamcorderProfile.QUALITY_720P : android.media.CamcorderProfile.QUALITY_HIGH;
            vrec.setProfile(android.media.CamcorderProfile.get(id, q));
            vrec.setOrientationHint(ci.orientation);
            vrec.setOutputFile(vfile.getAbsolutePath());
            vrec.setOnErrorListener((mr, what, extra) -> ui.post(() -> { if (vrecording) { toast("Video error " + what); stopVideo(); } }));
            vrec.setOnInfoListener((mr, what, extra) -> { });
            vrec.prepare();
            vrec.start();
            vrecording = true;
            if (camKey != null) setBg(camKey, REC);
        } catch (Exception e) {
            releaseVideo();
            toast("Could not start the video");
        }
    }

    @SuppressWarnings("deprecation")
    private void releaseVideo() {
        if (vrec != null) { try { vrec.release(); } catch (Exception ignored) { } vrec = null; }
        if (vcam != null) { try { vcam.release(); } catch (Exception ignored) { } vcam = null; }
        vrecording = false;
        if (camKey != null) setBg(camKey, SPECIAL);
    }

    private void stopVideo() {
        boolean ok = true;
        try { vrec.stop(); } catch (RuntimeException e) { ok = false; }
        releaseVideo();
        if (!ok || vfile == null || !vfile.exists() || vfile.length() < 1000) { vfile.delete(); return; }
        final File f = vfile;
        
        new Thread(() -> {
            boolean saved = false;
            try {
                String name = "VID_" + System.currentTimeMillis() + ".mp4";
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                File legacy = null;
                android.net.Uri u;
                if (Build.VERSION.SDK_INT >= 29) {
                    v.put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_MOVIES + "/RedPencil");
                    u = getContentResolver().insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                } else {
                    File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES), "RedPencil");
                    dir.mkdirs();
                    legacy = new File(dir, name);
                    u = android.net.Uri.fromFile(legacy);
                }
                if (u != null) {
                    try (InputStream in = new FileInputStream(f);
                         OutputStream o = legacy != null ? new java.io.FileOutputStream(legacy) : getContentResolver().openOutputStream(u)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    }
                    if (legacy != null) android.media.MediaScannerConnection.scanFile(this, new String[]{legacy.getAbsolutePath()}, null, null);
                    saved = true;
                }
            } catch (Exception ignored) { }
            f.delete();
        }).start();
    }

    /* ---------- voice typing (AssemblyAI) ---------- */

    private void toggleMic() {
        if (busy) return;
        if (recording) { stopAndTranscribe(); return; }
        final String key = voiceKey();
        if (key.isEmpty()) { toast("Add your " + providerLabel() + " key in the keyboard app"); openApp(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Allow the microphone in the keyboard app");
            openApp();
            return;
        }
        try {
            recFile = new File(getCacheDir(), "voice.aac");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setOutputFile(recFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recording = true;
            if (micKey != null) setBg(micKey, REC);
            toast("Recording - tap the mic again to stop");
        } catch (Exception e) {
            releaseRecorder();
            toast("Could not start the microphone");
        }
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try { recorder.release(); } catch (Exception ignored) { }
            recorder = null;
        }
        recording = false;
    }

    private void stopAndTranscribe() {
        boolean ok = true;
        try { recorder.stop(); } catch (RuntimeException e) { ok = false; }
        releaseRecorder();
        if (micKey != null) setBg(micKey, SPECIAL);
        if (!ok || recFile == null || !recFile.exists() || recFile.length() < 1000) {
            toast("Recording too short");
            return;
        }
        // Keep the recording BEFORE sending it, so a failed/unwanted transcription never means speaking again.
        File saved = VoiceHistory.add(this, recFile);
        refreshVhist();
        transcribeFileAsync(saved != null ? saved : recFile);
    }

    private String providerLabel() {
        String p = prov();
        return p.equals("gemini") ? "Gemini" : p.equals("sarvam") ? "Sarvam" : "AssemblyAI";
    }

    private String providerShort() {
        String p = prov();
        return p.equals("gemini") ? "G" : p.equals("sarvam") ? "S" : "A";
    }

    /** Switches the voice-typing provider right from the keyboard, no need to open the app. */
    private void cycleProvider() {
        if (recording || busy) { toast("Stop the current recording first"); return; }
        String p = prov();
        String next = p.equals("sarvam") ? "asm" : p.equals("asm") ? "gemini" : "sarvam";
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit().putString(MainActivity.KEY_PROV, next).apply();
        if (provKey != null) provKey.setText(providerShort());
        toast(providerLabel() + " selected");
    }

    private void transcribeFileAsync(File f) {
        final String key = voiceKey();
        if (key.isEmpty()) { toast("Add your " + providerLabel() + " key in the keyboard app"); openApp(); return; }
        if (busy) { toast("Please wait"); return; }
        busy = true;
        if (micKey != null) micKey.setText("…");
        new Thread(() -> {
            String text = null, err = null;
            try { String pv = prov(); text = pv.equals("sarvam") ? transcribeSarvam(f, key) : pv.equals("gemini") ? transcribeGemini(f, key) : transcribe(f, key); } catch (Exception e) { err = e.getMessage(); }
            final String t = text, er = err;
            ui.post(() -> {
                busy = false;
                if (micKey != null) micKey.setText("🎤");
                if (er != null) { voiceReplace = false; toast(er); return; }
                if (t == null || t.isEmpty()) { voiceReplace = false; toast("No speech found"); return; }
                VoiceHistory.setText(this, f.getName(), t);
                refreshVhist();
                boolean join = pendingVoice != null && !pendingVoice.isEmpty() && !voiceReplace;
                voiceReplace = false;
                pendingVoice = join ? pendingVoice + " " + t : t;
                if (join) toast("Added after the earlier text (\u2715 clears it)");
                vCursor = pendingVoice.length();
                updateVoice(true);
            });
        }).start();
    }

    private String prov() {
        return getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getString(MainActivity.KEY_PROV, "sarvam");
    }

    private String voiceKey() {
        String p = prov();
        return getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getString(
                p.equals("gemini") ? MainActivity.KEY_GEM : p.equals("sarvam") ? MainActivity.KEY_SARVAM : MainActivity.KEY_ASM, "");
    }

    /** Sarvam AI speech-to-text (Malayalam, Hindi, English and other Indian languages; REST limit ~30 s). */
    private String transcribeSarvam(File f, String key) throws Exception {
        String boundary = "----rp" + System.currentTimeMillis();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String[][] fields = {{"model", "saarika:v2.5"}, {"language_code", "unknown"}};
        for (String[] kv : fields)
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + kv[0] + "\"\r\n\r\n" + kv[1] + "\r\n").getBytes("UTF-8"));
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.aac\"\r\n"
                + "Content-Type: audio/aac\r\n\r\n").getBytes("UTF-8"));
        out.write(readAll(f));
        out.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.sarvam.ai/speech-to-text").openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(20000);
        c.setReadTimeout(90000);
        c.setRequestProperty("api-subscription-key", key);
        c.setRequestProperty("content-type", "multipart/form-data; boundary=" + boundary);
        c.setDoOutput(true);
        try (OutputStream o = c.getOutputStream()) { o.write(out.toByteArray()); }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String resp = "";
        if (in != null) {
            try (ByteArrayOutputStream ro = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) ro.write(buf, 0, n);
                resp = ro.toString("UTF-8");
            }
        }
        if (code == 401 || code == 403) throw new IOException("Sarvam rejected the API key");
        if (code == 429) throw new IOException("Sarvam limit reached, try later");
        if (code >= 400) throw new IOException("Sarvam error " + code + (resp.length() < 120 ? " " + resp : ""));
        return new JSONObject(resp).optString("transcript", "").trim();
    }

    private static final String[] GEM_MODELS = {"gemini-3.5-flash", "gemini-3.5-flash-lite",
            "gemini-flash-latest", "gemini-flash-lite-latest"};

    /** Gemini: send the recording inline and ask for the exact spoken words (numbers as digits). */
    private String transcribeGemini(File f, String key) throws Exception {
        String b64 = android.util.Base64.encodeToString(readAll(f), android.util.Base64.NO_WRAP);
        String prompt = "Transcribe this audio exactly as spoken, in the language spoken. "
                + "Write phone numbers, prices and other numbers as digits (for example 0501234567 or 25.50). "
                + "Output only the transcript text, nothing else. If there is no speech, output nothing.";
        JSONObject req = new JSONObject().put("contents", new org.json.JSONArray().put(new JSONObject()
                .put("parts", new org.json.JSONArray()
                        .put(new JSONObject().put("text", prompt))
                        .put(new JSONObject().put("inline_data", new JSONObject()
                                .put("mime_type", "audio/aac").put("data", b64))))));
        byte[] body = req.toString().getBytes("UTF-8");
        String last = "Gemini error";
        for (String model : GEM_MODELS) {
            HttpURLConnection c = (HttpURLConnection) new URL(
                    "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent").openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(90000);
            c.setRequestProperty("x-goog-api-key", key);
            c.setRequestProperty("content-type", "application/json");
            c.setDoOutput(true);
            try (OutputStream o = c.getOutputStream()) { o.write(body); }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String resp = "";
            if (in != null) {
                try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    resp = out.toString("UTF-8");
                }
            }
            if (code == 404) { last = "Gemini model not available"; continue; }     // try the next model
            if (code == 400 || code == 401 || code == 403) throw new IOException("Gemini rejected the key or request (" + code + ")");
            if (code >= 400) throw new IOException("Gemini error " + code);
            org.json.JSONArray cand = new JSONObject(resp).optJSONArray("candidates");
            StringBuilder sb = new StringBuilder();
            if (cand != null && cand.length() > 0) {
                org.json.JSONArray parts = cand.getJSONObject(0).optJSONObject("content") == null ? null
                        : cand.getJSONObject(0).getJSONObject("content").optJSONArray("parts");
                if (parts != null) for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text", ""));
            }
            return sb.toString().trim();
        }
        throw new IOException(last);
    }

    private String transcribe(File f, String key) throws Exception {
        byte[] audio = readAll(f);
        String up = http("POST", "https://api.assemblyai.com/v2/upload", key, audio, "application/octet-stream");
        String uploadUrl = new JSONObject(up).optString("upload_url", "");
        if (uploadUrl.isEmpty()) throw new IOException("Could not upload the recording");
        String body = new JSONObject().put("audio_url", uploadUrl).toString();
        String tr = http("POST", "https://api.assemblyai.com/v2/transcript", key, body.getBytes("UTF-8"), "application/json");
        String id = new JSONObject(tr).optString("id", "");
        if (id.isEmpty()) throw new IOException("AssemblyAI did not accept the request");
        for (int i = 0; i < 150; i++) {
            Thread.sleep(2000);
            JSONObject info = new JSONObject(http("GET", "https://api.assemblyai.com/v2/transcript/" + id, key, null, null));
            String st = info.optString("status", "");
            if (st.equals("completed")) return info.optString("text", "").trim();
            if (st.equals("error")) throw new IOException(info.optString("error", "Could not transcribe"));
        }
        throw new IOException("Transcription is taking too long");
    }

    private byte[] readAll(File f) throws IOException {
        try (InputStream in = new FileInputStream(f); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private String http(String method, String url, String key, byte[] body, String ctype) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("authorization", key);
        if (ctype != null) c.setRequestProperty("content-type", ctype);
        if (body != null) {
            c.setDoOutput(true);
            try (OutputStream o = c.getOutputStream()) { o.write(body); }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String resp = "";
        if (in != null) {
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                resp = out.toString("UTF-8");
            }
        }
        if (code == 401) throw new IOException("AssemblyAI rejected the API key");
        if (code >= 400) throw new IOException("AssemblyAI error " + code);
        return resp;
    }
}
