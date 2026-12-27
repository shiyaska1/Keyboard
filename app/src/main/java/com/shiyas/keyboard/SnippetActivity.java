package com.shiyas.keyboard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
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

import java.util.ArrayList;
import java.util.List;

/** Create or edit one snippet and its files. It saves by itself when you leave the page. */
public class SnippetActivity extends Activity {
    static final String EXTRA_ID = "id";
    private static final int REQ_FILE = 701;

    private Snippets.Item item;
    private EditText titleField, contentField;
    private LinearLayout filesBox;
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
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(EXTRA_ID, item.id);
    }

    @Override
    protected void onPause() {
        super.onPause();
        save();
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
