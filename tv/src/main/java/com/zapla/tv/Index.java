package com.zapla.tv;

import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Title index of every cast video (the public catalog: series / films / other, TMDB genres and posters).
 * Every video sent to the TV, sorted into series (by show, season, episode), films and other videos.
 * Stored on the TV only (files/catalog.json). Genres and posters come from TMDB when the user has
 * entered their own free TMDB key; without one the catalog still sorts by kind and name.
 */
final class Index {
    private static final int MAX = 600;
    private static List<JSONObject> cache;

    private Index() { }

    static final class Show {
        String kind, name, key, poster, overview;
        List<String> genres = new ArrayList<>();
        int year;
        long last;
        final List<JSONObject> items = new ArrayList<>();
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "catalog.json"); }

    static synchronized List<JSONObject> all(Context c) {
        if (cache != null) return cache;
        cache = new ArrayList<>();
        File f = file(c);
        if (f.exists()) {
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int off = 0;
                while (off < b.length) { int r = in.read(b, off, b.length - off); if (r < 0) break; off += r; }
                JSONArray a = new JSONArray(new String(b, 0, off, StandardCharsets.UTF_8));
                for (int i = 0; i < a.length(); i++) cache.add(a.getJSONObject(i));
            } catch (Exception e) {
                android.util.Log.w("Zapla", "catalog unreadable, starting empty", e);
            }
        }
        return cache;
    }

    private static synchronized void write(Context c) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < cache.size() && i < MAX; i++) a.put(cache.get(i));
        File tmp = new File(c.getFilesDir(), "catalog.json.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (Exception e) { return; }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(file(c));
    }

    /** A video started playing: add it (or move it to the front) and look its show up on TMDB. */
    static void add(Context c, Intent player, String key, String title) {
        JSONObject extras = History.extrasOf(player);
        if (key == null || key.isEmpty() || extras == null) return;
        String page = player.getStringExtra("page");
        TitleParser.Parsed p = TitleParser.parse(title, page);
        // what came in and how it was sorted: a wrongly sorted title becomes a parser test (docs/TESTING.md)
        android.util.Log.i("Zapla", "katalog: " + p + " <- \"" + title + "\" | " + page);
        JSONObject e;
        synchronized (Index.class) {
            List<JSONObject> l = all(c);
            JSONObject old = null;
            for (JSONObject o : l) if (key.equals(o.optString("key"))) { old = o; break; }
            if (old != null) l.remove(old);
            e = old != null ? old : new JSONObject();
            try {
                e.put("key", key).put("title", title == null ? "" : title).put("kind", p.kind).put("show", p.show)
                        .put("season", p.season).put("episode", p.episode).put("year", p.year)
                        .put("page", page == null ? "" : page).put("extras", extras)
                        .put("last", System.currentTimeMillis());
                if (!e.has("added")) e.put("added", System.currentTimeMillis());
            } catch (Exception ignored) { }
            l.add(0, e);
            while (l.size() > MAX) l.remove(l.size() - 1);
            write(c);
        }
        Tmdb.lookupLater(c, p.kind, p.show, p.year);
    }

    static synchronized void progress(Context c, String key, long pos, long dur) { progress(c, key, pos, dur, -1); }

    static synchronized void progress(Context c, String key, long pos, long dur, long creditsLeftMs) {
        if (key == null) return;
        for (JSONObject o : all(c)) {
            if (!key.equals(o.optString("key"))) continue;
            try {
                o.put("pos", pos).put("dur", dur);
                // the history's rule: a 4 min clip was "watched" after its first minute with "the last 3 min"
                if (History.finished(pos, dur, creditsLeftMs)) o.put("watched", true);
            } catch (Exception ignored) { }
            write(c);
            return;
        }
    }

    /** Saved position of an unfinished entry, 0 otherwise. */
    static synchronized long position(Context c, String key) {
        for (JSONObject o : all(c)) if (key != null && key.equals(o.optString("key"))) return o.optBoolean("watched") ? 0 : o.optLong("pos");
        return 0;
    }

    static synchronized void remove(Context c, String key) {
        all(c).removeIf(o -> key.equals(o.optString("key")));
        write(c);
    }

    static synchronized void removeShow(Context c, String showKey) {
        all(c).removeIf(o -> showKey.equals(TitleParser.showKey(o.optString("kind"), o.optString("show"))));
        write(c);
    }

    /** Videos grouped by show (series by name; every film and other video is its own entry), newest first. */
    static synchronized List<Show> shows(Context c, String kind) {
        Map<String, Show> m = new LinkedHashMap<>();
        for (JSONObject o : all(c)) {
            if (kind != null && !kind.equals(o.optString("kind"))) continue;
            boolean series = TitleParser.SERIES.equals(o.optString("kind"));
            String sk = series ? TitleParser.showKey(o.optString("kind"), o.optString("show")) : "v|" + o.optString("key");
            Show s = m.get(sk);
            if (s == null) {
                s = new Show();
                s.kind = o.optString("kind");
                s.name = o.optString("show");
                if (s.name.isEmpty()) s.name = o.optString("title");
                s.key = sk;
                s.year = o.optInt("year");
                s.last = o.optLong("last");
                JSONObject meta = Tmdb.meta(c, s.kind, o.optString("show"), s.year);
                if (meta != null) {
                    s.poster = meta.optString("poster", null);
                    s.overview = meta.optString("overview", null);
                    JSONArray g = meta.optJSONArray("genres");
                    if (g != null) for (int i = 0; i < g.length(); i++) s.genres.add(g.optString(i));
                    if (s.year == 0) s.year = meta.optInt("year");
                }
                m.put(sk, s);
            }
            s.items.add(o);
        }
        List<Show> out = new ArrayList<>(m.values());
        for (Show s : out) if (TitleParser.SERIES.equals(s.kind)) Collections.sort(s.items, (a, b) -> {
            int d = Integer.compare(a.optInt("season"), b.optInt("season"));
            return d != 0 ? d : Integer.compare(a.optInt("episode"), b.optInt("episode"));
        });
        return out;
    }

    /** Opens a catalog entry in the player, at its saved position (the player reads it from History). */
    static Intent intentFor(Context c, JSONObject item) {
        try {
            return History.intentFor(c, new JSONObject().put("extras", item.optJSONObject("extras")));
        } catch (Exception e) {
            return new Intent(c, PlayerActivity.class);
        }
    }

    static String label(JSONObject item) {
        if (TitleParser.SERIES.equals(item.optString("kind")))
            return L.t(item.optInt("season") + ". Sezon " + item.optInt("episode") + ". Bölüm", "Season " + item.optInt("season") + " · Episode " + item.optInt("episode"));
        return item.optString("title");
    }
}
