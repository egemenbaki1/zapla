package com.zapla.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kütüphane: favoriler, başlıkların okunur hale getirilmesi (dizi adı / sezon / bölüm), dizilerin sıradaki bölümü
 * (sayfa gerçekten var mı diye sitede denetlenir) ve sayfadaki afişten kapak görseli.
 * Ağ işleri ana iş parçacığında çağrılmamalı.
 */
final class Library {
    private Library() { }

    static final String UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("library", Context.MODE_PRIVATE); }

    // ------------------------------------------------------------------ başlık
    static final class Name {
        String show = "", episode = "";   // "Bir Başkadır", "2. Sezon · 1. Bölüm"
        int season, number;
    }

    private static final Pattern TITLE_EP = Pattern.compile(
            "^(.*?)[\\s\\-–:]*(\\d{1,2})\\s*\\.?\\s*sezon\\s*(\\d{1,4})\\s*\\.?\\s*b[öo]l[üu]m", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern TITLE_EP_ONLY = Pattern.compile(
            "^(.*?)[\\s\\-–:]*(\\d{1,4})\\s*\\.?\\s*b[öo]l[üu]m", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern TAIL = Pattern.compile(
            "(?iu)\\s+((full|tek parça|hd|1080p|720p|türkçe|altyazılı|altyazı|dublaj|film|dizi)\\s+)*izle\\b.*$");
    private static final Pattern NOISE = Pattern.compile(
            "(?iu)\\s*\\b(türkçe altyazılı|türkçe altyazı|türkçe dublaj|full hd|1080p|720p|tek parça|sezon finali|hd)\\b");

    /** "Bir Başkadır 2.Sezon 1.Bölüm - DiziBOX" → show "Bir Başkadır", episode "2. Sezon · 1. Bölüm". */
    static Name parse(String raw) {
        Name n = new Name();
        if (raw == null) return n;
        String t = raw.trim();
        String[] parts = t.split("\\s[|–—-]\\s");
        if (parts.length > 1 && parts[0].trim().length() >= 3) t = parts[0].trim();
        Matcher m = TITLE_EP.matcher(t);
        if (m.find()) {
            n.season = Integer.parseInt(m.group(2));
            n.number = Integer.parseInt(m.group(3));
            n.show = tidy(m.group(1));
            n.episode = L.seDot(n.season, n.number);
        } else if ((m = TITLE_EP_ONLY.matcher(t)).find() && !m.group(1).trim().isEmpty()) {
            n.number = Integer.parseInt(m.group(2));
            n.show = tidy(m.group(1));
            n.episode = L.episode(n.number);
        } else {
            n.show = tidy(t);
        }
        if (n.show.isEmpty()) n.show = t;
        return n;
    }

    private static String tidy(String s) {
        s = TAIL.matcher(s).replaceAll("");
        s = NOISE.matcher(s).replaceAll("");
        s = s.replaceAll("\\s+izle$", "").replaceAll("\\s{2,}", " ").trim();
        return s.replaceAll("[\\s\\-–:|]+$", "");
    }

    static String host(String page) {
        String h = page == null ? null : Uri.parse(page).getHost();
        return h == null ? "" : h.replaceFirst("^www\\.", "");
    }

    // ------------------------------------------------------------------ dizi anahtarı ve sıradaki bölüm
    /** Adresteki "2-sezon-1-bolum..." kalıbı: grup1 önek, 2 sezon, 3 bölüm, 4 sonek. */
    private static final Pattern URL_SE = Pattern.compile("^(.*?)(\\d{1,2})-sezon-(\\d{1,4})-bolum(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_SXE = Pattern.compile("^(.*?)s(\\d{1,2})e(\\d{1,4})(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern[] EPISODE = {
            Pattern.compile("(?i)(\\d{1,4})(?=[-_.]?(?:bolum|episode|ep)\\b)"),
            Pattern.compile("(?i)(?<=(?:bolum|episode|ep)[-_/]?)(\\d{1,4})"),
    };

    /** Aynı dizinin bölümlerini bir arada tutan anahtar (site + sezon/bölümden önceki kısım). */
    static String seriesKey(String page) {
        if (page == null) return null;
        Uri u = Uri.parse(page);
        // "/izle/73293/bir-baskadir-4-bolum..." gibi her bölümde değişen sayısal klasörler anahtara girmesin
        String path = u.getPath() == null ? "" : u.getPath().replaceAll("/\\d+(?=/)", "");
        Matcher m = URL_SE.matcher(path);
        if (m.find()) return host(page) + m.group(1);
        m = URL_SXE.matcher(path);
        if (m.find()) return host(page) + m.group(1);
        for (Pattern p : EPISODE) {
            Matcher e = p.matcher(path);
            if (e.find()) return host(page) + path.substring(0, e.start(1));
        }
        return null;
    }

    /** Sıradaki bölüm için denenecek adresler: aynı sezonun sonraki bölümü, sonra yeni sezonun ilk bölümü. */
    static List<String> nextCandidates(String page) {
        List<String> out = new ArrayList<>();
        Uri u = Uri.parse(page);
        String path = u.getPath() == null ? "" : u.getPath();
        Matcher m = URL_SE.matcher(path);
        if (m.find()) {
            int s = Integer.parseInt(m.group(2)), e = Integer.parseInt(m.group(3));
            String suffix = m.group(4).replaceAll("(?i)-sezon-finali", "").replaceAll("(?i)-final", "");
            out.add(rebuild(u, m.group(1) + s + "-sezon-" + (e + 1) + "-bolum" + suffix));
            out.add(rebuild(u, m.group(1) + (s + 1) + "-sezon-1-bolum" + suffix));
            return out;
        }
        m = URL_SXE.matcher(path);
        if (m.find()) {
            String se = m.group(2), ep = m.group(3);
            int s = Integer.parseInt(se), e = Integer.parseInt(ep);
            out.add(rebuild(u, m.group(1) + "s" + pad(s, se.length()) + "e" + pad(e + 1, ep.length()) + m.group(4)));
            out.add(rebuild(u, m.group(1) + "s" + pad(s + 1, se.length()) + "e" + pad(1, ep.length()) + m.group(4)));
            return out;
        }
        for (Pattern p : EPISODE) {
            Matcher e = p.matcher(path);
            int start = -1, end = -1;
            while (e.find()) { start = e.start(1); end = e.end(1); }
            if (start < 0) continue;
            String num = path.substring(start, end);
            out.add(rebuild(u, path.substring(0, start) + pad(Integer.parseInt(num) + 1, num.length()) + path.substring(end)));
            return out;
        }
        return out;
    }

    private static String pad(int v, int len) { return String.format(Locale.ROOT, "%0" + len + "d", v); }

    private static String rebuild(Uri u, String path) { return u.buildUpon().path(path).build().toString(); }

    /** Sayfa: indirilen HTML'in başı ve son adres. */
    static final class Page {
        String url, title, html;
        int code;
    }

    static Page fetch(String url) {
        Page p = new Page();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "text/html");
            c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9");
            p.code = c.getResponseCode();
            p.url = c.getURL().toString();
            if (p.code >= 400) return p;
            // Bazı siteler (ör. dizibox) afişi 1,7 MB'lık sayfanın en sonunda verir
            p.html = new String(readAll(c.getInputStream(), 3 << 20), StandardCharsets.UTF_8);
            Matcher t = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(p.html);
            if (t.find()) p.title = android.text.Html.fromHtml(t.group(1).trim(), 0).toString().trim();
        } catch (java.io.InterruptedIOException e) {
            p.code = e instanceof java.net.SocketTimeoutException ? -1 : -2;   // -2: the screen closed (shutdownNow)
        } catch (Exception e) {
            p.code = -1;
        } finally {
            if (c != null) c.disconnect();
        }
        return p;
    }

    /**
     * Dizinin sıradaki bölümü: {page, title} ya da null. Sonuç 12 saat önbellekte tutulur (yeni bölüm yayınlanınca
     * görünsün diye "yok" sonucu da 12 saat sonra yeniden denenir).
     */
    static JSONObject nextEpisode(Context c, String page) {
        // Dizi kataloğu varsa sıradaki bölüm oradan (adres tahmininden güvenilir)
        Catalog.Episode ce = Catalog.nextAfter(c, page);
        if (ce != null) {
            Catalog.Series cs = Catalog.get(c, seriesKey(page));
            try {
                return new JSONObject().put("page", ce.page)
                        .put("title", (cs != null && cs.name != null ? cs.name + " " : "") + ce.season + ".Sezon " + ce.number + ".Bölüm");
            } catch (Exception ignored) { }
        }
        String cacheKey = "next:" + page;
        try {
            String cached = prefs(c).getString(cacheKey, null);
            if (cached != null) {
                JSONObject o = new JSONObject(cached);
                if (System.currentTimeMillis() - o.optLong("t") < 12 * 3600_000L)
                    return o.optString("page").isEmpty() ? null : o;
            }
        } catch (Exception ignored) { }
        JSONObject result = null;
        for (String cand : nextCandidates(page)) {
            Page p = fetch(cand);
            if (p.code != 200 || p.html == null || p.url == null) continue;
            if (!String.valueOf(Uri.parse(p.url).getPath()).equals(String.valueOf(Uri.parse(cand).getPath()))) continue;   // ana sayfaya yönlendirdi
            if (p.title == null || p.title.isEmpty()) continue;
            try { result = new JSONObject().put("page", cand).put("title", p.title == null ? "" : p.title); } catch (Exception ignored) { }
            saveArtFromHtml(c, cand, p.html);
            break;
        }
        try {
            JSONObject store = result != null ? new JSONObject(result.toString()) : new JSONObject().put("page", "");
            prefs(c).edit().putString(cacheKey, store.put("t", System.currentTimeMillis()).toString()).apply();
        } catch (Exception ignored) { }
        return result;
    }

    // ------------------------------------------------------------------ favoriler
    static List<JSONObject> favorites(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("favs", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) { }
        return out;
    }

    static boolean isFavorite(Context c, String page) {
        if (page == null || page.isEmpty()) return false;
        for (JSONObject o : favorites(c)) if (page.equals(o.optString("page"))) return true;
        return false;
    }

    /** @return eklendiyse true, çıkarıldıysa false */
    static boolean toggleFavorite(Context c, String page, String title, JSONObject extras) {
        List<JSONObject> l = favorites(c);
        boolean had = l.removeIf(o -> page.equals(o.optString("page")));
        if (!had) {
            try {
                JSONObject o = new JSONObject().put("page", page).put("title", title).put("time", System.currentTimeMillis());
                if (extras != null) o.put("extras", extras);
                l.add(0, o);
            } catch (Exception ignored) { }
        }
        JSONArray a = new JSONArray();
        for (int i = 0; i < l.size() && i < 60; i++) a.put(l.get(i));
        prefs(c).edit().putString("favs", a.toString()).apply();
        return !had;
    }

    // ------------------------------------------------------------------ sonra izle (telefondan)
    static final int LATER_MAX = 40;

    /** Pages the phone saved for later ("Watch later on TV"), newest first; played ones leave the list. */
    static List<JSONObject> later(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("later", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) { }
        return out;
    }

    static synchronized void addLater(Context c, String page, String title) {
        saveLater(c, withLater(later(c), page, title, System.currentTimeMillis()));
    }

    static synchronized void removeLater(Context c, String page) {
        List<JSONObject> l = later(c);
        if (l.removeIf(o -> page.equals(o.optString("page")))) saveLater(c, l);
    }

    /** The list with {@code page} on top (a page sent twice moves up, it is not listed twice), at most {@link #LATER_MAX}. */
    static List<JSONObject> withLater(List<JSONObject> l, String page, String title, long now) {
        List<JSONObject> out = new ArrayList<>(l);
        out.removeIf(o -> page.equals(o.optString("page")));
        try { out.add(0, new JSONObject().put("page", page).put("title", title == null ? "" : title).put("time", now)); } catch (Exception ignored) { }
        while (out.size() > LATER_MAX) out.remove(out.size() - 1);
        return out;
    }

    private static void saveLater(Context c, List<JSONObject> l) {
        JSONArray a = new JSONArray();
        for (JSONObject o : l) a.put(o);
        prefs(c).edit().putString("later", a.toString()).apply();
    }

    // ------------------------------------------------------------------ kapak görselleri
    private static File artDir(Context c) {
        File d = new File(c.getFilesDir(), "art");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Dizinin tüm bölümleri aynı kapağı paylaşır. */
    private static String artKey(String page) {
        String k = seriesKey(page);
        if (k == null) k = host(page) + (Uri.parse(page).getPath() == null ? "" : Uri.parse(page).getPath());
        return Integer.toHexString(k.hashCode()) + "_" + Integer.toHexString(k.length());
    }

    static File artFile(Context c, String page) { return new File(artDir(c), artKey(page) + ".jpg"); }

    /**
     * Outcome of a poster attempt: saved; nothing to save (no picture, 4xx, unreadable); the network or the server
     * failed (worth trying again); or the work was stopped (the screen closed: nothing is recorded).
     */
    static final int ART_OK = 1, ART_NONE = 0, ART_NET = -1, ART_ABORT = -2;
    /**
     * A site whose last page failed on the network this recently gets one try, no quick retry: an offline pass (or a
     * dead site with many pages) costs no extra waits. Per site: one dead site must not stop the retry for others.
     */
    static final long ART_NET_DOWN_MS = 60_000;
    private static final java.util.Map<String, Long> artNetDown = new java.util.concurrent.ConcurrentHashMap<>();
    /** Pause before the one quick retry of a network failure. */
    static final long ART_RETRY_MS = 1500;

    /**
     * Wait after the {@code fails}-th failure in a row before the next try: 2 min, 8 min, 32 min, ~2 h, then 6 h.
     * One dropped connection (a cut stream, a busy Wi-Fi) used to cost the poster 6 hours.
     */
    /** A page answer as an outcome: no page and code -1 (no connection, cut, timed out) or 5xx/429 is the network. */
    static int artOutcome(int code, boolean havePage) {
        if (havePage) return ART_OK;
        if (code == -2) return ART_ABORT;
        return code == -1 || code >= 500 || code == 429 ? ART_NET : ART_NONE;
    }

    /**
     * Failures in a row after an attempt. A page without a poster (ART_NONE) jumps to the fourth step (128 min, then
     * 6 h): it is unlikely to grow one soon, and each look downloads the whole page.
     */
    static int failsAfter(int fails, int got) {
        if (got == ART_OK) return 0;
        return got == ART_NONE ? Math.max(fails + 1, 4) : fails + 1;
    }

    static long artWait(int fails) {
        if (fails <= 0) return 0;
        long w = 2 * 60_000L, cap = 6 * 3600_000L;
        for (int i = 1; i < fails && w < cap; i++) w *= 4;
        return Math.min(w, cap);
    }

    /**
     * Kapak dosyası yoksa sayfadan bulup indirir. Ağ hatası olursa aynı çağrıda kısa bir aradan sonra bir kez daha
     * dener; yine olmazsa bekleme art arda başarısızlıkla büyür ({@link #artWait}).
     */
    static void ensureArt(Context c, String page) {
        if (page == null || page.isEmpty()) return;
        File f = artFile(c, page);
        if (f.exists()) return;
        String key = artKey(page), failKey = "artfail3:" + key, countKey = "artfails3:" + key;
        int fails = prefs(c).getInt(countKey, 0);
        long now = System.currentTimeMillis(), since = now - prefs(c).getLong(failKey, 0);
        if (since >= 0 && since < artWait(fails)) return;   // a stamp in the future (clock was wrong) has expired
        // the network failed a moment ago (another page): one try only, so an offline pass costs no extra waits
        String site = host(page);
        Long down = artNetDown.get(site);
        int tries = down != null && now - down < ART_NET_DOWN_MS ? 1 : 2;
        int got = ART_NET;
        for (int attempt = 0; attempt < tries && got == ART_NET; attempt++) {
            if (attempt > 0) {
                try { Thread.sleep(ART_RETRY_MS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
            Page p = fetch(page);
            got = artOutcome(p.code, p.html != null);
            if (got == ART_OK) got = saveArtFromHtml(c, page, p.html);
        }
        if (BuildConfig.DEBUG) android.util.Log.d("ZaplaArt", site + " " + page.substring(page.lastIndexOf('/') + 1) + " tries=" + tries + " got=" + got);
        if (got == ART_ABORT || Thread.currentThread().isInterrupted()) return;   // stopped: record nothing
        if (got == ART_NET) artNetDown.put(site, System.currentTimeMillis()); else artNetDown.remove(site);
        if (got == ART_OK) prefs(c).edit().remove(failKey).remove(countKey).apply();
        else prefs(c).edit().putLong(failKey, System.currentTimeMillis()).putInt(countKey, failsAfter(fails, got)).apply();
    }

    /** Failure stamps of the old 6-hour rule, read by nothing now: dropped once. */
    private static volatile boolean oldArtFailsDropped;

    static void dropOldArtFails(Context c) {
        if (oldArtFailsDropped) return;
        oldArtFailsDropped = true;
        SharedPreferences.Editor ed = null;
        for (String k : prefs(c).getAll().keySet()) {
            if (!k.startsWith("artfail2:")) continue;
            if (ed == null) ed = prefs(c).edit();
            ed.remove(k);
        }
        if (ed != null) ed.apply();
    }

    private static final Pattern META_IMG = Pattern.compile(
            "(?i)<meta[^>]+(?:property|name)=[\"'](?:og:image|twitter:image)[\"'][^>]*content=[\"']([^\"']+)[\"']");
    private static final Pattern META_IMG2 = Pattern.compile(
            "(?i)<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*(?:property|name)=[\"'](?:og:image|twitter:image)[\"']");
    private static final Pattern ANY_IMG = Pattern.compile("(?i)(https?:)?//[^\"'\\s()<>]+?\\.(?:jpe?g|webp|png)");
    private static final Pattern SIZE = Pattern.compile("-(\\d{2,4})x(\\d{2,4})\\.(?:jpe?g|webp|png)$", Pattern.CASE_INSENSITIVE);

    private static int saveArtFromHtml(Context c, String page, String html) {
        File f = artFile(c, page);
        if (f.exists()) return ART_OK;
        String img = null;
        Matcher m = META_IMG.matcher(html);
        if (m.find()) img = m.group(1);
        else if ((m = META_IMG2.matcher(html)).find()) img = m.group(1);
        if (img == null) img = posterGuess(page, html);
        if (img == null) return ART_NONE;
        try { img = new URL(new URL(page), img).toString(); } catch (Exception e) { return ART_NONE; }
        return download(img, page, f);
    }

    /** og:image yoksa: dosya adı dizinin adres adını taşıyan en büyük resim (ör. afisler/bir-baskadir-200x290.jpg). */
    private static String posterGuess(String page, String html) {
        String key = seriesKey(page);
        String path = key != null ? key.substring(host(page).length()) : Uri.parse(page).getPath();
        if (path == null) return null;
        String slug = path.replaceAll("^/+|/+$", "").replaceAll(".*/", "");
        slug = slug.replaceAll("(?i)[-_]?(\\d+[-_]?)?$", "").replaceAll("(?i)-(izle|watch)$", "");
        if (slug.length() < 3) return null;
        String best = null;
        int bestArea = -1;
        Matcher m = ANY_IMG.matcher(html);
        while (m.find()) {
            String u = m.group();
            String file = u.substring(u.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            if (!file.startsWith(slug.toLowerCase(Locale.ROOT))) continue;
            Matcher s = SIZE.matcher(file);
            int area = s.find() ? Integer.parseInt(s.group(1)) * Integer.parseInt(s.group(2)) : 500 * 500;
            if (area > bestArea) { bestArea = area; best = u.startsWith("//") ? "https:" + u : u; }
        }
        return best;
    }

    private static int download(String img, String referer, File out) {
        HttpURLConnection c = null;
        byte[] data;
        try {
            java.net.URLConnection u = new URL(img).openConnection();
            if (!(u instanceof HttpURLConnection)) return ART_NONE;   // ftp:, data: … not a poster we fetch
            c = (HttpURLConnection) u;
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Referer", referer);
            int code = c.getResponseCode();
            if (code >= 400) return code >= 500 || code == 429 ? ART_NET : ART_NONE;
            data = readAll(c.getInputStream(), 6 << 20);
        } catch (java.io.InterruptedIOException e) {
            return e instanceof java.net.SocketTimeoutException ? ART_NET : ART_ABORT;
        } catch (Exception e) {
            return ART_NET;   // connection refused, cut, timed out: worth a retry
        } finally {
            if (c != null) c.disconnect();
        }
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth < 80 || o.outHeight < 80) return ART_NONE;
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= 480) o.inSampleSize *= 2;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b == null) return ART_NONE;
            File tmp = new File(out.getPath() + ".tmp");
            try (FileOutputStream fo = new FileOutputStream(tmp)) { b.compress(Bitmap.CompressFormat.JPEG, 88, fo); }
            b.recycle();
            return tmp.renameTo(out) ? ART_OK : ART_NONE;
        } catch (Exception e) {
            return ART_NONE;   // not a picture we can read or store
        }
    }

    private static byte[] readAll(InputStream in, int max) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int r;
        while ((r = in.read(buf)) > 0 && b.size() < max) b.write(buf, 0, r);
        in.close();
        return b.toByteArray();
    }

    /** Kapak (küçültülmüş) ya da null. */
    static Bitmap art(Context c, String page, int maxWidth) {
        if (page == null || page.isEmpty()) return null;
        File f = artFile(c, page);
        if (!f.exists()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= maxWidth) o.inSampleSize *= 2;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }
}
