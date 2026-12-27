package com.xiaoyu.codexmobile;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Only a temporary capture, never an arbitrary file path. URI access is granted to the camera for one result. */
public final class CaptureProvider extends ContentProvider {
    static Uri create(Context context) throws IOException {
        File folder = new File(context.getCacheDir(), "captures");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException();
        File[] stale = folder.listFiles();
        if (stale != null) for (File f : stale) {
            if (f.getName().matches("photo-[0-9]+\\.jpg") && System.currentTimeMillis() - f.lastModified() > 86400000L) f.delete();
        }
        File image = File.createTempFile("photo-", ".jpg", folder);
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".captures").appendPath(image.getName()).build();
    }
    private File resolve(Uri uri) {
        String name = uri.getLastPathSegment();
        if (!(getContext().getPackageName() + ".captures").equals(uri.getAuthority()) || uri.getPathSegments().size() != 1
                || name == null || !name.matches("photo-[0-9]+\\.jpg")) throw new IllegalArgumentException("Invalid camera image");
        return new File(new File(getContext().getCacheDir(), "captures"), name);
    }
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { resolve(uri); return "image/jpeg"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolve(uri);
        if (!f.isFile()) throw new FileNotFoundException();
        int flags = mode.equals("r") ? ParcelFileDescriptor.MODE_READ_ONLY : ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE;
        return ParcelFileDescriptor.open(f, flags);
    }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String sort) {
        File f = resolve(uri);
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(f.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(f.length());
            else row.add(null);
        }
        return cursor;
    }
    @Override public int delete(Uri uri, String where, String[] args) {
        if (android.os.Binder.getCallingUid() != android.os.Process.myUid()) throw new SecurityException();
        return resolve(uri).delete() ? 1 : 0;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
}
