package com.shiyas.keyboard;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.app.AlertDialog;
import android.widget.Button;
import java.util.List;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Setup screen: enable the keyboard, pick it, allow the microphone, save the AssemblyAI key. */
public class MainActivity extends Activity {
    static final String PREFS = "kb";
    static final String KEY_ASM = "asmKey";
    static final String KEY_GEM = "gemKey";
    static final String KEY_SARVAM = "sarvamKey";
    static final String KEY_PROV = "voiceProv";

    private EditText keyField, gemField, sarvamField;
    private LinearLayout snipHolder;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView label(String text, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.parseColor("#222222"));
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(12), 0, 0);
        return t;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(16), dp(20), dp(24));
        sv.addView(col);

        col.addView(label("Red Pencil Keyboard", 22, true));
        col.addView(label("Set up in 4 steps, then switch to this keyboard in any app.", 14, false));

        col.addView(label("1. Turn the keyboard on", 16, true));
        col.addView(button("Open keyboard settings", v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));

        col.addView(label("2. Choose it as the current keyboard", 16, true));
        col.addView(button("Pick keyboard", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }));

        col.addView(label("3. Allow the microphone (for voice typing)", 16, true));
        col.addView(button("Allow microphone", v -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Microphone already allowed", Toast.LENGTH_SHORT).show();
            } else {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            }
        }));

        col.addView(label("4. Voice transcribe: choose the API", 16, true));
        final android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        final android.widget.RadioButton rAsm = new android.widget.RadioButton(this);
        rAsm.setText("AssemblyAI");
        rAsm.setId(101);
        final android.widget.RadioButton rGem = new android.widget.RadioButton(this);
        rGem.setText("Gemini");
        rGem.setId(102);
        final android.widget.RadioButton rSar = new android.widget.RadioButton(this);
        rSar.setText("Sarvam (Malayalam, Hindi, English...)");
        rSar.setId(103);
        rg.addView(rSar);
        rg.addView(rAsm);
        rg.addView(rGem);
        String prov = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PROV, "sarvam");
        rg.check("gemini".equals(prov) ? 102 : "asm".equals(prov) ? 101 : 103);
        col.addView(rg);

        col.addView(label("Sarvam API key", 14, true));
        sarvamField = new EditText(this);
        sarvamField.setHint("Paste your Sarvam key");
        sarvamField.setSingleLine(true);
        sarvamField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        sarvamField.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_SARVAM, ""));
        col.addView(sarvamField);

        col.addView(label("AssemblyAI API key", 14, true));
        keyField = new EditText(this);
        keyField.setHint("Paste your AssemblyAI key");
        keyField.setSingleLine(true);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyField.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_ASM, ""));
        col.addView(keyField);

        col.addView(label("Gemini API key", 14, true));
        gemField = new EditText(this);
        gemField.setHint("Paste your Gemini key");
        gemField.setSingleLine(true);
        gemField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        gemField.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_GEM, ""));
        col.addView(gemField);

        col.addView(button("Save", v -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_ASM, keyField.getText().toString().trim())
                    .putString(KEY_GEM, gemField.getText().toString().trim())
                    .putString(KEY_SARVAM, sarvamField.getText().toString().trim())
                    .putString(KEY_PROV, rg.getCheckedRadioButtonId() == 102 ? "gemini"
                            : rg.getCheckedRadioButtonId() == 101 ? "asm" : "sarvam").apply();
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        }));

        TextView note = label("Mic key on the keyboard: tap to start, tap again to stop and type the text.", 13, false);
        note.setGravity(Gravity.START);
        col.addView(note);

        col.addView(label("Saved snippets (title + content)", 16, true));
        final EditText titleField = new EditText(this);
        titleField.setHint("Title");
        titleField.setSingleLine(true);
        col.addView(titleField);
        final EditText contentField = new EditText(this);
        contentField.setHint("Content");
        contentField.setMinLines(3);
        contentField.setGravity(Gravity.TOP);
        contentField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        col.addView(contentField);
        col.addView(button("Add snippet", v -> {
            String t = titleField.getText().toString().trim(), c = contentField.getText().toString();
            if (t.isEmpty() || c.isEmpty()) { Toast.makeText(this, "Enter a title and content", Toast.LENGTH_SHORT).show(); return; }
            Snippets.add(this, t, c);
            titleField.setText("");
            contentField.setText("");
            refreshSnips();
        }));
        snipHolder = new LinearLayout(this);
        snipHolder.setOrientation(LinearLayout.VERTICAL);
        col.addView(snipHolder);
        refreshSnips();

        setContentView(sv);
    }

    private void refreshSnips() {
        snipHolder.removeAllViews();
        List<String[]> all = Snippets.load(this);
        for (int i = 0; i < all.size(); i++) {
            final int idx = i;
            final String[] sn = all.get(i);
            Button b = button(sn[0] + "   (tap to delete)", v -> new AlertDialog.Builder(this)
                    .setTitle("Delete this snippet?")
                    .setMessage(sn[0] + "\n\n" + (sn[1].length() > 200 ? sn[1].substring(0, 200) + "..." : sn[1]))
                    .setPositiveButton("Delete", (d, w) -> { Snippets.remove(this, idx); refreshSnips(); })
                    .setNegativeButton("Cancel", null)
                    .show());
            snipHolder.addView(b);
        }
    }
}
