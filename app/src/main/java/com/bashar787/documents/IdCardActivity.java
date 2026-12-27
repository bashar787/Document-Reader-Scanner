package com.bashar787.documents;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * بطاقة هوية: صورة الوجه وصورة الظهر على صفحة A4 واحدة،
 * بحجم بطاقة حقيقي تقريباً (85.6×54مم)، جاهزة للطباعة والقصّ.
 */
public class IdCardActivity extends Activity {

    private static final int REQ_FRONT_GALLERY = 1201;
    private static final int REQ_BACK_GALLERY = 1202;
    private static final int REQ_FRONT_CAMERA = 1203;
    private static final int REQ_BACK_CAMERA = 1204;

    // حجم البطاقة الحقيقي بالنقاط: 85.6مم × 54مم
    private static final float CARD_W = 242.6f;
    private static final float CARD_H = 153f;

    private Uri frontUri;
    private Uri backUri;
    private ImageView frontPreview;
    private ImageView backPreview;
    private TextView frontState;
    private TextView backState;
    private TextView status;
    private ProgressBar progress;
    private LinearLayout resultBox;
    private Button createBtn;
    private File cameraFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.screen(this, "بطاقة هوية");

        LinearLayout intro = Ui.card(this, root);
        intro.addView(Ui.body(this,
                "اختر أو التقط صورة وجه البطاقة ثم ظهرها، وسنركّبهما في صفحة A4 واحدة "
                        + "بحجم البطاقة الحقيقي تقريباً، جاهزة للطباعة."));

