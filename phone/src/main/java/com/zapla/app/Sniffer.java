package com.zapla.app;

import android.net.Uri;
import android.webkit.CookieManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Sayfanın arka planda yüklediği video akışlarını yakalar. */
final class Sniffer {
    static final class Video {
        final String url, type;
        final Map<String, String> headers;
        final long time = System.currentTimeMillis();

        Video(String url, String type, Map<String, String> headers) {
            this.url = url;
            this.type = type;
            this.headers = headers;
        }

        /** HLS listesinin içeriğine bakılarak doldurulur: "master" (ana liste), "media" (tek kalite), "audio", "" (bilinmiyor). */
        volatile String kind = "";
        volatile String detail = "";
        volatile boolean sibling;      // sayfa yüklemedi; aynı filmin diğer kalitesi/dili olarak bulundu
        volatile double seconds = 0;   // süre (HLS listesinden)
        volatile long bytes = 0;       // boyut (dosyalar için)

        boolean likelyAd() {
            return (seconds > 0 && seconds < 180) || (bytes > 0 && bytes < 25L * 1024 * 1024);
        }

        static String duration(double s) {
            int m = (int) Math.round(s / 60);
            if (s < 90) return L.s(R.string.dur_sec, (int) Math.round(s));
            return m >= 60 ? L.s(R.string.dur_hmin, m / 60, m % 60) : L.s(R.string.dur_min, m);
        }

        String label() {
            Uri u = Uri.parse(url);
            String path = u.getLastPathSegment();
            if (path == null) path = "";
            if (path.length() > 34) path = path.substring(0, 31) + "…";
            String k;
            if (type.equals("hls")) {
                k = kind.equals("master") ? L.s(R.string.src_master) : kind.equals("media") ? L.s(R.string.src_single)
                        : kind.equals("audio") ? L.s(R.string.src_audio_only) : L.s(R.string.src_hls);
            } else k = type.equals("dash") ? L.s(R.string.src_dash) : L.s(R.string.src_file, type.toUpperCase(Locale.ROOT));
            String size = seconds > 0 ? " · " + duration(seconds) : bytes > 0 ? " · " + (bytes / (1024 * 1024)) + " MB" : "";
            String ad = likelyAd() ? L.s(R.string.src_likely_ad) : "";
            return k + (detail.isEmpty() ? "" : " · " + detail) + size + ad + "\n" + u.getHost() + (path.isEmpty() ? "" : " · " + path);
        }

        int score() {
            String l = url.toLowerCase(Locale.ROOT);
            int s = type.equals("hls") ? 300 : type.equals("dash") ? 200 : 100;
            if (likelyAd()) s -= 600;                                   // kısa klipler: reklam / fragman
            if (seconds > 0) s += (int) Math.min(seconds / 60, 180);     // uzun olan asıl film
            if (bytes > 0) s += (int) Math.min(bytes / (50L * 1024 * 1024), 120);
            if (kind.equals("master")) s += 400;          // ana liste: ses ve tüm kaliteler burada
            if (kind.equals("audio")) s -= 400;
            if (l.contains("master") || l.contains("playlist") || l.contains("index")) s += 50;
            if (l.contains("preview") || l.contains("thumb") || l.contains("trailer") || l.contains("fragman")) s -= 150;
            return s;
        }
    }

    interface OnChange { void changed(); }

    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newFixedThreadPool(2);
    private OnChange onChange;

    void setOnChange(OnChange c) { onChange = c; }

