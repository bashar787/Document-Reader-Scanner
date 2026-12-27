package com.bashar787.documents;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** المكتبة: فتح ملف، أزرار الأدوات البارزة، الأخيرة/المفضلة مع بحث. */
public class MainActivity extends Activity {

    private static final int REQ_OPEN = 1001;
    private LinearLayout listContainer;
    private EditText searchBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshList();
    }

    private void buildUi() {
        LinearLayout root = Ui.screen(this, "مستنداتي");
        root.addView(Ui.mutedText(this,
                "قارئ PDF وباوربوينت وWord وExcel، مع ماسح مستندات وبطاقة هوية وOCR عربي — كل شيء على جهازك دون حساب أو إعلانات."));

        Button open = Ui.primaryButton(this, "فتح ملف", v -> pickFile());
        open.setTextSize(18);
        LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        openLp.topMargin = Ui.dp(this, 14);
        root.addView(open, openLp);

        root.addView(Ui.buttonRow(this,
                Ui.amberButton(this, "مسح مستند", v -> start(ScannerActivity.class)),
                Ui.amberButton(this, "بطاقة هوية", v -> start(IdCardActivity.class))));
        root.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "استخراج نص OCR", v -> start(OcrActivity.class)),
                Ui.ghostButton(this, "أدوات: صور→PDF وQR", v -> start(ToolsActivity.class))));

        root.addView(Ui.heading(this, "المكتبة"));
        searchBox = new EditText(this);
        searchBox.setHint("ابحث بالاسم…");
        searchBox.setSingleLine(true);
        searchBox.setTextColor(Ui.text(this));
        searchBox.setHintTextColor(Ui.muted(this));
        searchBox.setBackground(Ui.rounded(Ui.cardBg(this), Ui.border(this), Ui.dp(this, 12)));
        int pad = Ui.dp(this, 12);
        searchBox.setPadding(pad, pad, pad, pad);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refreshList(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        root.addView(searchBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        listLp.topMargin = Ui.dp(this, 10);
        root.addView(listContainer, listLp);
    }

    private void start(Class<?> cls) {
        startActivity(new Intent(this, cls));
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-powerpoint", "application/msword",
                "application/vnd.ms-excel",
                "text/*", "image/*", "application/json", "application/octet-stream"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (Exception e) {
            Ui.toast(this, "تعذر فتح منتقي الملفات على هذا الجهاز");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            openViewer(uri.toString(), FileUtil.displayName(this, uri));
        }
    }

    private void openViewer(String uri, String name) {
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("uri", uri);
        i.putExtra("name", name);
        startActivity(i);
    }

    private void refreshList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        String query = searchBox == null ? "" : searchBox.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Library.Entry> entries = Library.load(this);
        int shown = 0;
        for (Library.Entry e : entries) {
            if (!query.isEmpty() && !e.name.toLowerCase(Locale.ROOT).contains(query)) continue;
            shown++;
            LinearLayout card = Ui.card(this, listContainer);
            TextView name = Ui.body(this, (e.favorite ? "★ " : "") + e.name);
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            card.addView(name);
            String when = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
                    .format(new Date(e.lastOpened));
            card.addView(Ui.mutedText(this,
                    (e.type == null || e.type.isEmpty() ? "ملف" : e.type.toUpperCase(Locale.ROOT))
                            + " • آخر فتح: " + when));
            card.setOnClickListener(v -> openViewer(e.uri, e.name));
            card.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setTitle(e.name)
                        .setItems(new String[]{
                                e.favorite ? "إزالة من المفضلة" : "إضافة إلى المفضلة",
                                "مشاركة",
                                "حذف من المكتبة"}, (d, which) -> {
                            if (which == 0) {
                                Library.toggleFavorite(this, e.uri);
                                refreshList();
                            } else if (which == 1) {
                                FileUtil.shareUri(this, Uri.parse(e.uri),
                                        FileUtil.mimeFor(FileUtil.extension(e.name)));
                            } else {
                                Library.remove(this, e.uri);
                                refreshList();
                            }
                        })
                        .show();
                return true;
            });
        }
        if (shown == 0) {
            TextView empty = Ui.mutedText(this, entries.isEmpty()
                    ? "لا ملفات بعد. افتح ملفاً أو امسح مستنداً وسيظهر هنا."
                    : "لا نتائج مطابقة لبحثك.");
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 18));
            listContainer.addView(empty);
        }
    }
}
