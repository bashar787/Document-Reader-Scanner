package com.bashar787.documents;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * مسح مستند: الماسح الذكي ML Kit أولاً، مع بدائل يدوية تعمل دائماً
 * (صور من المعرض أو صورة كاميرا تتحول إلى PDF) عند غياب Play services.
 */
public class ScannerActivity extends Activity {

    private static final int REQ_SCAN = 1101;
    private static final int REQ_GALLERY = 1102;
    private static final int REQ_CAMERA = 1103;

    private TextView status;
    private ProgressBar progress;
    private LinearLayout resultBox;
    private File cameraFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.screen(this, "مسح مستند");

        LinearLayout card = Ui.card(this, root);
        card.addView(Ui.body(this,
                "الماسح الذكي يكتشف حواف الورقة ويصحّح المنظور ويحسّن الإضاءة تلقائياً، "
                        + "ويحفظ النتيجة PDF مع صور الصفحات."));
        Button scanBtn = Ui.primaryButton(this, "بدء المسح الذكي", v -> launchSmartScanner());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        card.addView(scanBtn, lp);

        LinearLayout fallback = Ui.card(this, root);
        fallback.addView(Ui.heading(this, "بدائل يدوية"));
        fallback.addView(Ui.mutedText(this,
                "إن لم يتوفر الماسح الذكي على هذا الجهاز، اختر صوراً جاهزة أو التقط صورة "
                        + "وسنحوّلها إلى PDF مقاس A4."));
        Button galleryBtn = Ui.ghostButton(this, "صور من المعرض", v -> pickGalleryImages());
        Button cameraBtn = Ui.ghostButton(this, "التقاط بالكاميرا", v -> launchCamera());
        fallback.addView(Ui.buttonRow(this, galleryBtn, cameraBtn));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        status = Ui.mutedText(this, "");
        root.addView(status);
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultBox);
    }

    // ---------- الماسح الذكي ----------

    private void launchSmartScanner() {
        setBusy(true, "جارٍ تجهيز الماسح الذكي…");
        try {
            GmsDocumentScannerOptions options = new GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(50)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                            GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build();
            GmsDocumentScanning.getClient(options)
                    .getStartScanIntent(this)
                    .addOnSuccessListener(intentSender -> {
                        setBusy(false, "");
                        try {
                            startIntentSenderForResult(intentSender, REQ_SCAN, null, 0, 0, 0);
                        } catch (Exception e) {
                            showFallbackMessage();
                        }
                    })
                    .addOnFailureListener(e -> showFallbackMessage());
        } catch (Exception e) {
            showFallbackMessage();
        }
    }

    private void showFallbackMessage() {
        setBusy(false, "الماسح الذكي غير متاح على هذا الجهاز (قد يحتاج خدمات Google Play محدّثة). "
                + "استخدم البدائل اليدوية أعلاه: صور من المعرض أو التقاط بالكاميرا.");
        Ui.toast(this, "الماسح الذكي غير متاح، جرّب البدائل اليدوية");
    }

    private void handleScanResult(Intent data) {
        GmsDocumentScanningResult result;
        try {
            result = GmsDocumentScanningResult.fromActivityResultIntent(data);
        } catch (Exception e) {
            result = null;
        }
        if (result == null) {
            showFallbackMessage();
            return;
        }
        final GmsDocumentScanningResult scanResult = result;
        setBusy(true, "جارٍ حفظ نتيجة المسح…");
        new Thread(() -> {
            try {
                List<File> savedImages = new ArrayList<>();
                if (scanResult.getPages() != null) {
                    int i = 1;
                    for (GmsDocumentScanningResult.Page page : scanResult.getPages()) {
                        if (page.getImageUri() != null) {
                            savedImages.add(FileUtil.copyUriToScans(this, page.getImageUri(),
                                    FileUtil.stampName("scan_page" + i, "jpg")));
                            i++;
                        }
                    }
                }
                File pdf;
                if (scanResult.getPdf() != null && scanResult.getPdf().getUri() != null) {
                    pdf = FileUtil.copyUriToScans(this, scanResult.getPdf().getUri(),
                            FileUtil.stampName("scan", "pdf"));
                } else if (!savedImages.isEmpty()) {
                    List<Uri> uris = new ArrayList<>();
                    for (File f : savedImages) uris.add(FileUtil.fileUri(this, f));
                    pdf = FileUtil.imagesToPdf(this, uris, FileUtil.stampName("scan", "pdf"));
                } else {
                    throw new IllegalStateException("empty scan");
                }
                Library.touch(this, FileUtil.fileUri(this, pdf).toString(), pdf.getName(), "pdf");
                final File finalPdf = pdf;
                final int pages = savedImages.size();
                runOnUiThread(() -> {
                    setBusy(false, "تم المسح بنجاح" + (pages > 0 ? " (" + pages + " صفحة)" : "") + ".");
                    showPdfResult(finalPdf);
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false,
                        "تعذر حفظ نتيجة المسح. جرّب البدائل اليدوية أعلاه."));
            }
        }).start();
    }

    // ---------- البدائل اليدوية ----------

    private void pickGalleryImages() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_GALLERY);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق لاختيار الصور على هذا الجهاز");
        }
    }

    private void launchCamera() {
        try {
            cameraFile = new File(FileUtil.scansDir(this), FileUtil.stampName("camera", "jpg"));
            // إنشاء الملف مسبقاً حتى ينجح مزوّد الملفات في حلّ الـ Uri
            if (!cameraFile.exists()) cameraFile.createNewFile();
            Uri uri = FileUtil.fileUri(this, cameraFile);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            // أعلام المنح لا تصل إلى EXTRA_OUTPUT وحده؛ ClipData يجعل المنح
            // يصل إلى أي تطبيق كاميرا يختاره المستخدم من القائمة.
            intent.setClipData(ClipData.newRawUri("", uri));
            grantToCameraApps(intent, uri);
            startActivityForResult(intent, REQ_CAMERA);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق كاميرا متاح على هذا الجهاز");
        }
    }

    private void grantToCameraApps(Intent intent, Uri uri) {
        try {
            List<ResolveInfo> apps = getPackageManager()
                    .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo info : apps) {
                grantUriPermission(info.activityInfo.packageName, uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            }
        } catch (Exception ignored) { }
    }

    /** يحوّل صوراً مختارة/ملتقطة إلى PDF ويسجّله ويعرض أزراره. */
    private void imagesToPdfAndShow(List<Uri> images, String prefix) {
        if (images == null || images.isEmpty()) {
            setBusy(false, "لم تُختر أي صورة.");
            return;
        }
        setBusy(true, "جارٍ إنشاء PDF من " + images.size() + " صورة…");
        new Thread(() -> {
            try {
                File pdf = FileUtil.imagesToPdf(this, images, FileUtil.stampName(prefix, "pdf"));
                Library.touch(this, FileUtil.fileUri(this, pdf).toString(), pdf.getName(), "pdf");
                runOnUiThread(() -> {
                    setBusy(false, "تم إنشاء PDF بنجاح.");
                    showPdfResult(pdf);
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false, "تعذر إنشاء PDF من الصور المختارة."));
            }
        }).start();
    }

    // ---------- النتائج ----------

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

    private void setBusy(boolean busy, String message) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        status.setText(message);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCAN) {
            if (resultCode == RESULT_OK && data != null) {
                handleScanResult(data);
            } else {
                setBusy(false, "أُلغي المسح.");
            }
        } else if (requestCode == REQ_GALLERY) {
            if (resultCode != RESULT_OK || data == null) {
                setBusy(false, "أُلغي اختيار الصور.");
                return;
            }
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
            imagesToPdfAndShow(images, "scan");
        } else if (requestCode == REQ_CAMERA) {
            if (resultCode != RESULT_OK) {
                setBusy(false, "أُلغي الالتقاط.");
                return;
            }
            Uri photo = resolveCameraPhoto(data);
            if (photo == null) {
                setBusy(false, "لم تصل صورة من الكاميرا. جرّب اختيار صورة من المعرض.");
                return;
            }
            List<Uri> images = new ArrayList<>();
            images.add(photo);
            imagesToPdfAndShow(images, "scan");
        }
    }

    /** صورة الكاميرا: الملف الكامل إن كُتب، وإلا الصورة المصغرة من النتيجة. */
    private Uri resolveCameraPhoto(Intent data) {
        if (cameraFile != null && cameraFile.length() > 0) {
            return FileUtil.fileUri(this, cameraFile);
        }
        if (data != null && data.getExtras() != null) {
            Object thumb = data.getExtras().get("data");
            if (thumb instanceof Bitmap && cameraFile != null) {
                try (FileOutputStream out = new FileOutputStream(cameraFile)) {
                    ((Bitmap) thumb).compress(Bitmap.CompressFormat.JPEG, 92, out);
                    return FileUtil.fileUri(this, cameraFile);
                } catch (Exception ignored) { }
            }
        }
        return null;
    }
}
