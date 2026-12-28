package com.bashar787.documents;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.pdf.PdfDocument;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.print.PrintAttributes;
import android.print.PrintManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** أدوات ملفات: أسماء/امتدادات، حفظ داخل التطبيق، مشاركة، طباعة، صور→PDF. */
public final class FileUtil {
    private FileUtil() {}

    public static final String AUTHORITY = "com.bashar787.documents.fileprovider";
    // مقاس A4 بالنقاط (72dpi): 210×297مم
    public static final int A4_W = 595;
    public static final int A4_H = 842;

    public static String displayName(Context c, Uri uri) {
        if (uri == null) return "";
        if ("file".equals(uri.getScheme())) {
            String p = uri.getLastPathSegment();
            return p == null ? "" : p;
        }
        try (Cursor cur = c.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                String n = cur.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) { }
        String seg = uri.getLastPathSegment();
        return seg == null ? "ملف" : seg;
    }

    public static String extension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String mimeFor(String ext) {
        switch (ext == null ? "" : ext) {
            case "pdf": return "application/pdf";
            case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx": return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "ppt": return "application/vnd.ms-powerpoint";
            case "doc": return "application/msword";
            case "xls": return "application/vnd.ms-excel";
            case "txt": case "md": case "csv": case "json": case "xml": case "html": case "htm":
                return "text/plain";
            case "jpg": case "jpeg": return "image/jpeg";
            case "png": return "image/png";
            case "webp": return "image/webp";
            case "gif": return "image/gif";
            default: return "application/octet-stream";
        }
    }

    public static boolean isImageExt(String ext) {
        return "jpg".equals(ext) || "jpeg".equals(ext) || "png".equals(ext)
                || "webp".equals(ext) || "gif".equals(ext) || "bmp".equals(ext);
    }

    /** مجلد المسحات داخل تخزين التطبيق الخاص. */
    public static File scansDir(Context c) {
        File d = new File(c.getFilesDir(), "scans");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static String stampName(String prefix, String ext) {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        return prefix + "_" + ts + "." + ext;
    }

    public static File copyUriToScans(Context c, Uri src, String fileName) throws IOException {
        File dst = new File(scansDir(c), fileName);
        try (InputStream in = c.getContentResolver().openInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            if (in == null) throw new IOException("تعذر فتح الملف المصدر");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return dst;
    }

    public static Uri fileUri(Context c, File f) {
        return ScanFileProvider.uriForFile(f);
    }

    public static void shareFile(Activity a, File f, String mime) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, fileUri(a, f));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(i, "مشاركة"));
    }

    public static void shareUri(Activity a, Uri uri, String mime) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(i, "مشاركة"));
    }

    public static void openExternal(Activity a, Uri uri, String mime) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(Intent.createChooser(i, "فتح بتطبيق آخر"));
        } catch (Exception e) {
            Ui.toast(a, "لا يوجد تطبيق آخر قادر على فتح هذا الملف");
        }
    }

    /** طباعة PDF موجود (Uri) عبر خدمة طباعة أندرويد. */
    public static void printPdf(Activity a, Uri uri, String jobName) {
        PrintManager pm = (PrintManager) a.getSystemService(Context.PRINT_SERVICE);
        if (pm == null) { Ui.toast(a, "الطباعة غير متاحة على هذا الجهاز"); return; }
        pm.print(jobName, new PdfPrintAdapter(a, uri, jobName),
                new PrintAttributes.Builder()
                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                        .build());
    }

    /**
     * تحميل صورة من Uri مع تصغير آمن للذاكرة (أقصى بعد تقريبي) وتصحيح
     * اتجاه EXIF: صور الكاميرا العمودية تُخزَّن غالباً أفقية مع وسم اتجاه،
     * وBitmapFactory وحده يتجاهله فتظهر الصورة مدوّرة في العارض وPDF.
     */
    public static Bitmap decodeBitmap(Context c, Uri uri, int maxDim) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap bmp;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            bmp = BitmapFactory.decodeStream(in, null, opts);
            if (bmp == null) throw new IOException("تعذر قراءة الصورة");
        }
        return applyExifOrientation(c, uri, bmp);
    }

    /** يدوّر/يعكس الصورة حسب وسم EXIF إن وُجد، ويعيدها كما هي عند غيابه. */
    private static Bitmap applyExifOrientation(Context c, Uri uri, Bitmap bmp) {
        int orientation;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return bmp;
            orientation = new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            return bmp;
        }
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setRotate(180);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(270);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(270);
                break;
            default:
                return bmp;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(
                    bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), matrix, true);
            if (rotated != bmp) bmp.recycle();
            return rotated;
        } catch (Exception e) {
            return bmp;
        }
    }

    /**
     * صور → PDF مقاس A4: كل صورة في صفحة، ملاءمة داخل هوامش مع الحفاظ على النسبة.
     * يعيد ملف PDF داخل scans/.
     */
    public static File imagesToPdf(Context c, List<Uri> images, String fileName) throws IOException {
        PdfDocument doc = new PdfDocument();
        try {
            int margin = 36;
            for (Uri uri : images) {
                Bitmap bmp = decodeBitmap(c, uri, 2480);
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(A4_W, A4_H, 1).create();
                PdfDocument.Page page = doc.startPage(info);
                float availW = A4_W - margin * 2f;
                float availH = A4_H - margin * 2f;
                float scale = Math.min(availW / bmp.getWidth(), availH / bmp.getHeight());
                float w = bmp.getWidth() * scale;
                float h = bmp.getHeight() * scale;
                float left = (A4_W - w) / 2f;
                float top = (A4_H - h) / 2f;
                page.getCanvas().drawColor(0xFFFFFFFF);
                page.getCanvas().drawBitmap(bmp, null,
                        new android.graphics.RectF(left, top, left + w, top + h), null);
                doc.finishPage(page);
                bmp.recycle();
            }
            File dst = new File(scansDir(c), fileName);
            try (OutputStream out = new FileOutputStream(dst)) {
                doc.writeTo(out);
            }
            return dst;
        } finally {
            doc.close();
        }
    }
}