        LinearLayout frontCard = Ui.card(this, root);
        frontCard.addView(Ui.heading(this, "الخطوة ١: صورة الوجه"));
        frontPreview = makePreview();
        frontCard.addView(frontPreview);
        frontState = Ui.mutedText(this, "لم تُختر صورة الوجه بعد");
        frontCard.addView(frontState);
        frontCard.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "من المعرض", v -> pickImage(REQ_FRONT_GALLERY)),
                Ui.ghostButton(this, "بالكاميرا", v -> launchCamera(REQ_FRONT_CAMERA))));

        LinearLayout backCard = Ui.card(this, root);
        backCard.addView(Ui.heading(this, "الخطوة ٢: صورة الظهر"));
        backPreview = makePreview();
        backCard.addView(backPreview);
        backState = Ui.mutedText(this, "لم تُختر صورة الظهر بعد");
        backCard.addView(backState);
        backCard.addView(Ui.buttonRow(this,
                Ui.ghostButton(this, "من المعرض", v -> pickImage(REQ_BACK_GALLERY)),
                Ui.ghostButton(this, "بالكاميرا", v -> launchCamera(REQ_BACK_CAMERA))));

        createBtn = Ui.primaryButton(this, "إنشاء PDF", v -> createPdf());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 10);
        root.addView(createBtn, lp);

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        status = Ui.mutedText(this, "");
        root.addView(status);
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultBox);
        updateCreateEnabled();
    }

    private ImageView makePreview() {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.rounded(Ui.cardBg(this), Ui.border(this), Ui.dp(this, 10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 160));
        lp.topMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 6);
        iv.setLayoutParams(lp);
        return iv;
    }

    // ---------- اختيار/التقاط ----------

    private void pickImage(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق لاختيار الصور على هذا الجهاز");
        }
    }

    private void launchCamera(int requestCode) {
        try {
            String side = requestCode == REQ_FRONT_CAMERA ? "idcard_front" : "idcard_back";
            cameraFile = new File(FileUtil.scansDir(this), FileUtil.stampName(side, "jpg"));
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
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            Ui.toast(this, "لا يوجد تطبيق كاميرا متاح على هذا الجهاز");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) {
            setBusy(false, "أُلغي الاختيار.");
            return;
        }
        boolean front = requestCode == REQ_FRONT_GALLERY || requestCode == REQ_FRONT_CAMERA;
        Uri uri = null;
        if (requestCode == REQ_FRONT_GALLERY || requestCode == REQ_BACK_GALLERY) {
            uri = data == null ? null : data.getData();
        } else {
            uri = resolveCameraPhoto(data);
        }
        if (uri == null) {
            Ui.toast(this, "لم تصل صورة. حاول مرة أخرى");
            return;
        }
        if (front) {
            frontUri = uri;
            frontState.setText("تم اختيار صورة الوجه ✓");
            loadPreview(uri, frontPreview);
        } else {
            backUri = uri;
            backState.setText("تم اختيار صورة الظهر ✓");
            loadPreview(uri, backPreview);
        }
        updateCreateEnabled();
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

    private void loadPreview(Uri uri, ImageView target) {
        new Thread(() -> {
            try {
                Bitmap bmp = decodeUpright(uri, 800);
                runOnUiThread(() -> target.setImageBitmap(bmp));
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "تعذر عرض معاينة الصورة"));
            }
        }).start();
    }

    private void updateCreateEnabled() {
        boolean ready = frontUri != null && backUri != null;
        createBtn.setEnabled(ready);
        createBtn.setAlpha(ready ? 1f : 0.5f);
        if (!ready) {
            status.setText(frontUri == null
                    ? "اختر صورة الوجه أولاً، ثم صورة الظهر."
                    : "بقيت صورة الظهر لإنشاء PDF.");
        } else {
            status.setText("الوجه والظهر جاهزان، اضغط «إنشاء PDF».");
        }
    }

    // ---------- إنشاء PDF ----------

    private void createPdf() {
        if (frontUri == null || backUri == null) {
            Ui.toast(this, "اختر صورة الوجه والظهر أولاً");
            return;
        }
        setBusy(true, "جارٍ تركيب البطاقة في صفحة A4…");
        final Uri front = frontUri;
        final Uri back = backUri;
        new Thread(() -> {
            PdfDocument doc = new PdfDocument();
            Bitmap frontBmp = null;
            Bitmap backBmp = null;
            try {
                frontBmp = decodeUpright(front, 1600);
                backBmp = decodeUpright(back, 1600);
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                        FileUtil.A4_W, FileUtil.A4_H, 1).create();
                PdfDocument.Page page = doc.startPage(info);
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);

                float left = (FileUtil.A4_W - CARD_W) / 2f;
                // الوجه متمركز في النصف العلوي، الظهر في النصف السفلي
                float frontTop = FileUtil.A4_H / 4f - CARD_H / 2f;
                float backTop = FileUtil.A4_H * 3f / 4f - CARD_H / 2f;
                drawLabel(canvas, "الوجه", frontTop - 14f);
                drawCard(canvas, frontBmp, new RectF(left, frontTop, left + CARD_W, frontTop + CARD_H));
                drawLabel(canvas, "الظهر", backTop - 14f);
                drawCard(canvas, backBmp, new RectF(left, backTop, left + CARD_W, backTop + CARD_H));

                doc.finishPage(page);
                File pdf = new File(FileUtil.scansDir(this), FileUtil.stampName("idcard", "pdf"));
                try (OutputStream out = new FileOutputStream(pdf)) {
                    doc.writeTo(out);
                }
                Library.touch(this, FileUtil.fileUri(this, pdf).toString(), pdf.getName(), "pdf");
                runOnUiThread(() -> {
                    setBusy(false, "تم إنشاء PDF البطاقة بنجاح.");
                    showPdfResult(pdf);
                });
            } catch (Exception e) {
                runOnUiThread(() -> setBusy(false, "تعذر إنشاء PDF. تأكد من الصورتين وحاول مجدداً."));
            } finally {
                doc.close();
                if (frontBmp != null) frontBmp.recycle();
                if (backBmp != null) backBmp.recycle();
            }
        }).start();
    }

    private void drawLabel(Canvas canvas, String text, float baselineY) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF5C7470);
        paint.setTextSize(13f);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, FileUtil.A4_W / 2f, baselineY, paint);
    }

    /** يرسم الصورة بملء قصّي (center-crop) داخل مستطيل البطاقة مع إطار قصّ. */
    private void drawCard(Canvas canvas, Bitmap bmp, RectF dst) {
        float dstRatio = dst.width() / dst.height();
        float srcRatio = (float) bmp.getWidth() / bmp.getHeight();
        Rect src;
        if (srcRatio > dstRatio) {
            int w = Math.round(bmp.getHeight() * dstRatio);
            int x = (bmp.getWidth() - w) / 2;
            src = new Rect(x, 0, x + w, bmp.getHeight());
        } else {
            int h = Math.round(bmp.getWidth() / dstRatio);
            int y = (bmp.getHeight() - h) / 2;
            src = new Rect(0, y, bmp.getWidth(), y + h);
        }
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.save();
        canvas.clipRect(dst);
        canvas.drawBitmap(bmp, src, dst, paint);
        canvas.restore();
        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(0.75f);
        border.setColor(0xFF9DB8B3);
        canvas.drawRoundRect(dst, 8f, 8f, border);
    }

    /** فكّ صورة مع تصحيح اتجاه EXIF (صور الكاميرا غالباً مدوّرة). */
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
}
