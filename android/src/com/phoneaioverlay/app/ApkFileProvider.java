package com.phoneaioverlay.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Zero-dependency ContentProvider serving downloaded LAN hot-update APKs from app cache
 * to Android's package installer with FLAG_GRANT_READ_URI_PERMISSION.
 */
public class ApkFileProvider extends ContentProvider {
    public static final String AUTHORITY = "com.phoneaioverlay.app.apkprovider";

    public static Uri uriForUpdateApk() {
        return Uri.parse("content://" + AUTHORITY + "/overlay_update.apk");
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("No context");
        File f = new File(getContext().getCacheDir(), "overlay_update.apk");
        if (!f.isFile()) throw new FileNotFoundException("Update APK missing: " + f.getAbsolutePath());
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] sa, String so) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