    /** Listeyi telefondan bir kez indirip türünü anlar (küçük bir metin dosyası). */
    private void classify(Video v) {
        io.execute(() -> {
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(v.url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                for (Map.Entry<String, String> e : v.headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
                java.io.InputStream in = c.getInputStream();
                byte[] buf = new byte[65536];
                int n = 0, r;
                while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                in.close();
                String t = new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8);
                classifyText(v, t, n >= buf.length, true);
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            OnChange cb = onChange;
            if (cb != null) cb.changed();
        });
    }

    /** Ana listedeki en yüksek dikey çözünürlük (RESOLUTION=WxH içindeki H); yoksa 0. */
    static int maxResolution(String t) {
        java.util.regex.Matcher m = Pattern.compile("RESOLUTION=\\d+x(\\d{1,5})").matcher(t);
        int best = 0;
        while (m.find()) best = Math.max(best, Integer.parseInt(m.group(1)));
        return best;
    }

    /** Liste metninden türü (ana liste / tek kalite / ses) ve süreyi çıkarır. */
    private void classifyText(Video v, String t, boolean truncated, boolean siblings) {
                if (t.contains("#EXT-X-STREAM-INF")) {
                    v.kind = "master";
                    int best = maxResolution(t);
                    int variants = t.split("#EXT-X-STREAM-INF", -1).length - 1;
                    v.detail = (best > 0 ? L.s(R.string.src_up_to, best) : L.s(R.string.src_n_qualities, variants)) + (t.contains("TYPE=AUDIO") ? L.s(R.string.src_sep_audio) : "");
                } else if (t.contains("#EXTINF")) {
                    java.util.regex.Matcher dm = Pattern.compile("#EXTINF:([0-9.]+)").matcher(t);
                    double total = 0;
                    while (dm.find()) { try { total += Double.parseDouble(dm.group(1)); } catch (Exception ignored) { } }
                    // 64 KB'den uzun listelerde toplam eksik kalır; o zaman en az bu kadar uzun demektir
                    if (total > 0 && !(truncated && total < 180)) v.seconds = total;
                    String body = t.toLowerCase(Locale.ROOT);
                    boolean audioOnly = v.url.toLowerCase(Locale.ROOT).matches(".*(audio|/aud|_a\\d|mp4a|/a/|-a\\.|_aud).*")
                            || body.matches("(?s).*\\n[^#\\n]*(\\.aac|\\.m4a|\\.mp3|audio)[^\\n]*.*")
                            || body.matches("(?s).*#ext-x-map:uri=\"[^\"]*audio.*");
                    v.kind = audioOnly ? "audio" : "media";
                    if (siblings && audioOnly) findSiblingAudio(v);
                    else if (siblings && !v.sibling) findSiblingVideo(v);
                }
    }

    /**
     * Sayfa içi dinleyicinin içeriğinden tanıdığı liste (adres ne olursa olsun).
     * text boş değilse yeniden indirilmeden sınıflandırılır.
     */
    synchronized boolean offerList(String url, String text, String frameUrl) {
        if (url == null || !url.startsWith("http")) return false;
        for (Video v : videos) if (v.url.equals(url)) return false;
        if (videos.size() >= 30) return false;
        Video v = new Video(url, "hls", headersFor(url, null, frameUrl));
        videos.add(v);
        if (text != null && !text.isEmpty()) {
            io.execute(() -> {
                try {
                    classifyText(v, text, false, !url.contains("/p/"));   // telefondan sunulan (blob) listede kardeş arama yok
                } catch (Exception ignored) {   // bozuk liste iş parçacığını öldürüp uygulamayı çökertmesin
                }
                OnChange cb = onChange;
                if (cb != null) cb.changed();
            });
        } else classify(v);
        return true;
    }

    /** <video>.src ile verilen doğrudan dosya (uzantısı tanınmasa da). */
    /** İçeriğinden (<MPD) tanınan DASH listesi: adresi .mpd ile bitmeyen siteler için. */
    synchronized boolean offerDash(String url, String frameUrl) {
        if (url == null || !url.startsWith("http")) return false;
        for (Video v : videos) if (v.url.equals(url)) return false;
        if (videos.size() >= 30) return false;
        videos.add(new Video(url, "dash", headersFor(url, null, frameUrl)));
        return true;
    }

    synchronized boolean offerFile(String url, String frameUrl) {
        if (url == null || !url.startsWith("http") || SKIP.matcher(url).find()) return false;
        if (offer(url, null, frameUrl)) return true;   // tanınan uzantı
        for (Video v : videos) if (v.url.equals(url)) return false;
        Video v = new Video(url, "mp4", headersFor(url, null, frameUrl));
        videos.add(v);
        measure(v);
        return true;
    }

    private static final Pattern HLS = Pattern.compile("(?i)(\\.m3u8|/m3u8/|\\bm3u8\\b|/hls/.*\\.(txt|json)$)");
    private static final Pattern DASH = Pattern.compile("(?i)\\.mpd(\\?|$|#)");
    private static final Pattern FILE = Pattern.compile("(?i)\\.(mp4|webm|mkv|m4v|mov)(\\?|$|#)");
    private static final Pattern SKIP = Pattern.compile("(?i)(\\.ts(\\?|$)|\\.m4s(\\?|$)|/seg-|segment|/chunk|\\.vtt|\\.srt|\\.jpg|\\.png|\\.gif)");
    private static final Pattern SUB = Pattern.compile("(?i)\\.(vtt|srt)(\\?|$|#)");
    private static final Pattern SUB_SEGMENT = Pattern.compile("(?i)(segment|seg-|sequence|/\\d+\\.vtt|_\\d{3,}\\.vtt)");

    /** Sayfanın yüklediği ayrı altyazı dosyası. */
    static final class Sub {
        final String url, lang, label;
        final Map<String, String> headers;

        Sub(String url, Map<String, String> headers) {
            this.url = url;
            this.headers = headers;
            String l = url.toLowerCase(Locale.ROOT);
            if (l.matches(".*(turk|tur[._/-]|[._/-]tr[._/-]|_tr\\.|-tr\\.|/tr/|tr\\.(vtt|srt)).*")) { lang = "tr"; label = ""; }
            else if (l.matches(".*(eng|ingilizce|[._/-]en[._/-]|_en\\.|-en\\.|/en/|en\\.(vtt|srt)).*")) { lang = "en"; label = ""; }
            else { lang = ""; label = ""; }
        }

        Sub(String url, String lang, String label, Map<String, String> headers) {
            this.url = url;
            this.headers = headers;
            this.lang = lang == null ? "" : lang;
            this.label = label == null ? "" : label;
        }
    }

    private final List<Video> videos = new ArrayList<>();
    private final List<Sub> subs = new ArrayList<>();

    synchronized void clear() { videos.clear(); subs.clear(); }

    synchronized List<Sub> subtitles() { return new ArrayList<>(subs); }

    /** @return yeni bir altyazı yakalandıysa true */
    synchronized boolean offerSubtitle(String url, Map<String, String> reqHeaders, String fallbackReferer) {
        if (url == null || !url.startsWith("http") || !SUB.matcher(url).find() || SUB_SEGMENT.matcher(url).find()) return false;
        for (Sub s : subs) if (s.url.equals(url)) return false;
        if (subs.size() >= 20) return false;
        subs.add(new Sub(url, headersFor(url, reqHeaders, fallbackReferer)));
        return true;
    }

    /** Sayfadaki oynatıcının bildirdiği altyazı (dil ve etiketiyle). Aynı adres varsa dil bilgisi güncellenir. */
    synchronized boolean offerSubtitle(String url, String lang, String label, Map<String, String> headers) {
        if (url == null || !url.startsWith("http")) return false;
        for (int i = 0; i < subs.size(); i++) {
            if (subs.get(i).url.equals(url)) {
                if (!lang.isEmpty() || !label.isEmpty()) subs.set(i, new Sub(url, lang, label, subs.get(i).headers));
                return false;
            }
        }
        if (subs.size() >= 20) return false;
        subs.add(new Sub(url, lang, label, headers));
        return true;
    }

    synchronized int count() { return videos.size(); }

    synchronized List<Video> list() {
        List<Video> l = new ArrayList<>(videos);
        l.sort((a, b) -> a.score() != b.score() ? b.score() - a.score() : Long.compare(a.time, b.time));
        return l;
    }

    /** @return yeni bir video yakalandıysa true */
    synchronized boolean offer(String url, Map<String, String> reqHeaders, String fallbackReferer) {
        if (url == null || !url.startsWith("http")) return false;
        if (SKIP.matcher(url).find()) return false;
        String type = null;
        if (HLS.matcher(url).find()) type = "hls";
        else if (DASH.matcher(url).find()) type = "dash";
        else if (FILE.matcher(url).find()) type = url.replaceAll("(?i).*\\.(mp4|webm|mkv|m4v|mov).*", "$1").toLowerCase(Locale.ROOT);
        if (type == null) return false;
        for (Video v : videos) if (v.url.equals(url)) return false;
        if (videos.size() >= 30) return false;

        Video v = new Video(url, type, headersFor(url, reqHeaders, fallbackReferer));
        videos.add(v);
        if (type.equals("hls")) classify(v); else if (!type.equals("dash")) measure(v);
        return true;
    }

    private static final Pattern AUDIO_NUM = Pattern.compile("(?i)(aud(?:io)?[_-]?|/a)(\\d{1,2})(?=[./_-])");

    /**
     * Oynatıcılar genelde yalnızca seçili ses dilini yükler. "aud1" gibi numaralı bir ses listesi
     * bulunduysa aynı adresin diğer numaralarını (aud2, aud3…) dener; varsa onlar da dublaj/orijinal ses seçeneği olur.
     */
    private void findSiblingAudio(Video v) {
        java.util.regex.Matcher m = AUDIO_NUM.matcher(v.url);
        if (!m.find()) return;
        int own = Integer.parseInt(m.group(2));
        for (int i = 0; i <= 4; i++) {
            if (i == own) continue;
            String candidate = v.url.substring(0, m.start(2)) + i + v.url.substring(m.end(2));
            synchronized (this) {
                boolean known = false;
                for (Video x : videos) if (x.url.equals(candidate)) known = true;
                if (known) continue;
            }
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(candidate).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                for (Map.Entry<String, String> e : v.headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
                c.setRequestProperty("Range", "bytes=0-2047");
                if (c.getResponseCode() >= 400) continue;
                java.io.InputStream in = c.getInputStream();
                byte[] b = new byte[2048];
                int n = in.read(b);
                in.close();
                if (n > 0 && new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8).trim().startsWith("#EXTM3U")) {
                    Video sib = new Video(candidate, "hls", v.headers);
                    sib.kind = "audio";
                    sib.sibling = true;
                    sib.detail = L.s(R.string.src_other_audio);
                    synchronized (this) { videos.add(sib); }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    private static final Pattern VIDEO_NUM = Pattern.compile("(?i)([_-])(\\d{1,2})(\\.[a-z0-9]{2,5})$");
    private static final Pattern VIDEO_RES = Pattern.compile("(?i)(?<![0-9])(360|480|540|720|1080|1440|2160)(p?)(?![0-9])");

    /**
     * Oynatıcı genelde tek kaliteyi yükler. Liste adındaki numara (sublist_2 → 0,1,3…) ya da
     * çözünürlük (720 → 1080…) değiştirilerek aynı filmin diğer kaliteleri aranır.
     */
    private void findSiblingVideo(Video v) {
        Uri u = Uri.parse(v.url);
        String path = u.getPath();
        if (path == null) return;
        List<String> candidates = new ArrayList<>();
        java.util.regex.Matcher m = VIDEO_NUM.matcher(path);
        if (m.find()) {
            int own = Integer.parseInt(m.group(2));
            for (int i = 0; i <= 5; i++) if (i != own)
                candidates.add(v.url.replace(path, path.substring(0, m.start(2)) + i + path.substring(m.end(2))));
        }
        java.util.regex.Matcher r = VIDEO_RES.matcher(path);
        if (r.find()) {
            for (String res : new String[]{"480", "720", "1080", "2160"}) if (!res.equals(r.group(1)))
                candidates.add(v.url.replace(path, path.substring(0, r.start(1)) + res + path.substring(r.end(1))));
        }
        for (String candidate : candidates) {
            synchronized (this) {
                boolean known = false;
                for (Video x : videos) if (x.url.equals(candidate)) known = true;
                if (known || videos.size() >= 30) continue;
            }
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(candidate).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                for (Map.Entry<String, String> e : v.headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
                if (c.getResponseCode() >= 400) continue;
                java.io.InputStream in = c.getInputStream();
                byte[] b = new byte[65536];
                int n = 0, rd;
                while (n < b.length && (rd = in.read(b, n, b.length - n)) > 0) n += rd;
                in.close();
                String t = new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8);
                if (!t.trim().startsWith("#EXTM3U") || !t.contains("#EXTINF")) continue;
                String lower = t.toLowerCase(Locale.ROOT);
                if (lower.matches("(?s).*\\n[^#\\n]*(\\.aac|\\.m4a|\\.mp3|audio)[^\\n]*.*")) continue;   // ses listesi, kalite değil
                Video sib = new Video(candidate, "hls", v.headers);
                sib.kind = "media";
                sib.sibling = true;
                sib.detail = L.s(R.string.src_other_quality);
                sib.seconds = v.seconds;
                synchronized (this) { videos.add(sib); }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    /** Dosya videolarının boyutunu öğrenir (yalnızca ilk bayt istenir, dosya indirilmez). */
    private void measure(Video v) {
        io.execute(() -> {
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(v.url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                for (Map.Entry<String, String> e : v.headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
                c.setRequestProperty("Range", "bytes=0-0");
                c.getResponseCode();
                String cr = c.getHeaderField("Content-Range");
                if (cr != null && cr.contains("/")) {
                    String total = cr.substring(cr.lastIndexOf('/') + 1).trim();
                    if (!total.equals("*")) v.bytes = Long.parseLong(total);
                } else if (c.getContentLengthLong() > 1) v.bytes = c.getContentLengthLong();
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            OnChange cb = onChange;
            if (cb != null) cb.changed();
        });
    }

    private static Map<String, String> headersFor(String url, Map<String, String> reqHeaders, String fallbackReferer) {
        Map<String, String> h = new HashMap<>();
        if (reqHeaders != null) {
            for (Map.Entry<String, String> e : reqHeaders.entrySet()) {
                String k = e.getKey();
                if (k.equalsIgnoreCase("referer") || k.equalsIgnoreCase("user-agent") || k.equalsIgnoreCase("origin")
                        || k.equalsIgnoreCase("authorization") || k.toLowerCase(Locale.ROOT).startsWith("x-"))
                    h.put(canonical(k), e.getValue());
            }
        }
        if (!h.containsKey("Referer") && fallbackReferer != null) h.put("Referer", fallbackReferer);
        if (!h.containsKey("Origin") && h.containsKey("Referer")) {
            Uri r = Uri.parse(h.get("Referer"));
            if (r.getScheme() != null && r.getHost() != null) h.put("Origin", r.getScheme() + "://" + r.getHost());
        }
        try {
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) h.put("Cookie", cookie);
        } catch (Exception ignored) { }
        return h;
    }

    private static String canonical(String k) {
        String l = k.toLowerCase(Locale.ROOT);
        if (l.equals("referer")) return "Referer";
        if (l.equals("user-agent")) return "User-Agent";
        if (l.equals("origin")) return "Origin";
        if (l.equals("authorization")) return "Authorization";
        return k;
    }
}
