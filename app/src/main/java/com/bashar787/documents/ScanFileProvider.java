package com.bashar787.documents;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * مزوّد ملفات بسيط لمشاركة ملفات scans/ الداخلية دون اعتماديات AndroidX.
 * الـ Uri: content://com.bashar787.documents.fileprovider/scans/<اسم الملف>
 */
public class ScanFileProvider extends ContentProvider {

    public static Uri uriForFile(File f) {
        return new Uri.Builder()
                .scheme("content")
                .authority(FileUtil.AUTHORITY)
                .appendPath("scans")
                .appendPath(f.getName())
                .build();
    }

    private File resolve(Uri uri, boolean mustExist) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) {
            throw new FileNotFoundException("اسم ملف غير صالح");
        }
        File f = new File(FileUtil.scansDir(getContext()), name);
        if (mustExist && !f.exists()) throw new FileNotFoundException(name);
        return f;
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        // دعم الكتابة حتى تستطيع الكاميرا الحفظ عبر EXTRA_OUTPUT
        boolean write = mode != null && mode.contains("w");
        int flags = ParcelFileDescriptor.parseMode(mode == null ? "r" : mode);
        return ParcelFileDescriptor.open(resolve(uri, !write), flags);
    }

    @Override
    public String getType(Uri uri) {
        return FileUtil.mimeFor(FileUtil.extension(uri.getLastPathSegment()));
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File f = resolve(uri, true);
            cursor.addRow(new Object[]{f.getName(), f.length()});
        } catch (FileNotFoundException ignored) { }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
