package com.zapla.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dizi kataloğu: izlenen bir bölümden dizinin kendisini tanır, sitedeki dizi sayfasını ve sezon sayfalarını
 * okuyup tüm sezon ve bölümlerin adreslerini çıkarır, bir "dizi kaydı" olarak saklar (24 saatte bir yenilenir).
 * Dizi sayfası bulunamazsa bölüm adresleri sırayla denenerek (sayfa var mı) liste çıkarılır.
 * Ağ işleri ana iş parçacığında çağrılmamalı.
 */
final class Catalog {
    private Catalog() { }

    /** Kayıt biçimi/ayrıştırma değişince artırılır: eski kayıtlar hemen yeniden çıkarılır. */
    private static final int VERSION = 2;

    /** Bölüm listeleri bazı sitelerde (ör. dizibox) yalnızca masaüstü görünümünde var. */
    private static final String DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0 Safari/537.36";

    static final class Episode {
        int season, number;
        String page;
        boolean finale;

        String label() { return season + ". Sezon " + number + ". Bölüm"; }
        String code() { return season + "x" + number; }
    }

    static final class Series {
        String key, name, site, page, description;
        final TreeMap<Integer, List<Episode>> seasons = new TreeMap<>();
        long updated;
        int version;

        List<Episode> all() {
            List<Episode> out = new ArrayList<>();
            for (List<Episode> l : seasons.values()) out.addAll(l);
            return out;
        }

        int count() { return all().size(); }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("catalog", Context.MODE_PRIVATE); }

    // ------------------------------------------------------------------ saklama
    static Series get(Context c, String key) {
        if (key == null) return null;
        String s = prefs(c).getString("s:" + key, null);
        return s == null ? null : fromJson(s);
    }

