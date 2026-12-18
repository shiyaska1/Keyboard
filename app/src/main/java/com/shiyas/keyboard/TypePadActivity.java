package com.shiyas.keyboard;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** One-tap typing screen from the home screen: no text field in another app is needed first.
 *  A plain full screen, no dialogs/boxes - type with whichever keyboard is active, then Copy or Share
 *  the result anywhere. If Red Pencil Keyboard is not the active one yet, a small link opens the picker. */
public class TypePadActivity extends Activity {
    private EditText text;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable bg(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(8));
        return g;
    }

    private Button button(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(bg(color));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        lp.setMargins(dp(4), dp(6), dp(4), dp(6));
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#1B1D22"));
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        TextView hint = new TextView(this);
        hint.setText("Type with whichever keyboard is active below, then Copy or Share.");
        hint.setTextColor(Color.parseColor("#8A90A0"));
        hint.setTextSize(12);
        root.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        text = new EditText(this);
        text.setBackground(bg(0xFF2B2F38));
        text.setTextColor(Color.WHITE);
        text.setHintTextColor(Color.parseColor("#6B7280"));
        text.setHint("Type here...");
        text.setTextSize(18);
        text.setGravity(Gravity.TOP | Gravity.START);
        text.setPadding(dp(12), dp(10), dp(12), dp(10));
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, 0, 1f);
        tlp.setMargins(0, dp(8), 0, dp(8));
        root.addView(text, tlp);

        LinearLayout row = new LinearLayout(this);
        Button clear = button("Clear", Color.parseColor("#64748B"));
        Button copy = button("Copy", Color.parseColor("#2F6FED"));
        Button share = button("Share", Color.parseColor("#16A34A"));
        Button pick = button("Pick keyboard", Color.parseColor("#3A404C"));
        row.addView(clear);
        row.addView(copy);
        row.addView(share);
        root.addView(row, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout row2 = new LinearLayout(this);
        row2.addView(pick);
        root.addView(row2, new LinearLayout.LayoutParams(-1, -2));

        clear.setOnClickListener(v -> text.setText(""));
        copy.setOnClickListener(v -> {
            String t = text.getText().toString();
            if (t.isEmpty()) { Toast.makeText(this, "Nothing to copy", Toast.LENGTH_SHORT).show(); return; }
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", t));
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
        });
        share.setOnClickListener(v -> {
            String t = text.getText().toString();
            if (t.isEmpty()) { Toast.makeText(this, "Nothing to share", Toast.LENGTH_SHORT).show(); return; }
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, t);
            startActivity(Intent.createChooser(i, "Share text"));
        });
        pick.setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });

        setContentView(root);
        text.requestFocus();
        text.post(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(text, InputMethodManager.SHOW_IMPLICIT);
        });
    }
}
