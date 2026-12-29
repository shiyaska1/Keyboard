package com.shiyas.keyboard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Create or edit one snippet and its files. It saves by itself when you leave the page. */
public class SnippetActivity extends Activity {
    static final String EXTRA_ID = "id";
    private static final int REQ_FILE = 701;
    private static final int REQ_LOCATION_PERM = 702;

    private Snippets.Item item;
    private EditText titleField, contentField;
    private LinearLayout filesBox, locBox;
    private Button voiceBtn;
    private MediaRecorder recorder;
    private File recFile;
    private boolean recording;
    private boolean deleted;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String id = state != null ? state.getString(EXTRA_ID) : getIntent().getStringExtra(EXTRA_ID);
        item = id == null ? null : Snippets.find(this, id);
        if (item == null) {
            item = new Snippets.Item();
            if (Snippets.validId(id)) item.id = id;
        }
        setTitle("Snippet");

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        col.setPadding(pad, pad, pad, pad);
        sv.addView(col);

        titleField = new EditText(this);
        titleField.setHint("Title");
        titleField.setSingleLine(true);
        titleField.setText(item.title);
        col.addView(titleField);
        contentField = new EditText(this);
        contentField.setHint("Content");
        contentField.setMinLines(4);
        contentField.setGravity(Gravity.TOP);
        contentField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        contentField.setText(item.content);
        col.addView(contentField);

        col.addView(button("\uD83D\uDCCE Attach file", () -> {
            save();
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { startActivityForResult(pick, REQ_FILE); } catch (Exception e) { toast("No file picker found"); }
        }));
        col.addView(button("\uD83D\uDCCD Attach current location", this::attachLocation));
        locBox = new LinearLayout(this);
        locBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(locBox);

        voiceBtn = button("\uD83C\uDFA4 Record voice", this::toggleVoiceRecord);
        col.addView(voiceBtn);

        filesBox = new LinearLayout(this);
        filesBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(filesBox);

        col.addView(button("Save", this::finish));
        col.addView(button("Delete snippet", () -> confirm("Delete this snippet and its files?", () -> {
            deleted = true;
            Snippets.remove(this, item.id);
            finish();
        })));

