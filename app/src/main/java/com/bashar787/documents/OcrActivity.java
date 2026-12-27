package com.bashar787.documents;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.googlecode.tesseract.android.TessBaseAPI;

/**
 * استخراج نص من صورة: Tesseract (عربي + إنجليزي، دون إنترنت) أساساً،
 * مع زر اختياري ML Kit للإنجليزية السريعة.
 */
public class OcrActivity extends Activity {

    private static final int REQ_GALLERY = 1301;
    private static final int REQ_CAMERA = 1302;
    private static final int REQ_SAVE_TXT = 1303;
    private static final int REQ_SAVE_DOCX = 1304;

    private Uri imageUri;
    private ImageView preview;
    private EditText resultText;
    private TextView status;
    private ProgressBar progress;
    private File cameraFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.screen(this, "استخراج نص من صورة");

        LinearLayout pickCard = Ui.card(this, root);
        pickCard.addView(Ui.body(this,
                "اختر صورة فيها نص عربي أو إنجليزي، وسنستخرج النص منها دون إنترنت. "
                        + "كلما كانت الصورة أوضح وأقرب للنص كانت النتيجة أدق."));
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setBackground(Ui.rounded(Ui.cardBg(this), Ui.border(this), Ui.dp(this, 10)));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 180));
        previewLp.topMargin = Ui.dp(this, 10);
        previewLp.bottomMargin = Ui.dp(this, 6);
        preview.setLayoutParams(previewLp);
        pickCard.addView(preview);
        pickCard.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "من المعرض", v -> pickImage()),
                Ui.ghostButton(this, "بالكاميرا", v -> launchCamera())));

        LinearLayout runCard = Ui.card(this, root);
        Button ocrBtn = Ui.primaryButton(this, "استخراج النص (عربي + إنجليزي)",
                v -> runTesseract());
        LinearLayout.LayoutParams fullLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        runCard.addView(ocrBtn, fullLp);
        Button mlkitBtn = Ui.amberButton(this, "إنجليزية سريعة (ML Kit)", v -> runMlKit());
        LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlLp.topMargin = Ui.dp(this, 8);
        runCard.addView(mlkitBtn, mlLp);
        runCard.addView(Ui.mutedText(this,
                "زر ML Kit للإنجليزية فقط، وقد يحتاج تنزيل نموذجه أول مرة عبر خدمات Google Play."));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        status = Ui.mutedText(this, "");
        root.addView(status);

        LinearLayout resultCard = Ui.card(this, root);
        resultCard.addView(Ui.heading(this, "النص المستخرج"));
        resultText = new EditText(this);
        resultText.setHint("سيظهر النص المستخرج هنا، ويمكنك تحريره وتحديده…");
        resultText.setMinLines(10);
        resultText.setGravity(Gravity.TOP | Gravity.START);
        resultText.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        resultText.setTextSize(16);
        resultText.setTextColor(Ui.text(this));
        resultText.setBackground(Ui.rounded(Ui.cardBg(this), Ui.border(this), Ui.dp(this, 10)));
        int pad = Ui.dp(this, 12);
        resultText.setPadding(pad, pad, pad, pad);
        resultCard.addView(resultText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        resultCard.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "نسخ", v -> copyText()),
                Ui.ghostButton(this, "مشاركة نص", v -> shareText())));
        resultCard.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "حفظ TXT", v -> saveViaSaf(REQ_SAVE_TXT, "text/plain", "txt")),
                Ui.ghostButton(this, "تصدير DOCX", v -> saveViaSaf(REQ_SAVE_DOCX,
                        FileUtil.mimeFor("docx"), "docx"))));

        // صورة واردة من شاشة أخرى
        String incoming = getIntent() == null ? null : getIntent().getStringExtra("uri");
        if (incoming != null && !incoming.isEmpty()) {
            imageUri = Uri.parse(incoming);
            loadPreview();
            runTesseract();
        }
    }

    // ---------- اختيار/التقاط ----------

    private void pickImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_GALLERY);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق لاختيار الصور على هذا الجهاز");
        }
    }

    private void launchCamera() {
        try {
            cameraFile = new File(FileUtil.scansDir(this), FileUtil.stampName("ocr", "jpg"));
            if (!cameraFile.exists()) cameraFile.createNewFile();
            Uri uri = FileUtil.fileUri(this, cameraFile);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            try {
                List<ResolveInfo> apps = getPackageManager()
                        .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
                for (ResolveInfo info : apps) {
                    grantUriPermission(info.activityInfo.packageName, uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                }
            } catch (Exception ignored) { }
            startActivityForResult(intent, REQ_CAMERA);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق كاميرا متاح على هذا الجهاز");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_GALLERY || requestCode == REQ_CAMERA) {
            if (resultCode != RESULT_OK) {
                setBusy(false, "أُلغي الاختيار.");
                return;
            }
            Uri uri = requestCode == REQ_GALLERY
                    ? (data == null ? null : data.getData())
                    : resolveCameraPhoto(data);
            if (uri == null) {
                Ui.toast(this, "لم تصل صورة. حاول مرة أخرى");
                return;
            }
            imageUri = uri;
            loadPreview();
            setBusy(false, "الصورة جاهزة، اضغط «استخراج النص».");
        } else if (requestCode == REQ_SAVE_TXT || requestCode == REQ_SAVE_DOCX) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                setBusy(false, "أُلغي الحفظ.");
                return;
            }
            writeResultTo(data.getData(), requestCode == REQ_SAVE_DOCX);
        }
    }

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

    private void loadPreview() {
        final Uri uri = imageUri;
        new Thread(() -> {
            try {
                Bitmap bmp = decodeUpright(uri, 800);
                runOnUiThread(() -> preview.setImageBitmap(bmp));
            } catch (Exception ignored) { }
        }).start();
    }

    // ---------- Tesseract ----------

    private void runTesseract() {
        if (imageUri == null) {
            Ui.toast(this, "اختر صورة أولاً من المعرض أو الكاميرا");
            return;
        }
        final Uri uri = imageUri;
        setBusy(true, "جارٍ استخراج النص… قد يستغرق ذلك ثوانيَ، وأول مرة أطول قليلاً لتجهيز البيانات.");
        new Thread(() -> {
            TessBaseAPI api = null;
            Bitmap prepared = null;
            try {
                ensureTessData();
                Bitmap bmp = decodeUpright(uri, 3000);
                prepared = preprocess(bmp);
                if (prepared != bmp) bmp.recycle();
                api = new TessBaseAPI();
                boolean ok = api.init(getFilesDir().getAbsolutePath(), "ara+eng");
                if (!ok) throw new IllegalStateException("tesseract init failed");
                api.setImage(prepared);
                String text = api.getUTF8Text();
                final String result = text == null ? "" : text.trim();
                runOnUiThread(() -> {
                    setBusy(false, result.isEmpty()
                            ? "لم يُعثر على نص واضح في الصورة. جرّب صورة أوضح وأقرب."
                            : "تم استخراج النص. راجعه وحرّره إن لزم قبل الحفظ.");
                    if (!result.isEmpty()) resultText.setText(result);
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false,
                        "تعذر استخراج النص من هذه الصورة. جرّب صورة أخرى أوضح."));
            } finally {
                if (api != null) {
                    try { api.recycle(); } catch (Exception ignored) { }
                }
                if (prepared != null) prepared.recycle();
            }
        }).start();
    }

    /** نسخ بيانات اللغتين من assets إلى filesDir/tessdata عند أول استخدام. */
    private void ensureTessData() throws Exception {
        File dir = new File(getFilesDir(), "tessdata");
        if (!dir.exists()) dir.mkdirs();
        for (String lang : new String[]{"ara", "eng"}) {
            File dst = new File(dir, lang + ".traineddata");
            if (dst.exists() && dst.length() > 0) continue;
            try (InputStream in = getAssets().open("tessdata/" + lang + ".traineddata");
                 OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    /** معالجة مسبقة: رمادي + رفع تباين + تكبير الصور الصغيرة لتحسين الدقة. */
    private Bitmap preprocess(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        float scale = 1f;
        if (w < 1500) scale = Math.min(1500f / w, 3f);
        int outW = Math.round(w * scale);
        int outH = Math.round(h * scale);
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(0xFFFFFFFF);
        // رمادي ثم تباين أعلى قليلاً
        ColorMatrix gray = new ColorMatrix();
        gray.setSaturation(0f);
        float contrast = 1.25f;
        float translate = (-0.5f * contrast + 0.5f) * 255f;
        ColorMatrix contrastMatrix = new ColorMatrix(new float[]{
                contrast, 0, 0, 0, translate,
                0, contrast, 0, 0, translate,
                0, 0, contrast, 0, translate,
                0, 0, 0, 1, 0});
        contrastMatrix.preConcat(gray);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new ColorMatrixColorFilter(contrastMatrix));
        Matrix matrix = new Matrix();
        matrix.postScale(scale, scale);
        canvas.drawBitmap(src, matrix, paint);
        return out;
    }

    // ---------- ML Kit (إنجليزية سريعة) ----------

    private void runMlKit() {
        if (imageUri == null) {
            Ui.toast(this, "اختر صورة أولاً من المعرض أو الكاميرا");
            return;
        }
        final Uri uri = imageUri;
        setBusy(true, "جارٍ الاستخراج السريع بالإنجليزية…");
        new Thread(() -> {
            try {
                Bitmap bmp = decodeUpright(uri, 2000);
                InputImage image = InputImage.fromBitmap(bmp, 0);
                runOnUiThread(() -> {
                    TextRecognizer recognizer = TextRecognition.getClient(
                            new TextRecognizerOptions.Builder().build());
                    recognizer.process(image)
                            .addOnSuccessListener(text -> {
                                String result = text.getText() == null ? "" : text.getText().trim();
                                setBusy(false, result.isEmpty()
                                        ? "لم يعثر ML Kit على نص إنجليزي في الصورة."
                                        : "تم الاستخراج السريع (إنجليزية).");
                                if (!result.isEmpty()) resultText.setText(result);
                            })
                            .addOnFailureListener(e -> setBusy(false,
                                    "تعذر الاستخراج السريع (ML Kit) — قد يحتاج تنزيل نموذجه أول مرة "
                                            + "عبر خدمات Google Play. زر «استخراج النص» الأساسي يعمل دون إنترنت."))
                            .addOnCompleteListener(task -> {
                                try { recognizer.close(); } catch (Exception ignored) { }
                                bmp.recycle();
                            });
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false, "تعذر قراءة الصورة للاستخراج السريع."));
            }
        }).start();
    }

    // ---------- إجراءات النص ----------

    private String currentText() {
        return resultText.getText() == null ? "" : resultText.getText().toString();
    }

    private void copyText() {
        String text = currentText().trim();
        if (text.isEmpty()) {
            Ui.toast(this, "لا يوجد نص لنسخه بعد");
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("نص مستخرج", text));
            Ui.toast(this, "تم نسخ النص");
        }
    }

    private void shareText() {
        String text = currentText().trim();
        if (text.isEmpty()) {
            Ui.toast(this, "لا يوجد نص لمشاركته بعد");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(intent, "مشاركة النص"));
    }

    private void saveViaSaf(int requestCode, String mime, String ext) {
        if (currentText().trim().isEmpty()) {
            Ui.toast(this, "لا يوجد نص لحفظه بعد");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_TITLE, FileUtil.stampName("ocr", ext));
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق لحفظ الملفات على هذا الجهاز");
        }
    }

    private void writeResultTo(Uri dst, boolean docx) {
        final String text = currentText();
        setBusy(true, "جارٍ الحفظ…");
        new Thread(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(dst)) {
                if (out == null) throw new IllegalStateException("no output");
                if (docx) {
                    DocxExport.writeDocx(out, text);
                } else {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
                runOnUiThread(() -> setBusy(false,
                        docx ? "تم حفظ ملف DOCX بنجاح." : "تم حفظ ملف TXT بنجاح."));
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false, "تعذر الحفظ في المكان المختار."));
            }
        }).start();
    }

    // ---------- أدوات ----------

    /** فكّ صورة مع تصحيح اتجاه EXIF. */
    private Bitmap decodeUpright(Uri uri, int maxDim) throws Exception {
        Bitmap bmp = FileUtil.decodeBitmap(this, uri, maxDim);
        int rotation = 0;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                ExifInterface exif = new ExifInterface(in);
                int orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90) rotation = 90;
                else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) rotation = 180;
                else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) rotation = 270;
            }
        } catch (Exception ignored) { }
        if (rotation == 0) return bmp;
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), matrix, true);
        if (rotated != bmp) bmp.recycle();
        return rotated;
    }

    private void setBusy(boolean busy, String message) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        status.setText(message);
    }
}
