package com.zapla.tv;

import androidx.media3.common.MimeTypes;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/** Akışın ilk baytlarına bakıp gerçek türünü anlar; site erişimi reddettiyse bunu da söyler. */
final class Probe {
    int code;
    String mime;          // null: düz dosya ya da bilinmiyor
    String contentType = "";
    String head = "";
    boolean blocked;
    String note = "";

    static Probe run(String url, String ua, Map<String, String> headers) {
        Probe p = new Probe();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            c.setRequestProperty("Range", "bytes=0-4095");
            p.code = c.getResponseCode();
            p.contentType = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
            InputStream in = p.code >= 400 ? c.getErrorStream() : c.getInputStream();
            byte[] buf = new byte[4096];
            int n = 0;
            if (in != null) {
                int r;
                while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                in.close();
            }
            String text = new String(buf, 0, n, StandardCharsets.UTF_8).trim();
            String t = text.replace("\uFEFF", "");
            p.head = t.length() > 80 ? t.substring(0, 80).replaceAll("\\s+", " ") : t.replaceAll("\\s+", " ");

            if (p.code >= 400) { p.blocked = true; return p; }
            if (t.startsWith("#EXTM3U") && t.contains("#EXTINF")) p.tsInfo = inspectFirstSegment(url, t, ua, headers);
            if (t.startsWith("#EXTM3U") || p.contentType.contains("mpegurl")) p.mime = MimeTypes.APPLICATION_M3U8;
            else if (t.contains("<MPD") || p.contentType.contains("dash+xml")) p.mime = MimeTypes.APPLICATION_MPD;
            else if (t.regionMatches(true, 0, "<!doctype html", 0, 14) || t.regionMatches(true, 0, "<html", 0, 5)) {
                p.blocked = true;
                p.note = "video yerine web sayfası döndü";
            } else if (t.startsWith("{") && t.contains("m3u8")) {
                p.note = "JSON içinde liste";
            }
        } catch (Exception e) {
            p.note = e.getClass().getSimpleName();
        } finally {
            if (c != null) c.disconnect();
        }
        return p;
    }

    String tsInfo = "";

    /**
     * Tek kalite (medya) listesinin bit hızını kbps olarak tahmin eder: birkaç parçanın boyutu / süresi.
     * Parçalar indirilmez; yalnızca boyutları (Content-Range) sorulur. Ana liste ise -1 döner.
     */
    static int estimateKbps(String listUrl, String ua, Map<String, String> headers) {
        try {
            String list = fetchText(listUrl, ua, headers, 65536);
            if (list == null || list.contains("#EXT-X-STREAM-INF")) return -1;
            java.util.List<double[]> durs = new java.util.ArrayList<>();   // {süre, bayt aralığı uzunluğu ya da -1}
            java.util.List<String> segs = new java.util.ArrayList<>();
            double d = -1;
            long range = -1;
            for (String line : list.split("\n")) {
                line = line.trim();
                if (line.startsWith("#EXTINF:")) {
                    try { d = Double.parseDouble(line.substring(8).split(",")[0]); } catch (Exception e) { d = -1; }
                } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
                    // parçalar tek dosyanın bayt aralıkları: boyut doğrudan listede yazıyor
                    try { range = Long.parseLong(line.substring(17).split("@")[0].trim()); } catch (Exception e) { range = -1; }
                } else if (d > 0 && !line.isEmpty() && !line.startsWith("#")) {
                    segs.add(line);
                    durs.add(new double[]{d, range});
                    d = -1;
                    range = -1;
                    if (segs.size() >= 5) break;
                }
            }
            long bytes = 0;
            double secs = 0;
            for (int i = Math.min(1, segs.size() - 1); i < segs.size() && i < 4; i++) {   // ilk parça (jenerik/siyah) yanıltabilir
                long size = durs.get(i)[1] > 0 ? (long) durs.get(i)[1]
                        : segmentSize(new URL(new URL(listUrl), segs.get(i)).toString(), ua, headers);
                if (size > 0) { bytes += size; secs += durs.get(i)[0]; }
            }
            int kbps = secs > 0 ? (int) (bytes * 8 / secs / 1000) : 0;
            return kbps > 60000 ? 0 : kbps;   // mantıksız değer: bilinmiyor say
        } catch (Exception e) {
            return 0;
        }
    }

    static String qualityFromKbps(int kbps) {
        if (kbps <= 0) return "";
        String q = kbps >= 9000 ? "≈ 4K" : kbps >= 3200 ? "≈ 1080p" : kbps >= 1500 ? "≈ 720p" : kbps >= 650 ? "≈ 480p" : "≈ 360p";
        return q + " · " + String.format(Locale.US, "%.1f", kbps / 1000.0).replace('.', ',') + " Mbps";
    }

    private static long segmentSize(String url, String ua, Map<String, String> headers) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            c.setRequestProperty("Range", "bytes=0-0");
            c.getResponseCode();
            String cr = c.getHeaderField("Content-Range");
            if (cr != null && cr.contains("/") && !cr.endsWith("*")) return Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim());
            long len = c.getContentLengthLong();
            return len > 1 ? len : 0;
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String fetchText(String url, String ua, Map<String, String> headers, int max) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if (c.getResponseCode() >= 400) return null;
            InputStream in = c.getInputStream();
            byte[] b = new byte[max];
            int n = 0, r;
            while (n < max && (r = in.read(b, n, max - n)) > 0) n += r;
            in.close();
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Medya listesinin ilk parçasını okuyup MPEG-TS akış tablosundaki (PMT) akış türlerini çıkarır. */
    private static String inspectFirstSegment(String listUrl, String list, String ua, Map<String, String> headers) {
        String seg = null;
        boolean nextIsSeg = false;
        for (String line : list.split("\n")) {
            line = line.trim();
            if (line.startsWith("#EXTINF")) { nextIsSeg = true; continue; }
            if (nextIsSeg && !line.isEmpty() && !line.startsWith("#")) { seg = line; break; }
        }
        if (seg == null) return "parça yok";
        HttpURLConnection c = null;
        try {
            URL u = new URL(new URL(listUrl), seg);
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            c.setRequestProperty("Range", "bytes=0-262143");
            InputStream in = c.getInputStream();
            byte[] b = new byte[262144];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            String ext = seg.replaceAll("\\?.*", "");
            ext = ext.contains(".") ? ext.substring(ext.lastIndexOf('.')) : "(uzantısız)";
            // senkron baytı 0x47: 188 baytlık paketler
            int off = -1;
            for (int i = 0; i < Math.min(n, 4096) && off < 0; i++)
                if ((b[i] & 0xFF) == 0x47 && i + 376 < n && (b[i + 188] & 0xFF) == 0x47 && (b[i + 376] & 0xFF) == 0x47) off = i;
            String magic = String.format(Locale.ROOT, "%02x%02x%02x%02x", b[0], b[1], b[2], b[3]);
            if (off < 0) return "parça" + ext + " TS değil, ilk baytlar=" + magic + " boyut=" + n;
            int pmtPid = -1;
            StringBuilder streams = new StringBuilder();
            java.util.Set<Integer> seenPmt = new java.util.HashSet<>();
            for (int p = off; p + 188 <= n; p += 188) {
                if ((b[p] & 0xFF) != 0x47) break;
                boolean start = (b[p + 1] & 0x40) != 0;
                int pid = ((b[p + 1] & 0x1F) << 8) | (b[p + 2] & 0xFF);
                int afc = (b[p + 3] >> 4) & 3;
                int q = p + 4;
                if (afc == 2 || afc == 3) q += 1 + (b[q] & 0xFF);
                if (!start || q >= p + 188) continue;
                q += 1 + (b[q] & 0xFF); // pointer field
                if (pid == 0 && pmtPid < 0) {
                    int secLen = ((b[q + 1] & 0x0F) << 8) | (b[q + 2] & 0xFF);
                    for (int k = q + 8; k + 4 <= q + 3 + secLen - 4; k += 4) {
                        int prog = ((b[k] & 0xFF) << 8) | (b[k + 1] & 0xFF);
                        if (prog != 0) { pmtPid = ((b[k + 2] & 0x1F) << 8) | (b[k + 3] & 0xFF); break; }
                    }
                } else if (pid == pmtPid && seenPmt.add(pid)) {
                    int secLen = ((b[q + 1] & 0x0F) << 8) | (b[q + 2] & 0xFF);
                    int progInfoLen = ((b[q + 10] & 0x0F) << 8) | (b[q + 11] & 0xFF);
                    int k = q + 12 + progInfoLen, end = q + 3 + secLen - 4;
                    while (k + 5 <= end && k + 5 <= p + 188) {
                        int type = b[k] & 0xFF;
                        int esPid = ((b[k + 1] & 0x1F) << 8) | (b[k + 2] & 0xFF);
                        int esInfo = ((b[k + 3] & 0x0F) << 8) | (b[k + 4] & 0xFF);
                        StringBuilder desc = new StringBuilder();
                        for (int d = k + 5; d + 2 <= k + 5 + esInfo && d + 2 <= p + 188; ) {
                            desc.append(String.format(Locale.ROOT, "%02x", b[d] & 0xFF)).append(' ');
                            d += 2 + (b[d + 1] & 0xFF);
                        }
                        streams.append(String.format(Locale.ROOT, "0x%02x@%d[%s] ", type, esPid, desc.toString().trim()));
                        k += 5 + esInfo;
                    }
                    break;
                }
            }
            return "parça" + ext + " ofset=" + off + " PMT akışları: " + (streams.length() == 0 ? "okunamadı" : streams.toString().trim());
        } catch (Exception e) {
            return "parça okunamadı: " + e.getClass().getSimpleName();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    @Override
    public String toString() {
        return "http=" + code + " type=" + contentType + " mime=" + mime + " blocked=" + blocked + " note=" + note
                + (tsInfo.isEmpty() ? "" : " ts=" + tsInfo) + " head=" + head;
    }
}