        setContentView(sv);
        refreshFiles();
        refreshLoc();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(EXTRA_ID, item.id);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (recording) stopRecording();     // never leave the microphone running after leaving the page
        save();
    }

    /* ---------- location ---------- */

    private void attachLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION_PERM);
            return;
        }
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) { toast("Location is not available on this device"); return; }
        Location best = null;
        for (String p : lm.getAllProviders()) {
            try {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (SecurityException ignored) { }
        }
        if (best != null) { saveLocation(best); return; }
        // No fix sitting around yet - ask for one fresh reading instead of giving up.
        toast("Finding your location...");
        String provider = lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ? LocationManager.GPS_PROVIDER
                : lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ? LocationManager.NETWORK_PROVIDER : null;
        if (provider == null) { toast("Turn on location and try again"); return; }
        try {
            lm.requestSingleUpdate(provider, new LocationListener() {
                @Override public void onLocationChanged(Location l) { saveLocation(l); }
                @Override public void onProviderDisabled(String p) { toast("Could not get a location fix"); }
            }, getMainLooper());
        } catch (SecurityException e) {
            toast("Allow location access and try again");
        }
    }

    private void saveLocation(Location l) {
        item.location = l.getLatitude() + "," + l.getLongitude();
        save();
        refreshLoc();
        toast("Location attached");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_LOCATION_PERM) {
            for (int r : results) if (r == PackageManager.PERMISSION_GRANTED) { attachLocation(); return; }
            toast("Location permission was not granted");
        } else if (code == REQ_LOCATION_PERM + 1) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) toggleVoiceRecord();
            else toast("Microphone permission was not granted");
        }
    }

    private void refreshLoc() {
        locBox.removeAllViews();
        if (item.location.isEmpty()) return;
        TextView label = new TextView(this);
        label.setText("\uD83D\uDCCD " + item.location);
        label.setTextSize(14);
        label.setPadding(0, dp(10), 0, dp(2));
        locBox.addView(label);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        add(row, "Open in Maps", () -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + item.location))); }
            catch (Exception e) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + item.location + "?q=" + item.location))); }
                catch (Exception e2) { toast("No maps app found"); }
            }
        });
        add(row, "Remove", () -> { item.location = ""; save(); refreshLoc(); });
        locBox.addView(row);
    }

    /* ---------- voice clip ---------- */

    private void toggleVoiceRecord() {
        if (recording) { stopRecording(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_LOCATION_PERM + 1);
            return;
        }
        try {
            recFile = File.createTempFile("voice", ".m4a", getCacheDir());
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(recFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recording = true;
            voiceBtn.setText("\u23F9 Stop recording");
        } catch (Exception e) {
            toast("Could not start recording: " + e.getMessage());
            recording = false;
        }
    }

    private void stopRecording() {
        recording = false;
        voiceBtn.setText("\uD83C\uDFA4 Record voice");
        try { recorder.stop(); } catch (Exception ignored) { }
        try { recorder.release(); } catch (Exception ignored) { }
        recorder = null;
        if (recFile == null || !recFile.exists() || recFile.length() == 0) { toast("Nothing recorded"); return; }
        try {
            Snippets.Att at = new Snippets.Att();
            at.name = "Voice " + new java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.getDefault()).format(new java.util.Date()) + ".m4a";
            at.mime = "audio/mp4";
            File to = Snippets.file(this, at.id);
            try (FileInputStream in = new FileInputStream(recFile); FileOutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            item.files.add(at);
            save();
            refreshFiles();
        } catch (Exception e) {
            toast("Could not save the recording: " + e.getMessage());
        } finally {
            recFile.delete();
            recFile = null;
        }
    }

    private void save() {
        if (deleted) return;
        String title = titleField.getText().toString().trim(), content = contentField.getText().toString();
        boolean empty = title.isEmpty() && content.trim().isEmpty() && item.files.isEmpty();
        if (empty && Snippets.find(this, item.id) == null) return;
        if (title.isEmpty()) {
            title = content.trim().isEmpty() ? (item.files.isEmpty() ? "Snippet" : item.files.get(0).name)
                    : content.trim().replace('\n', ' ');
            if (title.length() > 25) title = title.substring(0, 25);
        }
        item.title = title;
        item.content = content;
        Snippets.put(this, item);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_FILE || result != RESULT_OK || data == null) return;
        List<Uri> picked = new ArrayList<>();
        ClipData many = data.getClipData();
        if (many != null) for (int i = 0; i < many.getItemCount(); i++) picked.add(many.getItemAt(i).getUri());
        else if (data.getData() != null) picked.add(data.getData());
        for (Uri u : picked) {
            try { item.files.add(Snippets.attach(this, u)); }
            catch (Exception e) { toast("Not attached: " + e.getMessage()); }
        }
        save();
        refreshFiles();
    }

    private void refreshFiles() {
        filesBox.removeAllViews();
        for (final Snippets.Att a : item.files) {
            TextView name = new TextView(this);
            long kb = Math.max(1, Snippets.file(this, a.id).length() / 1024);
            name.setText(a.name + "   (" + kb + " KB)" + (a.link.isEmpty() ? "" : "\n" + a.link));
            name.setTextSize(14);
            name.setTextIsSelectable(true);
            name.setPadding(0, dp(12), 0, dp(2));
            filesBox.addView(name);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            add(row, "Download", () -> download(a));
            add(row, "Share", () -> {
                try { startActivity(FileActions.shareIntent(this, a, null)); }
                catch (Exception e) { toast("Cannot share this file"); }
            });
            add(row, a.link.isEmpty() ? "Get link" : "Copy link", () -> link(a));
            add(row, "Remove", () -> confirm("Remove " + a.name + "?", () -> {
                item.files.remove(a);
                Snippets.file(this, a.id).delete();
                save();
                refreshFiles();
            }));
            filesBox.addView(row);
        }
    }

    private void download(Snippets.Att a) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            toast("Allow storage, then tap Download again");
            return;
        }
        try {
            FileActions.download(this, a);
            toast("Saved to Downloads");
        } catch (Exception e) {
            toast("Download failed: " + e.getMessage());
        }
    }

    private void link(Snippets.Att a) {
        if (!a.link.isEmpty()) { copyLink(a.link); return; }
        toast("Uploading...");
        Context app = getApplicationContext();
        String snippetId = item.id;
        new Thread(() -> {
            try {
                String url = FileActions.upload(app, a);
                runOnUiThread(() -> {
                    a.link = url;
                    FileActions.rememberLink(app, snippetId, a.id, url);
                    if (!isFinishing()) refreshFiles();
                    copyLink(url);
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Upload failed: " + e.getMessage()));
            }
        }).start();
    }

    private void copyLink(String url) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("link", url));
        toast("Link copied");
    }

    private void confirm(String question, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(question)
                .setPositiveButton("Yes", (d, w) -> yes.run())
                .setNegativeButton("Cancel", null).show();
    }

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void add(LinearLayout row, String label, Runnable action) {
        Button b = button(label, action);
        b.setTextSize(12);
        row.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void toast(String s) { Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show(); }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
