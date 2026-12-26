package com.zapla.tv;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.File;
import java.util.List;

/**
 * Publishes the "continue watching" shelf to Android's Watch Next list, the row Google TV's home and launchers
 * such as Sedir show. Each row opens the video in Zapla TV at its saved position. Only what the shelf already
 * shows is published: the show, the episode label, the position, and the poster Zapla saved for it.
 *
 * The rows are Zapla's own (Android scopes them to the package); every sync replaces them all, so a finished
 * or removed video leaves the list too.
 */
final class WatchNextSync {
    private WatchNextSync() { }

    static final String ART_AUTHORITY = "com.zapla.tv.art";
    private static final int MAX = 8;
    private static Handler worker;
    private static final Runnable[] pending = new Runnable[1];

    /** Re-publishes shortly (several saves in a row cost one sync). Any thread. */
    static synchronized void later(Context c) {
        Context app = c.getApplicationContext();
        if (worker == null) {
            HandlerThread t = new HandlerThread("watch-next");
            t.start();
            worker = new Handler(t.getLooper());
        }
        if (pending[0] != null) worker.removeCallbacks(pending[0]);
        pending[0] = () -> sync(app);
        worker.postDelayed(pending[0], 1500);
    }

    static void sync(Context c) {
        if (c.getPackageManager().resolveContentProvider(TvContract.AUTHORITY, 0) == null) return;   // not a TV
        ContentResolver cr = c.getContentResolver();
        try {
            List<Shelf.Item> items = Shelf.items(c, MAX);
            cr.delete(TvContract.WatchNextPrograms.CONTENT_URI, null, null);   // our own rows only
            for (Shelf.Item it : items) cr.insert(TvContract.WatchNextPrograms.CONTENT_URI, values(c, it));
        } catch (Exception e) {
            android.util.Log.w("ZaplaTV", "watch next", e);
        }
    }

    private static ContentValues values(Context c, Shelf.Item it) {
        ContentValues v = new ContentValues();
        boolean episode = !"continue".equals(it.kind) || it.episode != null && it.episode.matches(".*\\d.*");
        v.put(TvContract.WatchNextPrograms.COLUMN_TYPE, episode ? TvContract.WatchNextPrograms.TYPE_TV_EPISODE : TvContract.WatchNextPrograms.TYPE_MOVIE);
        v.put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
                "next".equals(it.kind) ? TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                        : "new".equals(it.kind) ? TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEW
                        : TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE);
        v.put(TvContract.WatchNextPrograms.COLUMN_TITLE, it.show);
        if (it.episode != null && !it.episode.isEmpty()) v.put(TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE, it.episode);
        if (it.dur > 0) v.put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, (int) Math.min(Integer.MAX_VALUE, it.dur));
        if (it.pos > 0) v.put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, (int) Math.min(Integer.MAX_VALUE, it.pos));
        v.put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, it.time > 0 ? it.time : System.currentTimeMillis());
        v.put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, it.page);
        Intent open = new Intent(ReadyActivity.ACTION_OPEN).setClassName(c.getPackageName(), ReadyActivity.class.getName())
                .putExtra("page", it.page).putExtra("title", it.show);
        v.put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, open.toUri(Intent.URI_INTENT_SCHEME));
        File art = Library.artFile(c, it.page);
        if (art.exists()) {
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, new Uri.Builder().scheme("content").authority(ART_AUTHORITY).appendPath(art.getName()).build().toString());
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_2_3);
        }
        return v;
    }
}