    static List<Series> all(Context c) {
        List<Series> out = new ArrayList<>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (!e.getKey().startsWith("s:") || !(e.getValue() instanceof String)) continue;
            Series s = fromJson((String) e.getValue());
            if (s != null && s.count() > 0) out.add(s);
        }
        return out;
    }

    /** Test kayıtlarından oluşan kataloğu siler. */
    static void drop(Context c, String keyPart) {
        SharedPreferences.Editor ed = prefs(c).edit();
        for (String k : prefs(c).getAll().keySet()) if (k.contains(keyPart)) ed.remove(k);
        ed.apply();
    }

    private static void put(Context c, Series s) {
        prefs(c).edit().putString("s:" + s.key, toJson(s)).apply();
    }

    private static String toJson(Series s) {
        try {
            JSONObject o = new JSONObject().put("key", s.key).put("name", s.name).put("site", s.site)
                    .put("page", s.page == null ? "" : s.page).put("desc", s.description == null ? "" : s.description)
                    .put("updated", s.updated).put("v", VERSION);
            JSONArray eps = new JSONArray();
            for (Episode e : s.all())
                eps.put(new JSONObject().put("s", e.season).put("e", e.number).put("p", e.page).put("f", e.finale));
            return o.put("eps", eps).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private static Series fromJson(String json) {
        try {
            JSONObject o = new JSONObject(json);
            Series s = new Series();
            s.key = o.optString("key");
            s.name = o.optString("name");
            s.site = o.optString("site");
            s.page = o.optString("page");
            s.description = o.optString("desc");
            s.updated = o.optLong("updated");
            s.version = o.optInt("v");
            JSONArray a = o.optJSONArray("eps");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                Episode e = new Episode();
                e.season = x.optInt("s");
                e.number = x.optInt("e");
                e.page = x.optString("p");
                e.finale = x.optBoolean("f");
                s.seasons.computeIfAbsent(e.season, k -> new ArrayList<>()).add(e);
            }
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ bölüm adresinden sezon/bölüm
    private static final Pattern URL_SE = Pattern.compile("(\\d{1,2})[-_.]sezon[-_.](\\d{1,4})[-_.]?bolum", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_SXE = Pattern.compile("(?<![a-z0-9])s(\\d{1,2})[-_.]?e(\\d{1,4})(?!\\d)", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_EP = Pattern.compile("(?<![0-9])(\\d{1,4})[-_.]?(?:bolum|episode)", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_EP2 = Pattern.compile("(?:bolum|episode)[-_.]?(\\d{1,4})(?![0-9])", Pattern.CASE_INSENSITIVE);

    /** {sezon, bölüm} ya da null. */
    static int[] episodeOf(String url) {
        String path = Uri.parse(url).getPath();
        if (path == null) return null;
        Matcher m = URL_SE.matcher(path);
        if (m.find()) return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
        m = URL_SXE.matcher(path);
        if (m.find()) return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
        m = URL_EP.matcher(path);
        if (m.find()) return new int[]{1, Integer.parseInt(m.group(1))};
        m = URL_EP2.matcher(path);
        if (m.find()) return new int[]{1, Integer.parseInt(m.group(1))};
        return null;
    }

    /** Dizinin adresteki adı ("bir-baskadir"). */
    static String slug(String page) {
        String key = Library.seriesKey(page);
        if (key == null) return null;
        String path = key.substring(Library.host(page).length());
        String last = path.replaceAll("/+$", "");
        last = last.substring(last.lastIndexOf('/') + 1);
        last = last.replaceAll("[-_.]+$", "");
        return last.length() >= 3 ? last.toLowerCase(Locale.ROOT) : null;
    }

    /** Aynı bölümü farklı alan adlarında da tanımak için yalnızca yol karşılaştırılır. */
    static String pathOf(String url) {
        String p = url == null ? null : Uri.parse(url).getPath();
        return p == null ? "" : p.replaceAll("/+$", "").toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ katalog oluşturma
    /** Kayıt yoksa ya da eskiyse (24 sa) siteden yeniden çıkarır. Dizi değilse null. */
    static Series ensure(Context c, String episodePage, String episodeTitle) {
        String key = Library.seriesKey(episodePage);
        if (key == null) return null;
        Series old = get(c, key);
        if (old != null && old.version >= VERSION && System.currentTimeMillis() - old.updated < 24 * 3600_000L) return old;
        Series s = build(episodePage, episodeTitle);
        if (s == null || s.count() == 0) return old;
        s.key = key;
        if (old != null && (s.name == null || s.name.isEmpty())) s.name = old.name;
        put(c, s);
        return s;
    }

    /** Tazeliğe bakmadan yeniden tarar (yeni bölüm denetimi). Ağ işi. */
    static Series refresh(Context c, String episodePage, String episodeTitle) {
        String key = Library.seriesKey(episodePage);
        if (key == null) return null;
        Series old = get(c, key);
        Series s = build(episodePage, episodeTitle);
        if (s == null || s.count() == 0) return null;
        s.key = key;
        if (old != null && (s.name == null || s.name.isEmpty())) s.name = old.name;
        if (old != null && s.count() < old.count()) return null;   // eksik tarama: eskisini koru
        put(c, s);
        return s;
    }

    private static Series build(String episodePage, String episodeTitle) {
        String slug = slug(episodePage);
        if (slug == null) return null;
        Series s = new Series();
        s.site = Library.host(episodePage);
        s.name = Library.parse(episodeTitle).show;
        s.updated = System.currentTimeMillis();
        Map<String, Episode> byCode = new LinkedHashMap<>();

        String html = get(episodePage);
        if (html != null) {
            collect(episodePage, html, slug, byCode);
            s.page = seriesPage(episodePage, html, slug);
        }
        if (s.page != null) {
            String sh = get(s.page);
            if (sh != null) {
                collect(s.page, sh, slug, byCode);
                s.description = description(sh);
                String title = titleOf(sh);
                if (title != null && !title.isEmpty() && (s.name == null || s.name.isEmpty())) s.name = Library.parse(title).show;
                int n = 0;
                for (String season : seasonPages(s.page, sh, slug)) {
                    if (++n > 25) break;
                    String h = get(season);
                    if (h != null) collect(season, h, slug, byCode);
                }
            }
        }
        if (byCode.size() < 2) probe(episodePage, byCode);   // dizi sayfası yok: adresleri sırayla dene

        for (Episode e : byCode.values()) s.seasons.computeIfAbsent(e.season, k -> new ArrayList<>()).add(e);
        for (List<Episode> l : s.seasons.values()) l.sort((a, b) -> a.number - b.number);
        return s;
    }

    private static final Pattern HREF = Pattern.compile("href\\s*=\\s*[\"']([^\"'#]+)[\"']", Pattern.CASE_INSENSITIVE);

    private static List<String> links(String base, String html) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = HREF.matcher(html);
        while (m.find()) {
            try { out.add(new URL(new URL(base), m.group(1).replace("&amp;", "&")).toString()); } catch (Exception ignored) { }
        }
        return new ArrayList<>(out);
    }

    /** Sayfadaki bu diziye ait bölüm bağlantıları (aynı bölümün HD1/HD2 kopyalarından ilki alınır). */
    private static void collect(String base, String html, String slug, Map<String, Episode> into) {
        String site = AdBlock.site(Uri.parse(base).getHost());
        for (String l : links(base, html)) {
            if (!AdBlock.site(Uri.parse(l).getHost()).equals(site)) continue;
            String path = pathOf(l);
            if (!path.contains(slug) || !(path.contains("bolum") || path.contains("episode"))) continue;
            if (path.contains("/diziler/") || path.contains("/dizi/") || path.contains("comment")) continue;
            int[] se = episodeOf(l);
            if (se == null || se[1] == 0) continue;
            String code = se[0] + "x" + se[1];
            if (into.containsKey(code)) continue;
            Episode e = new Episode();
            e.season = se[0];
            e.number = se[1];
            e.page = l;
            e.finale = path.contains("final");
            into.put(code, e);
        }
    }

    /** Bölüm sayfasından dizinin ana sayfası. */
    private static String seriesPage(String base, String html, String slug) {
        String best = null;
        int bestScore = Integer.MIN_VALUE;
        String site = AdBlock.site(Uri.parse(base).getHost());
        for (String l : links(base, html)) {
            if (!AdBlock.site(Uri.parse(l).getHost()).equals(site)) continue;
            String path = pathOf(l);
            if (!path.contains(slug) || path.equals(pathOf(base)) || path.contains("comment") || path.contains("feed")) continue;
            boolean listing = path.contains("/diziler/") || path.contains("/dizi/") || path.contains("/series/") || path.contains("/tv/");
            if (!listing && (path.contains("bolum") || path.contains("episode") || path.contains("sezon"))) continue;
            int score = (listing ? 100 : 0) - path.length() / 4 - (path.contains("sezon") ? 50 : 0);
            if (score > bestScore) { bestScore = score; best = l; }
        }
        return best;
    }

    /** Dizi sayfasındaki sezon sayfaları ("/dizi/bir-baskadir/2-sezon-bir-baskadir/"). */
    private static List<String> seasonPages(String base, String html, String slug) {
        List<String> out = new ArrayList<>();
        String site = AdBlock.site(Uri.parse(base).getHost());
        for (String l : links(base, html)) {
            if (!AdBlock.site(Uri.parse(l).getHost()).equals(site)) continue;
            String path = pathOf(l);
            if (!path.contains(slug) || !path.contains("sezon") || path.contains("bolum") || path.contains("comment")) continue;
            if (!out.contains(l) && !pathOf(l).equals(pathOf(base))) out.add(l);
        }
        return out;
    }

    /** Dizi sayfası yoksa: adres kalıbıyla 1. bölümden başlayıp sayfası olmayana kadar dener (en çok 15 sezon × 40 bölüm). */
    private static void probe(String episodePage, Map<String, Episode> into) {
        int[] here = episodeOf(episodePage);
        if (here == null) return;
        String path = Uri.parse(episodePage).getPath();
        Matcher m = URL_SE.matcher(path);
        boolean seasonal = m.find();
        int seasonMisses = 0;
        for (int s = 1; s <= (seasonal ? 15 : 1) && seasonMisses < 1; s++) {
            int misses = 0, found = 0;
            for (int e = 1; e <= 40 && misses < 2; e++) {
                String cand = seasonal ? rebuild(episodePage, m, s, e) : withEpisode(episodePage, e);
                if (cand == null) return;
                if (s == here[0] && e == here[1]) cand = episodePage;
                if (exists(cand)) {
                    Episode ep = new Episode();
                    ep.season = s; ep.number = e; ep.page = cand;
                    into.putIfAbsent(s + "x" + e, ep);
                    found++; misses = 0;
                } else misses++;
            }
            if (found == 0) seasonMisses++;
        }
    }

    private static String rebuild(String page, Matcher m, int s, int e) {
        Uri u = Uri.parse(page);
        String path = u.getPath();
        String np = path.substring(0, m.start(1)) + s + path.substring(m.end(1), m.start(2)) + e + path.substring(m.end(2));
        np = np.replaceAll("(?i)-sezon-finali", "");
        return u.buildUpon().path(np).build().toString();
    }

    private static String withEpisode(String page, int e) {
        Uri u = Uri.parse(page);
        String path = u.getPath();
        Matcher m = URL_EP.matcher(path);
        if (!m.find()) return null;
        return u.buildUpon().path(path.substring(0, m.start(1)) + e + path.substring(m.end(1))).build().toString();
    }

    private static boolean exists(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("User-Agent", DESKTOP);
            c.setRequestProperty("Accept", "text/html");
            int code = c.getResponseCode();
            return code == 200 && pathOf(c.getURL().toString()).equals(pathOf(url));
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", DESKTOP);
            c.setRequestProperty("Accept", "text/html");
            c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9");
            if (c.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            java.io.InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0 && b.size() < (3 << 20)) b.write(buf, 0, r);
            in.close();
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String titleOf(String html) {
        Matcher t = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        return t.find() ? android.text.Html.fromHtml(t.group(1).trim(), 0).toString().trim() : null;
    }

    /** Dizinin konusu: og:description / description; site reklam cümleleri ("izle", "1080p") atılır. */
    private static String description(String html) {
        // Yorumlar özet sanılmasın: yorum bölümünden sonrası taranmaz
        int cut = html.length();
        for (String mark : new String[]{"id=\"comments\"", "comment-list", "id=\"respond\"", "class=\"comments"}) {
            int i = html.indexOf(mark);
            if (i > 0) cut = Math.min(cut, i);
        }
        html = html.substring(0, cut);
        String d = null;
        // Önce özet/konu kutusu (ör. dizibox "tv-story")
        Matcher box = Pattern.compile("(?is)<(div|p|section)[^>]*(?:class|id)=[\"'][^\"']*(story|summary|synopsis|ozet|konu|plot|description)[^\"']*[\"'][^>]*>(.{40,3000}?)</\\1>").matcher(html);
        while (box.find()) {
            String x = android.text.Html.fromHtml(box.group(3), 0).toString().replaceAll("\\s+", " ").trim();
            if (x.length() >= 40 && !x.toLowerCase(new Locale("tr")).matches(".*(izle|1080p|full hd).*")) { return x; }
        }
        Matcher m = Pattern.compile("(?i)<meta[^>]+(?:property|name)=[\"'](?:og:description|description)[\"'][^>]*content=[\"']([^\"']{20,})[\"']").matcher(html);
        while (m.find()) {
            String x = android.text.Html.fromHtml(m.group(1), 0).toString().trim();
            if (x.toLowerCase(new Locale("tr")).matches(".*(izle|1080p|full hd).*") && x.length() < 160) continue;
            d = x;
            break;
        }
        if (d == null) {
            // dizi sayfasındaki konu paragrafı (en uzun düz metin paragrafı)
            Matcher p = Pattern.compile("(?is)<p[^>]*>([^<]{120,900})</p>").matcher(html);
            int best = 0;
            while (p.find()) {
                String x = android.text.Html.fromHtml(p.group(1), 0).toString().trim();
                if (x.length() > best && !x.toLowerCase(new Locale("tr")).contains("izle")) { best = x.length(); d = x; }
            }
        }
        return d;
    }

    // ------------------------------------------------------------------ izleme durumu
    static final class Progress {
        final Map<String, JSONObject> byPath = new HashMap<>();   // bölüm yolu → geçmiş kaydı (en yenisi)
        JSONObject latest;                                         // bu dizinin en son izlenen kaydı

        boolean watched(Episode e) {
            JSONObject h = byPath.get(pathOf(e.page));
            if (h == null) return false;
            long d = h.optLong("dur"), p = h.optLong("pos");
            return h.optBoolean("done") || (d > 0 && p > d * 0.9);
        }

        float fraction(Episode e) {
            JSONObject h = byPath.get(pathOf(e.page));
            if (h == null || h.optBoolean("done")) return 0f;
            long d = h.optLong("dur"), p = h.optLong("pos");
            return d > 0 ? Math.min(1f, p / (float) d) : 0f;
        }
    }

    static Progress progress(Context c, Series s) {
        Progress pr = new Progress();
        Set<String> paths = new java.util.HashSet<>();
        for (Episode e : s.all()) paths.add(pathOf(e.page));
        for (JSONObject h : History.list(c)) {   // en yeniden eskiye
            JSONObject ex = h.optJSONObject("extras");
            String page = ex == null ? "" : ex.optString("page");
            String path = pathOf(page);
            boolean mine = paths.contains(path) || s.key.equals(Library.seriesKey(page));
            if (!mine) continue;
            if (pr.latest == null) pr.latest = h;
            if (!pr.byPath.containsKey(path)) pr.byPath.put(path, h);
        }
        return pr;
    }

    /** Netflix'teki "Devam et": yarım kalan son bölüm; bittiyse sıradaki; hiç izlenmediyse ilk bölüm. */
    static Episode resumeTarget(Series s, Progress pr) {
        List<Episode> all = s.all();
        if (all.isEmpty()) return null;
        boolean allSeen = true;
        for (Episode e : all) if (!pr.watched(e)) { allSeen = false; break; }
        if (allSeen) return null;   // dizi bitti: "sıradaki" yok
        if (pr.latest == null) return all.get(0);
        JSONObject ex = pr.latest.optJSONObject("extras");
        String path = pathOf(ex == null ? "" : ex.optString("page"));
        for (int i = 0; i < all.size(); i++) {
            if (!pathOf(all.get(i).page).equals(path)) continue;
            return pr.watched(all.get(i)) ? (i + 1 < all.size() ? all.get(i + 1) : null) : all.get(i);
        }
        for (Episode e : all) if (!pr.watched(e)) return e;
        return null;
    }

    /** Katalogdaki sıradaki bölüm (adres tahmini yerine). */
    static Episode nextAfter(Context c, String page) {
        Series s = get(c, Library.seriesKey(page));
        if (s == null) return null;
        List<Episode> all = s.all();
        String path = pathOf(page);
        int[] se = episodeOf(page);
        for (int i = 0; i < all.size(); i++) {
            Episode e = all.get(i);
            boolean same = pathOf(e.page).equals(path) || (se != null && e.season == se[0] && e.number == se[1]);
            if (same) return i + 1 < all.size() ? all.get(i + 1) : null;
        }
        return null;
    }
}
