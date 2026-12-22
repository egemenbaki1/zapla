package com.zapla.tv;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Posters for the Watch Next rows (Google TV's home, Sedir): content://com.zapla.tv.art/<name>.jpg, read only.
 * Only files of Zapla's poster folder, by their hashed names; nothing else can be named or listed, and no
 * page address appears in the link.
 */
public class ArtProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (!"r".equals(mode) || name == null || !name.matches("[0-9a-f]{1,8}_[0-9a-f]{1,8}\\.jpg") || uri.getPathSegments().size() != 1)
            throw new FileNotFoundException();
        File f = new File(new File(getContext().getFilesDir(), "art"), name);
        if (!f.isFile()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
