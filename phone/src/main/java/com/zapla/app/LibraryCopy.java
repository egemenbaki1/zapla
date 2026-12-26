package com.zapla.app;

import android.app.Activity;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The TV's library (watch history, favourites, series matches, track languages) lives only on the TV, and Android
 * deletes it with the app. The phone keeps a copy of each TV it talks to; when it meets a TV whose library is empty
 * (a new TV, or Zapla reinstalled) and it holds a copy with something in it, it offers to bring it over. Restoring
 * merges entry by entry on the TV, so nothing there is overwritten.
 */
final class LibraryCopy {
    private static final String DIR = "tv-library", DECLINED = "library_restore_declined";
    private static String checked;

    private LibraryCopy() { }

    /** Watched items plus favourites in a Zapla backup. */
    static int size(JSONObject backup) {
        if (backup == null) return 0;
        JSONObject prefs = backup.optJSONObject("prefs");
        if (prefs == null) return 0;
        return listLength(prefs, "history", "items") + listLength(prefs, "library", "favs");
    }

    private static int listLength(JSONObject prefs, String file, String key) {
        JSONObject p = prefs.optJSONObject(file);
        JSONObject e = p == null ? null : p.optJSONObject(key);
        if (e == null) return 0;
        try { return new JSONArray(e.optString("v", "[]")).length(); } catch (Exception ignored) { return 0; }
    }

    /** Offer a restore only to an empty TV, from a copy that has something, and never twice to the same TV. */
    static boolean offer(int onTv, int inCopy, boolean declinedHere) {
        return onTv == 0 && inCopy > 0 && !declinedHere;
    }

    static String fileName(String tvName) {
        String s = (tvName == null ? "tv" : tvName).replaceAll("[^A-Za-z0-9_-]", "_");
        return (s.isEmpty() ? "tv" : s) + ".json";
    }

    /** Once per TV and app start: keep a copy, or offer the best copy we have. */
    static void onConnected(Activity a, Tv tv) {
        final String name = tv.name, host = tv.host;
        if (host == null || host.equals(checked)) return;
        checked = host;
        tv.get("/backup", (res, err) -> {
            if (res == null || res.optInt("zapla_backup") != 1 || Sheet.gone(a)) return;
            int onTv = size(res);
            File dir = new File(a.getFilesDir(), DIR);
            if (onTv > 0) { save(new File(dir, fileName(name)), res); return; }
            JSONObject best = null;
            int bestSize = 0;
            File[] all = dir.listFiles();
            if (all != null) for (File f : all) {
                JSONObject b = read(f);
                if (size(b) > bestSize) { best = b; bestSize = size(b); }
            }
            boolean declined = a.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(DECLINED + ":" + name, false);
            if (!offer(onTv, bestSize, declined)) return;
            final JSONObject copy = best;
            Sheet.confirm(a, L.s(R.string.library_restore_title), L.s(R.string.library_restore_msg, bestSize),
                    L.s(R.string.library_restore_ok), L.s(R.string.library_restore_no),
                    () -> tv.post("/restore", copy, (r, e) -> {
                        if (Sheet.gone(a)) return;
                        android.widget.Toast.makeText(a, r != null && r.has("merged") ? L.s(R.string.library_restored)
                                : L.s(R.string.library_restore_failed), android.widget.Toast.LENGTH_LONG).show();
                    }),
                    () -> a.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean(DECLINED + ":" + name, true).apply());
        });
    }

    private static void save(File f, JSONObject b) {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(b.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { return; }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(f);
    }

    private static JSONObject read(File f) {
        if (f.getName().endsWith(".tmp") || f.length() > (4 << 20)) return null;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0, r;
            while (off < b.length && (r = in.read(b, off, b.length - off)) > 0) off += r;
            return new JSONObject(new String(b, 0, off, StandardCharsets.UTF_8));
        } catch (Exception e) { return null; }
    }
}
