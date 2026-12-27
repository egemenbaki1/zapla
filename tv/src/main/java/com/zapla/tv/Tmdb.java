package com.zapla.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Genre, poster and summary from TMDB (themoviedb.org) for catalog shows. Zapla's own key is built in
 * (BuildConfig.TMDB_KEY, never committed); a user may enter their own instead, or turn TMDB off. Only the
 * show name and year are sent.
 * This product uses the TMDB API but is not endorsed or certified by TMDB.
 */
final class Tmdb {
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final String API_DEFAULT = "https://api.themoviedb.org/3/";
    /** QA builds may point at a local stand-in (prefs "api"); release builds always talk to TMDB. */
    private static volatile String API = API_DEFAULT;

    static void useTestApi(Context c) {
        if (!BuildConfig.DEBUG) return;
        String a = prefs(c).getString("api", "");
        API = a.startsWith("http") ? a : API_DEFAULT;
    }
    private static final String IMG = "https://image.tmdb.org/t/p/w342";
    /** Runs on the main thread when new metadata arrived (the catalog screen refreshes). */
    static volatile Runnable onChange;

    private Tmdb() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("tmdb", Context.MODE_PRIVATE); }

    /** The user's own key if they entered one, else Zapla's built-in key (empty in builds without one). */
    static String key(Context c) {
        useTestApi(c);
        String own = ownKey(c);
        return own.isEmpty() ? BuildConfig.TMDB_KEY : own;
    }

    static String ownKey(Context c) { return prefs(c).getString("key", ""); }

    static boolean builtIn() { return !BuildConfig.TMDB_KEY.isEmpty(); }

    /** On unless the user turned it off, and there is a key to use. */
    static boolean enabled(Context c) { return !prefs(c).getBoolean("off", false) && !key(c).isEmpty(); }

    /** Turns posters and summaries on or off; turning on looks up every show that has no metadata yet. */
    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("off", !on).apply();
        if (on) lookupAll(c);
    }

    /** Saves the user's own key (empty goes back to the built-in one) and looks shows up again. */
    static void setKey(Context c, String key) {
        String k = key == null ? "" : key.trim();
        prefs(c).edit().putString("key", k).remove("genres_tv").remove("genres_movie").apply();
        if (enabled(c)) lookupAll(c);
    }

    private static void lookupAll(Context c) {
        for (JSONObject o : Index.all(c)) lookupLater(c, o.optString("kind"), o.optString("show"), o.optInt("year"));
    }

    /** Checks a key with one request. Call off the main thread. */
    static boolean test(String key) {
        try { return get(API + "configuration?api_key=" + enc(key)) != null; } catch (Exception e) { return false; }
    }

    private static String metaKey(String kind, String show, int year) {
        return "m:" + TitleParser.showKey(kind, show) + (TitleParser.FILM.equals(kind) && year > 0 ? "|" + year : "");
    }

    /** Cached metadata ({genres:[..], poster, overview, year}) or null. */
    static JSONObject meta(Context c, String kind, String show, int year) {
        String s = prefs(c).getString(metaKey(kind, show, year), null);
        if (s == null || s.isEmpty()) return null;
        try { return new JSONObject(s); } catch (Exception e) { return null; }
    }

    /** TMDB was asked and found nothing for this name (stored as an empty answer). */
    static boolean unmatched(Context c, String kind, String show, int year) {
        return enabled(c) && "".equals(prefs(c).getString(metaKey(kind, show, year), null));
    }

    static void lookupLater(Context c, String kind, String show, int year) {
        if (TitleParser.OTHER.equals(kind) || show == null || show.trim().isEmpty() || !enabled(c)) return;
        Context app = c.getApplicationContext();
        String mk = metaKey(kind, show, year);
        if (prefs(app).contains(mk)) return;   // found before, or known to have no match
        io.execute(() -> {
            if (prefs(app).contains(mk)) return;
            try {
                JSONObject m = lookup(app, kind, show, year);
                prefs(app).edit().putString(mk, m == null ? "" : m.toString()).apply();
                Runnable r = onChange;
                if (m != null && r != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
            } catch (Exception e) {
                android.util.Log.w("Zapla", "tmdb lookup", e);   // network trouble: try again next time
            }
        });
    }

    private static JSONObject lookup(Context c, String kind, String show, int year) throws Exception {
        List<JSONObject> all = candidates(c, kind, show, year, 1);
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * "Fix the match": TMDB's first answers for a name, each in the stored metadata form plus "name". Off the main
     * thread. Empty when TMDB is off, unreachable or finds nothing.
     */
    static List<JSONObject> candidates(Context c, String kind, String show, int year, int max) throws Exception {
        boolean tv = TitleParser.SERIES.equals(kind);
        String lang = "tr".equals(L.t("tr", "en")) ? "tr-TR" : "en-US";
        String q = API + "search/" + (tv ? "tv" : "movie") + "?api_key=" + enc(key(c)) + "&language=" + lang + "&query=" + enc(show)
                + (!tv && year > 0 ? "&year=" + year : "");
        JSONObject r = get(q);
        return parse(r, tv, r == null ? null : genres(c, tv, lang), max);
    }

    /** A search answer → up to {@code max} entries in the stored form. Pure, for tests. */
    static List<JSONObject> parse(JSONObject r, boolean tv, JSONObject genres, int max) throws Exception {
        List<JSONObject> list = new java.util.ArrayList<>();
        JSONArray res = r == null ? null : r.optJSONArray("results");
        if (res == null) return list;
        for (int i = 0; i < res.length() && list.size() < max; i++) {
            JSONObject hit = res.optJSONObject(i);
            if (hit != null && hit.optInt("id") > 0) list.add(entry(hit, tv, genres));
        }
        return list;
    }

    private static JSONObject entry(JSONObject hit, boolean tv, JSONObject genres) throws Exception {
        JSONObject out = new JSONObject();
        out.put("name", hit.optString(tv ? "name" : "title", hit.optString("original_name", hit.optString("original_title", ""))));
        JSONArray names = new JSONArray();
        JSONArray ids = hit.optJSONArray("genre_ids");
        if (ids != null && genres != null) for (int i = 0; i < ids.length(); i++) {
            String n = genres.optString(String.valueOf(ids.optInt(i)), "");
            if (!n.isEmpty()) names.put(n);
        }
        out.put("genres", names);
        String poster = hit.optString("poster_path", "");
        if (!poster.isEmpty() && !"null".equals(poster)) out.put("poster", IMG + poster);
        out.put("overview", hit.optString("overview", ""));
        String date = hit.optString(tv ? "first_air_date" : "release_date", "");
        if (date.length() >= 4) out.put("year", Integer.parseInt(date.substring(0, 4)));
        out.put("tmdb", hit.optInt("id"));
        return out;
    }

    /** The user's choice for a whole show (every episode shares it); {@code pick} null = "no match". */
    static void choose(Context c, String kind, String show, int year, JSONObject pick) {
        // "None of these" is the viewer's answer, not TMDB's: kept apart from an empty answer, so it leaves the
        // "Waiting for a match" rail and is never looked up again
        String v = "{\"manual\":true,\"none\":true}";
        if (pick != null) {
            try { v = new JSONObject(pick.toString()).put("manual", true).toString(); } catch (Exception ignored) { }
        }
        prefs(c).edit().putString(metaKey(kind, show, year), v).apply();
        Runnable r = onChange;
        if (r != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
    }

    /** "Name (2019)" for the match line, or null when there is no match. */
    static String label(JSONObject m) {
        if (m == null) return null;
        String n = m.optString("name", "");
        if (n.isEmpty()) return null;
        int y = m.optInt("year");
        return y > 0 ? n + " (" + y + ")" : n;
    }

    /**
     * Where a show can be watched legally in the viewer's country (subscription services first, else rent or buy), from
     * TMDB's watch-provider data (JustWatch). Cached for a week; {@code to} runs on the main thread, only with a result.
     */
    static void whereLater(Context c, String kind, String show, int year, java.util.function.Consumer<String> to) {
        JSONObject m = meta(c, kind, show, year);
        int id = m == null ? 0 : m.optInt("tmdb");
        if (id <= 0 || !enabled(c)) return;
        boolean tv = TitleParser.SERIES.equals(kind);
        String region = java.util.Locale.getDefault().getCountry();
        if (region.isEmpty() || "tr".equals(L.t("tr", "en"))) region = "TR";
        final String rg = region, wk = "w:" + (tv ? "tv" : "movie") + ":" + id + ":" + region;
        Context app = c.getApplicationContext();
        String cached = prefs(app).getString(wk, null);
        long at = prefs(app).getLong(wk + ":at", 0);
        if (cached != null && System.currentTimeMillis() - at < 7 * 86_400_000L) { if (!cached.isEmpty()) to.accept(cached); return; }
        io.execute(() -> {
            try {
                JSONObject r = get(API + (tv ? "tv/" : "movie/") + id + "/watch/providers?api_key=" + enc(key(app)));
                JSONObject here = r == null || r.optJSONObject("results") == null ? null : r.optJSONObject("results").optJSONObject(rg);
                String line = where(here);
                prefs(app).edit().putString(wk, line).putLong(wk + ":at", System.currentTimeMillis()).apply();
                if (!line.isEmpty()) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> to.accept(line));
            } catch (Exception e) { android.util.Log.w("Zapla", "tmdb where", e); }
        });
    }

    /** "Netflix · Disney Plus" from one region's providers: streaming first, else free, else rent or buy. Pure, for tests. */
    static String where(JSONObject region) {
        if (region == null) return "";
        for (String kind : new String[]{"flatrate", "free", "ads", "rent", "buy"}) {
            JSONArray a = region.optJSONArray(kind);
            if (a == null || a.length() == 0) continue;
            java.util.List<String> names = new java.util.ArrayList<>();
            for (int i = 0; i < a.length() && names.size() < 4; i++) {
                String n = a.optJSONObject(i) == null ? "" : a.optJSONObject(i).optString("provider_name");
                if (!n.isEmpty() && !names.contains(n)) names.add(n);
            }
            if (names.isEmpty()) continue;
            String how = "rent".equals(kind) || "buy".equals(kind) ? L.t("  (kirala / satın al)", "  (rent / buy)") : "";
            return android.text.TextUtils.join("  ·  ", names) + how;
        }
        return "";
    }

    /** Genre id → name, fetched once per language. */
    private static JSONObject genres(Context c, boolean tv, String lang) throws Exception {
        String pk = tv ? "genres_tv" : "genres_movie";
        String s = prefs(c).getString(pk, null);
        if (s != null) return new JSONObject(s);
        JSONObject r = get(API + "genre/" + (tv ? "tv" : "movie") + "/list?api_key=" + enc(key(c)) + "&language=" + lang);
        JSONArray a = r == null ? null : r.optJSONArray("genres");
        if (a == null) return null;
        JSONObject m = new JSONObject();
        for (int i = 0; i < a.length(); i++) m.put(String.valueOf(a.getJSONObject(i).optInt("id")), a.getJSONObject(i).optString("name"));
        prefs(c).edit().putString(pk, m.toString()).apply();
        return m;
    }

    /** Poster image, cached on disk. Call off the main thread. */
    static Bitmap poster(Context c, String url) {
        if (url == null || !url.startsWith(IMG)) return null;
        File dir = new File(c.getCacheDir(), "posters");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, Integer.toHexString(url.hashCode()) + ".jpg");
        if (!f.exists()) {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(8000);
                h.setReadTimeout(15000);
                try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                } finally { h.disconnect(); }
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                return null;
            }
        }
        return BitmapFactory.decodeFile(f.getPath());
    }

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(12000);
        try {
            if (h.getResponseCode() != 200) return null;
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                return new JSONObject(out.toString("UTF-8"));
            }
        } finally { h.disconnect(); }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return ""; }
    }
}
