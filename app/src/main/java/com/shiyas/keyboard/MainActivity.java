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
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Setup screen: enable the keyboard, pick it, allow the microphone, save the AssemblyAI key. */
public class MainActivity extends Activity {
    static final String PREFS = "kb";
    static final String KEY_ASM = "asmKey";

    private EditText keyField;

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

        col.addView(label("4. AssemblyAI API key (voice transcribe)", 16, true));
        keyField = new EditText(this);
        keyField.setHint("Paste your AssemblyAI key");
        keyField.setSingleLine(true);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyField.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_ASM, ""));
        col.addView(keyField);
        col.addView(button("Save key", v -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_ASM, keyField.getText().toString().trim()).apply();
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        }));

        TextView note = label("Mic key on the keyboard: tap to start, tap again to stop and type the text.", 13, false);
        note.setGravity(Gravity.START);
        col.addView(note);

        setContentView(sv);
    }
}
