package com.zapla.tv;

import android.net.Uri;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gizli tarayıcıyı açmadan, birkaç HTTP isteğiyle video akışını bulmaya çalışır (1-2 sn):
 * sayfadaki iframe zinciri izlenir (en çok 3 kat), içlerinde doğrudan .m3u8 adresi ya da bilinen gömme
 * oynatıcı kalıbı (ör. molystream: /embed/ID → /embed/ID/q/1) aranır; liste gerçekten geliyor mu diye denetlenir.
 * Bulamazsa null döner ve {@link Grabber} sayfayı tarayıcıda açar. Ana iş parçacığında çağrılmamalı.
 */
final class FastResolve {
    private FastResolve() { }

    static final String UA = Library.UA;

    static final class Result {
        String url, referer, title;
    }

    private static final Pattern IFRAME = Pattern.compile("(?is)<iframe[^>]+src\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern M3U8 = Pattern.compile("(https?:)?//[^\"'\\s<>()\\\\]+?\\.m3u8[^\"'\\s<>()\\\\]*", Pattern.CASE_INSENSITIVE);
    private static final Pattern MOLY = Pattern.compile("^(https?://[^/]*molystream[^/]*/embed/[A-Za-z0-9-]+)/?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");

    static Result run(String page) {
        Result r = new Result();
        String html = get(page, null);
        if (html == null) return null;
        Matcher t = TITLE.matcher(html);
        if (t.find()) r.title = android.text.Html.fromHtml(t.group(1).trim(), 0).toString().trim();

        // sayfa → iframe → iframe … (genişlik öncelikli, en çok 3 kat ve 8 sayfa)
        List<String[]> queue = new ArrayList<>();   // {adres, yönlendiren}
        Set<String> seen = new LinkedHashSet<>();
        queue.add(new String[]{page, null});
        int fetched = 0;
        for (int depth = 0; depth < 4 && !queue.isEmpty(); depth++) {
            List<String[]> next = new ArrayList<>();
            for (String[] q : queue) {
                if (!seen.add(q[0]) || fetched >= 8) continue;
                String body = q[0].equals(page) ? html : get(q[0], q[1]);
                fetched++;
                if (body == null) continue;
                // 1) bilinen gömme oynatıcı
                Matcher mo = MOLY.matcher(q[0]);
                if (mo.find()) {
                    String cand = mo.group(1) + "/q/1";
                    if (isPlaylist(cand, q[0])) { r.url = cand; r.referer = q[0]; return r; }
                }
                // 2) içerikte doğrudan .m3u8
                Matcher m = M3U8.matcher(body);
                while (m.find()) {
                    String u = m.group().startsWith("//") ? "https:" + m.group() : m.group();
                    u = u.replace("\\/", "/").replace("&amp;", "&");
                    if (isPlaylist(u, q[0])) { r.url = u; r.referer = q[0]; return r; }
                }
                // 3) alt çerçeveler
                Matcher f = IFRAME.matcher(body);
                while (f.find()) {
                    try {
                        String src = new URL(new URL(q[0]), f.group(1).replace("&amp;", "&")).toString();
                        if (src.startsWith("http") && !AdBlock.blocked(Uri.parse(src))) next.add(new String[]{src, q[0]});
                    } catch (Exception ignored) { }
                }
            }
            queue = next;
        }
        return null;
    }

    private static boolean isPlaylist(String url, String referer) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            if (referer != null) c.setRequestProperty("Referer", referer);
            if (c.getResponseCode() != 200) return false;
            byte[] b = new byte[512];
            int n = c.getInputStream().read(b);
            return n > 0 && new String(b, 0, n, StandardCharsets.UTF_8).replace("\uFEFF", "").trim().startsWith("#EXTM3U");
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String get(String url, String referer) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(7000);
            c.setReadTimeout(9000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "text/html,*/*");
            if (referer != null) c.setRequestProperty("Referer", referer);
            if (c.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            java.io.InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0 && out.size() < (3 << 20)) out.write(buf, 0, r);
            in.close();
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
