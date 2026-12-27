package com.shiyas.keyboard;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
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

        col.addView(label("Picture upload (the Upload button in the draw window)", 16, true));
        final EditText urlField = new EditText(this);
        urlField.setHint("Upload URL (https://...)");
        urlField.setSingleLine(true);
        urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(Uploader.KEY_URL, Uploader.DEFAULT_URL));
        col.addView(urlField);
        final EditText uploadKeyField = new EditText(this);
        uploadKeyField.setHint("Upload key");
        uploadKeyField.setSingleLine(true);
        uploadKeyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        uploadKeyField.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(Uploader.KEY_KEY, ""));
        col.addView(uploadKeyField);

        col.addView(button("Save", v -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_ASM, keyField.getText().toString().trim())
                    .putString(KEY_GEM, gemField.getText().toString().trim())
                    .putString(KEY_SARVAM, sarvamField.getText().toString().trim())
                    .putString(Uploader.KEY_URL, urlField.getText().toString().trim())
                    .putString(Uploader.KEY_KEY, uploadKeyField.getText().toString().trim())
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
        col.addView(button("New snippet with files", v -> startActivity(new Intent(this, SnippetActivity.class))));
        snipHolder = new LinearLayout(this);
        snipHolder.setOrientation(LinearLayout.VERTICAL);
        col.addView(snipHolder);
        refreshSnips();

        col.addView(label("Quick Links (apps you can jump to from the keyboard)", 16, true));
        col.addView(button("Pick quick-link apps", v -> pickQuickApps()));

        col.addView(label("Phone directory (name + number saved in the keyboard)", 16, true));
        TextView dirNote = label("Saved and searched from the \uD83D\uDCD1 icon in the keyboard's More row. Nothing to set up here.", 13, false);
        dirNote.setGravity(Gravity.START);
        col.addView(dirNote);

        col.addView(button("Clear remembered e-mails and sentences", v -> {
            Memory.clear(this);
            Toast.makeText(this, "Cleared", Toast.LENGTH_SHORT).show();
        }));

        col.addView(label("Backup & restore everything (keys, snippets and their files, directory, quick links)", 16, true));
        col.addView(button("Download backup", v -> backupSettings()));
        col.addView(button("Restore from backup", v -> {
            Intent gi = new Intent(Intent.ACTION_GET_CONTENT);
            gi.setType("*/*");
            startActivityForResult(Intent.createChooser(gi, "Choose the backup file"), REQ_RESTORE);
        }));

        try {
            setTitle(getString(R.string.app_name) + "  v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (Exception ignored) { }
        setContentView(sv);
    }

    private static final int REQ_RESTORE = 601;

    /** Everything is stored under one SharedPreferences file ("kb"), so a plain dump of it
     *  backs up the API keys, provider choice, snippets, directory and quick links together. */
    private void backupSettings() {
        try {
            String name = "RedPencilBackup_" + System.currentTimeMillis() + ".json";
            android.net.Uri uri;
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json");
                uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            } else {
                java.io.File dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
                dir.mkdirs();
                uri = android.net.Uri.fromFile(new java.io.File(dir, name));
            }
            if (uri == null) { Toast.makeText(this, "Could not create the backup file", Toast.LENGTH_SHORT).show(); return; }
            try (java.io.OutputStream o = uri.getScheme().equals("file")
                    ? new java.io.FileOutputStream(uri.getPath()) : getContentResolver().openOutputStream(uri);
                 android.util.JsonWriter w = new android.util.JsonWriter(new java.io.OutputStreamWriter(o, "UTF-8"))) {
                writeBackup(w);
            }
            Toast.makeText(this, "Saved to Downloads: " + name, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Backup failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /** Written piece by piece, one attached file at a time, so large files do not fill the memory. */
    private void writeBackup(android.util.JsonWriter w) throws java.io.IOException {
        w.beginObject();
        for (java.util.Map.Entry<String, ?> e : getSharedPreferences(PREFS, MODE_PRIVATE).getAll().entrySet()) {
            Object val = e.getValue();
            if (val instanceof String) w.name(e.getKey()).value((String) val);
        }
        w.name(BACKUP_FILES).beginObject();
        for (Snippets.Item it : Snippets.load(this)) {
            for (Snippets.Att a : it.files) {
                java.io.File f = Snippets.file(this, a.id);
                if (!f.isFile()) continue;
                byte[] data = new byte[(int) f.length()];
                try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f))) {
                    in.readFully(data);
                }
                w.name(a.id).value(android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP));
            }
        }
        w.endObject();
        w.endObject();
    }

    private static final String BACKUP_FILES = "snipFiles";

    private void restoreSettings(Uri uri) {
        try {
            SharedPreferences.Editor ed = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
            try (android.util.JsonReader r = new android.util.JsonReader(
                    new java.io.InputStreamReader(getContentResolver().openInputStream(uri), "UTF-8"))) {
                r.beginObject();
                while (r.hasNext()) {
                    String k = r.nextName();
                    if (k.equals(BACKUP_FILES)) {
                        r.beginObject();
                        while (r.hasNext()) {
                            String id = r.nextName();
                            byte[] data = android.util.Base64.decode(r.nextString(), android.util.Base64.DEFAULT);
                            if (!Snippets.validId(id)) continue;
                            try (java.io.OutputStream o = new java.io.FileOutputStream(Snippets.file(this, id))) {
                                o.write(data);
                            }
                        }
                        r.endObject();
                    } else if (r.peek() == android.util.JsonToken.STRING) {
                        ed.putString(k, r.nextString());
                    } else {
                        r.skipValue();
                    }
                }
                r.endObject();
            }
            ed.apply();
            recreate();
            Toast.makeText(this, "Restored", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not read that backup file", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_RESTORE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            restoreSettings(data.getData());
        }
    }

    /** Up to 6 favourite apps, saved as a comma list of package names under "quickApps". */
    private void pickQuickApps() {
        android.content.pm.PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        apps.sort((a, b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));
        String[] labels = new String[apps.size()];
        String[] pkgs = new String[apps.size()];
        java.util.Set<String> saved = new java.util.HashSet<>(java.util.Arrays.asList(
                getSharedPreferences(PREFS, MODE_PRIVATE).getString("quickApps", "").split(",")));
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            labels[i] = apps.get(i).loadLabel(pm).toString();
            pkgs[i] = apps.get(i).activityInfo.packageName;
            checked[i] = saved.contains(pkgs[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle("Pick up to 6 apps")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Save", (d, w) -> {
                    StringBuilder sb = new StringBuilder();
                    int count = 0;
                    for (int i = 0; i < pkgs.length; i++) {
                        if (checked[i] && count < 6) { if (sb.length() > 0) sb.append(','); sb.append(pkgs[i]); count++; }
                    }
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("quickApps", sb.toString()).apply();
                    Toast.makeText(this, "Saved " + count + " quick links", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void refreshSnips() {
        snipHolder.removeAllViews();
        for (final Snippets.Item sn : Snippets.load(this)) {
            String files = sn.files.isEmpty() ? "" : "  \uD83D\uDCCE" + sn.files.size();
            snipHolder.addView(button(sn.title + files + "   (tap to edit)", v ->
                    startActivity(new Intent(this, SnippetActivity.class).putExtra(SnippetActivity.EXTRA_ID, sn.id))));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (snipHolder != null) refreshSnips();     // back from the snippet editor
    }
}
