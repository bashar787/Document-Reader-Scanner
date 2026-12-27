package com.bashar787.documents;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** أدوات: صور متعددة → PDF A4، وقراءة QR/باركود من صورة. */
public class ToolsActivity extends Activity {

    private static final int REQ_IMAGES_PDF = 1401;
    private static final int REQ_BARCODE_IMAGE = 1402;

    private TextView status;
    private ProgressBar progress;
    private LinearLayout resultBox;
    private EditText barcodeText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.screen(this, "أدوات");

        LinearLayout pdfCard = Ui.card(this, root);
        pdfCard.addView(Ui.heading(this, "صور متعددة ← PDF"));
        pdfCard.addView(Ui.body(this,
                "اختر صوراً متعددة وسنضع كل صورة في صفحة A4 داخل ملف PDF واحد، "
                        + "بنفس ترتيب اختيارك."));
        Button pickBtn = Ui.primaryButton(this, "اختيار الصور وتحويلها PDF",
                v -> pickImages(REQ_IMAGES_PDF, true));
        LinearLayout.LayoutParams fullLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fullLp.topMargin = Ui.dp(this, 10);
        pdfCard.addView(pickBtn, fullLp);

        LinearLayout barcodeCard = Ui.card(this, root);
        barcodeCard.addView(Ui.heading(this, "قراءة QR / باركود من صورة"));
        barcodeCard.addView(Ui.body(this,
                "اختر صورة فيها رمز QR أو باركود، وسنقرأ قيمته ونعرضها لك للنسخ أو الفتح."));
        Button barcodeBtn = Ui.primaryButton(this, "اختيار صورة الرمز",
                v -> pickImages(REQ_BARCODE_IMAGE, false));
        LinearLayout.LayoutParams barcodeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        barcodeLp.topMargin = Ui.dp(this, 10);
        barcodeCard.addView(barcodeBtn, barcodeLp);
        barcodeText = new EditText(this);
        barcodeText.setHint("ستظهر قيمة الرمز هنا…");
        barcodeText.setMinLines(3);
        barcodeText.setGravity(Gravity.TOP | Gravity.START);
        barcodeText.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        barcodeText.setTextSize(16);
        barcodeText.setTextColor(Ui.text(this));
        barcodeText.setBackground(Ui.rounded(Ui.cardBg(this), Ui.border(this), Ui.dp(this, 10)));
        int pad = Ui.dp(this, 12);
        barcodeText.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        textLp.topMargin = Ui.dp(this, 10);
        barcodeCard.addView(barcodeText, textLp);
        barcodeCard.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "نسخ القيمة", v -> copyBarcode()),
                Ui.ghostButton(this, "فتح كرابط", v -> openBarcodeAsLink())));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        status = Ui.mutedText(this, "");
        root.addView(status);
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultBox);
    }

    private void pickImages(int requestCode, boolean multiple) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        if (multiple) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق لاختيار الصور على هذا الجهاز");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            setBusy(false, "أُلغي الاختيار.");
            return;
        }
        if (requestCode == REQ_IMAGES_PDF) {
            List<Uri> images = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) images.add(u);
                }
            } else if (data.getData() != null) {
                images.add(data.getData());
            }
            convertImagesToPdf(images);
        } else if (requestCode == REQ_BARCODE_IMAGE) {
            Uri uri = data.getData();
            if (uri == null) {
                setBusy(false, "لم تُختر صورة.");
                return;
            }
            scanBarcode(uri);
        }
    }

    // ---------- صور → PDF ----------

    private void convertImagesToPdf(List<Uri> images) {
        if (images.isEmpty()) {
            setBusy(false, "لم تُختر أي صورة.");
            return;
        }
        setBusy(true, "جارٍ إنشاء PDF من " + images.size() + " صورة…");
        new Thread(() -> {
            try {
                File pdf = FileUtil.imagesToPdf(this, images, FileUtil.stampName("images", "pdf"));
                Library.touch(this, FileUtil.fileUri(this, pdf).toString(), pdf.getName(), "pdf");
                runOnUiThread(() -> {
                    setBusy(false, "تم إنشاء PDF بنجاح (" + images.size() + " صفحة).");
                    showPdfResult(pdf);
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false, "تعذر إنشاء PDF من الصور المختارة."));
            }
        }).start();
    }

    private void showPdfResult(File pdf) {
        resultBox.removeAllViews();
        LinearLayout card = Ui.card(this, resultBox);
        card.addView(Ui.heading(this, "النتيجة"));
        card.addView(Ui.body(this, pdf.getName()));
        Uri uri = FileUtil.fileUri(this, pdf);
        Button open = Ui.primaryButton(this, "فتح", v -> {
            Intent intent = new Intent(this, ViewerActivity.class);
            intent.putExtra("uri", uri.toString());
            intent.putExtra("name", pdf.getName());
            startActivity(intent);
        });
        Button share = Ui.ghostButton(this, "مشاركة",
                v -> FileUtil.shareFile(this, pdf, "application/pdf"));
        Button print = Ui.ghostButton(this, "طباعة",
                v -> FileUtil.printPdf(this, uri, pdf.getName()));
        card.addView(Ui.buttonRow(this, open, share, print));
    }

    // ---------- باركود / QR ----------

    private void scanBarcode(Uri uri) {
        setBusy(true, "جارٍ قراءة الرمز من الصورة…");
        new Thread(() -> {
            try {
                InputImage image;
                Bitmap bmp = null;
                try {
                    // fromFilePath يقرأ اتجاه EXIF تلقائياً
                    image = InputImage.fromFilePath(this, uri);
                } catch (Exception e) {
                    bmp = FileUtil.decodeBitmap(this, uri, 2000);
                    image = InputImage.fromBitmap(bmp, 0);
                }
                final Bitmap bitmapToRecycle = bmp;
                final InputImage inputImage = image;
                runOnUiThread(() -> {
                    BarcodeScanner scanner;
                    try {
                        scanner = BarcodeScanning.getClient();
                    } catch (Exception e) {
                        setBusy(false, "قارئ الرموز غير متاح على هذا الجهاز "
                                + "(قد يحتاج خدمات Google Play محدّثة).");
                        if (bitmapToRecycle != null) bitmapToRecycle.recycle();
                        return;
                    }
                    scanner.process(inputImage)
                            .addOnSuccessListener(barcodes -> {
                                if (barcodes == null || barcodes.isEmpty()) {
                                    setBusy(false, "لم يُعثر على رمز QR أو باركود في هذه الصورة. "
                                            + "جرّب صورة أوضح وأقرب للرمز.");
                                    barcodeText.setText("");
                                    return;
                                }
                                StringBuilder sb = new StringBuilder();
                                for (Barcode barcode : barcodes) {
                                    String value = barcode.getRawValue();
                                    if (value == null || value.isEmpty()) {
                                        value = barcode.getDisplayValue();
                                    }
                                    if (value == null) continue;
                                    if (sb.length() > 0) sb.append("\n\n");
                                    sb.append("[").append(formatName(barcode.getFormat()))
                                            .append("] ").append(value);
                                }
                                if (sb.length() == 0) {
                                    setBusy(false, "وُجد رمز لكن تعذر قراءة قيمته. جرّب صورة أوضح.");
                                    return;
                                }
                                barcodeText.setText(sb.toString());
                                setBusy(false, "تمت قراءة " + barcodes.size() + " رمز بنجاح.");
                            })
                            .addOnFailureListener(e -> setBusy(false,
                                    "تعذرت قراءة الرمز — قد يحتاج قارئ الرموز تنزيل نموذجه أول مرة "
                                            + "عبر خدمات Google Play. حاول مجدداً بعد قليل."))
                            .addOnCompleteListener(task -> {
                                try { scanner.close(); } catch (Exception ignored) { }
                                if (bitmapToRecycle != null) bitmapToRecycle.recycle();
                            });
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false, "تعذر قراءة الصورة المختارة."));
            }
        }).start();
    }

    private String formatName(int format) {
        switch (format) {
            case Barcode.FORMAT_QR_CODE: return "QR";
            case Barcode.FORMAT_EAN_13: return "EAN-13";
            case Barcode.FORMAT_EAN_8: return "EAN-8";
            case Barcode.FORMAT_UPC_A: return "UPC-A";
            case Barcode.FORMAT_UPC_E: return "UPC-E";
            case Barcode.FORMAT_CODE_128: return "Code 128";
            case Barcode.FORMAT_CODE_39: return "Code 39";
            case Barcode.FORMAT_CODE_93: return "Code 93";
            case Barcode.FORMAT_CODABAR: return "Codabar";
            case Barcode.FORMAT_ITF: return "ITF";
            case Barcode.FORMAT_PDF417: return "PDF417";
            case Barcode.FORMAT_AZTEC: return "Aztec";
            case Barcode.FORMAT_DATA_MATRIX: return "Data Matrix";
            default: return "باركود";
        }
    }

    private void copyBarcode() {
        String text = barcodeText.getText() == null ? "" : barcodeText.getText().toString().trim();
        // نسخ القيم الخام دون بادئات نوع الرمز مثل [QR]
        text = text.replaceAll("(?m)^\\[[^\\]]+\\] ", "");
        if (text.isEmpty()) {
            Ui.toast(this, "لا توجد قيمة لنسخها بعد");
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("قيمة الرمز", text));
            Ui.toast(this, "تم نسخ قيمة الرمز");
        }
    }

    private void openBarcodeAsLink() {
        String text = barcodeText.getText() == null ? "" : barcodeText.getText().toString().trim();
        // إزالة بادئة نوع الرمز مثل [QR] إن وجدت، وأخذ أول سطر
        int bracket = text.indexOf("] ");
        if (bracket >= 0) text = text.substring(bracket + 2).trim();
        int newline = text.indexOf('\n');
        if (newline >= 0) text = text.substring(0, newline).trim();
        if (!text.startsWith("http://") && !text.startsWith("https://")) {
            Ui.toast(this, "القيمة ليست رابطاً يبدأ بـ http");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(text)));
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد متصفح لفتح هذا الرابط");
        }
    }

    private void setBusy(boolean busy, String message) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        status.setText(message);
    }
}
