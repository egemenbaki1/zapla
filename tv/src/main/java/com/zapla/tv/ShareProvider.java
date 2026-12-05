package com.zapla.tv;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import org.json.JSONObject;

/**
 * Share channel for Sedir Launcher. Signature protected: only apps signed with the same key can read it.
 *   content://com.zapla.tv.share/history   watch history (title, pos, dur)
 *   content://com.zapla.tv.share/library   "continue watching" shelf (kind, show, episode, page, pos, dur)
 *   content://com.zapla.tv.share/catalog   catalog shows (kind, name, count, genres, year, poster, last, episode, pos, dur, key)
 *   content://com.zapla.tv.share/art?page=…   that page's poster (the site's own image)
 *   delete(history, "title=?", [title])    remove an entry
 */
public class ShareProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String what = uri.getLastPathSegment();
        if ("library".equals(what)) {
            MatrixCursor c = new MatrixCursor(new String[]{"kind", "show", "episode", "page", "pos", "dur"});
            for (Shelf.Item it : Shelf.items(getContext(), 4)) c.addRow(new Object[]{it.kind, it.show, it.episode, it.page, it.pos, it.dur});
            return c;
        }
        if ("catalog".equals(what)) {
            MatrixCursor c = new MatrixCursor(new String[]{"kind", "name", "count", "genres", "year", "poster", "last", "episode", "pos", "dur", "key"});
            String only = uri.getQueryParameter("kind");
            for (Index.Show s : Index.shows(getContext(), only)) {
                JSONObject next = s.items.get(0);
                if (TitleParser.SERIES.equals(s.kind))   // the episode to watch next: first unwatched
                    for (JSONObject e : s.items) if (!e.optBoolean("watched")) { next = e; break; }
                c.addRow(new Object[]{s.kind, s.name, s.items.size(), android.text.TextUtils.join(",", s.genres), s.year, s.poster, s.last,
                        TitleParser.SERIES.equals(s.kind) ? Index.label(next) : "", next.optLong("pos"), next.optLong("dur"), next.optString("key")});
            }
            return c;
        }
        if (!"history".equals(what)) return null;
        MatrixCursor c = new MatrixCursor(new String[]{"title", "pos", "dur"});
        for (JSONObject h : History.list(getContext())) c.addRow(new Object[]{h.optString("title"), h.optLong("pos"), h.optLong("dur")});
        return c;
    }

    @Override
    public android.os.ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        if (!"art".equals(uri.getLastPathSegment())) throw new java.io.FileNotFoundException();
        String page = uri.getQueryParameter("page");
        java.io.File a = page == null ? null : Library.artFile(getContext(), page);
        if (a == null || !a.exists()) throw new java.io.FileNotFoundException("no poster");
        return android.os.ParcelFileDescriptor.open(a, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        if (!"history".equals(uri.getLastPathSegment()) || args == null || args.length == 0) return 0;
        History.remove(getContext(), args[0]);
        return 1;
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
