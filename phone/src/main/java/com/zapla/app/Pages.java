package com.zapla.app;

import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sayfa geçmişleri: "Son izlenenler" (TV'ye gönderilen videoların sayfaları) ve
 * "Son ziyaret edilenler" (açılan sayfaların tam adresleri). Bir de dizi bölümlerinde sonraki bölüm tahmini.
 */
final class Pages {
    static final String WATCHED = "watched", VISITED = "visited";
    private static final int MAX = 12;

    static List<JSONObject> list(SharedPreferences p, String which) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString(which, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) { }
        return out;
    }

    /** En başa ekler; aynı adres varsa öne taşır. */
    static void add(SharedPreferences p, String which, String url, String title) {
        if (url == null || !url.startsWith("http")) return;
        List<JSONObject> items = list(p, which);
        items.removeIf(o -> url.equals(o.optString("url")));
        try {
            items.add(0, new JSONObject().put("url", url).put("title", clean(title, url)).put("time", System.currentTimeMillis()));
        } catch (Exception ignored) { }
        JSONArray a = new JSONArray();
        for (int i = 0; i < items.size() && i < MAX; i++) a.put(items.get(i));
        p.edit().putString(which, a.toString()).apply();
    }

    /** Sayfa başlığındaki site adı eklerini at ("Bölüm 5 izle | SiteAdı" → "Bölüm 5 izle"). */
    private static String clean(String title, String url) {
        if (title == null || title.trim().isEmpty()) return Uri.parse(url).getHost();
        String t = title.trim();
        String[] parts = t.split("\\s[|–—-]\\s");
        if (parts.length > 1 && parts[0].length() >= 6) t = parts[0];
        return t.length() > 90 ? t.substring(0, 88) + "…" : t;
    }

    // Bölüm numarası kalıpları (Türkçe ve İngilizce dizi siteleri)
    private static final Pattern[] EPISODE = {
            Pattern.compile("(?i)(\\d{1,4})(?=[-_.]?(?:bolum|bölüm|b%C3%B6l%C3%BCm|episode|ep)\\b)"),        // 5-bolum
            Pattern.compile("(?i)(?<=(?:bolum|bölüm|episode|ep)[-_/]?)(\\d{1,4})"),                       // bolum-5, episode5
            Pattern.compile("(?i)(?<=s\\d{1,2}[-_]?e)(\\d{1,3})"),                                       // s01e05
            Pattern.compile("(?i)(?<=\\d{1,2}x)(\\d{1,3})(?=\\D|$)"),                                    // 1x05
    };

    /** Adresteki bölüm numarasını bir artırır; bulunamazsa null. */
    static String nextEpisode(String url) {
        if (url == null) return null;
        Uri u = Uri.parse(url);
        String path = u.getEncodedPath();
        if (path == null) return null;
        for (Pattern p : EPISODE) {
            Matcher m = p.matcher(path);
            int start = -1, end = -1;
            while (m.find()) { start = m.start(1); end = m.end(1); }   // son eşleşme: bölüm numarası genelde sondadır
            if (start < 0) continue;
            String num = path.substring(start, end);
            int next = Integer.parseInt(num) + 1;
            String padded = String.format(Locale.ROOT, "%0" + num.length() + "d", next);
            String newPath = path.substring(0, start) + padded + path.substring(end);
            return u.buildUpon().encodedPath(newPath).build().toString();
        }
        return null;
    }
}
