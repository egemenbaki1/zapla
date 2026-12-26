package com.zapla.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Backup and restore of what you watched: history, favourites, the series catalog, new-episode marks, player
 * settings. Moving to a new TV: put {@code zapla-backup.json} in Zapla's own folder on the TV
 * (Android/data/com.zapla.tv/files) and open Zapla; it is merged in once and renamed to .done.
 * Merging never loses what is already here: lists are joined (entries here first), other values are only added.
 */
final class Backup {
    static final String FILE = "zapla-backup.json";
    /** Preference files that hold the user's library; pairing tokens are left out on purpose (pair again). */
    private static final String[] PREFS = {"history", "library", "catalog", "newep", "player", "pc", "track_prefs", "settings"};
    /** List values merged entry by entry, with the field that identifies an entry. */
    private static final Map<String, String> LISTS = new LinkedHashMap<>();
    static {
        LISTS.put("history/items", "key");
        LISTS.put("library/favs", "page");
        LISTS.put("library/later", "page");
    }

    private Backup() { }

    static void export(Context c, File out) throws Exception {
        try (FileOutputStream o = new FileOutputStream(out)) {
            o.write(toJson(c).toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** The library as one JSON object (GET /backup: the phone keeps a copy for the next TV). */
    static JSONObject toJson(Context c) throws Exception {
        JSONObject prefs = new JSONObject();
        for (String name : PREFS) {
            JSONObject p = new JSONObject();
            for (Map.Entry<String, ?> e : c.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
                Object v = e.getValue();
                String t = v instanceof String ? "s" : v instanceof Long ? "l" : v instanceof Integer ? "i"
                        : v instanceof Boolean ? "b" : v instanceof Float ? "f" : v instanceof Set ? "set" : null;
                if (t == null) continue;
                // a poster's failure waits belong to this TV's network; the posters themselves aren't backed up
                if (e.getKey().startsWith("artfail")) continue;
                p.put(e.getKey(), new JSONObject().put("t", t).put("v", v instanceof Set ? new JSONArray((Set<?>) v) : v));
            }
            prefs.put(name, p);
        }
        return new JSONObject().put("zapla_backup", 1).put("prefs", prefs);
    }

    /** Merges a backup file left in Zapla's folder, once. Returns how many values came in (0: no file). */
    static int restorePending(Context c) {
        File dir = c.getExternalFilesDir(null);
        File f = dir == null ? null : new File(dir, FILE);
        if (f == null || !f.exists()) return 0;
        int n = 0;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0, r;
            while (off < b.length && (r = in.read(b, off, b.length - off)) > 0) off += r;
            n = restore(c, new JSONObject(new String(b, 0, off, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            android.util.Log.w("Zapla", "backup: could not read " + f, e);
        }
        //noinspection ResultOfMethodCallIgnored
        f.renameTo(new File(dir, FILE + ".done"));
        android.util.Log.i("Zapla", "backup: " + n + " values merged");
        return n;
    }

    static int restore(Context c, JSONObject backup) throws Exception {
        JSONObject prefs = backup.getJSONObject("prefs");
        int n = 0;
        for (String name : PREFS) {
            JSONObject p = prefs.optJSONObject(name);
            if (p == null) continue;
            SharedPreferences sp = c.getSharedPreferences(name, Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = sp.edit();
            for (Iterator<String> it = p.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONObject e = p.getJSONObject(k);
                String t = e.getString("t");
                String id = LISTS.get(name + "/" + k);
                if (id != null) {
                    String merged = mergeList(sp.getString(k, "[]"), e.getString("v"), id);
                    ed.putString(k, merged);
                    n++;
                    continue;
                }
                if (sp.contains(k)) continue;   // what is already here wins
                switch (t) {
                    case "s": ed.putString(k, e.getString("v")); break;
                    case "l": ed.putLong(k, e.getLong("v")); break;
                    case "i": ed.putInt(k, e.getInt("v")); break;
                    case "b": ed.putBoolean(k, e.getBoolean("v")); break;
                    case "f": ed.putFloat(k, (float) e.getDouble("v")); break;
                    case "set": {
                        JSONArray a = e.getJSONArray("v");
                        Set<String> s = new HashSet<>();
                        for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                        ed.putStringSet(k, s);
                        break;
                    }
                    default: continue;
                }
                n++;
            }
            ed.commit();
        }
        return n;
    }

    /** This TV's entries first, then the backup's entries this TV does not have yet. */
    private static String mergeList(String here, String incoming, String id) throws Exception {
        JSONArray a = new JSONArray(here), b = new JSONArray(incoming), out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (JSONArray src : new JSONArray[]{a, b})
            for (int i = 0; i < src.length(); i++) {
                JSONObject o = src.optJSONObject(i);
                if (o == null) continue;
                String k = o.optString(id, o.optString("title"));
                if (seen.add(k)) out.put(o);
            }
        return out.toString();
    }
}
