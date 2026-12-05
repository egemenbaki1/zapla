package com.zapla.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Bilgisayarım": bilgisayardaki film klasörlerini paylaşan küçük sunucudan (pc-film-sunucusu, 8790 numaralı kapı)
 * film listesini alır. Bilgisayar kapalıysa liste boş döner, raf görünmez.
 */
final class PcFiles {
    private PcFiles() { }

    static final int PORT = 8790;

    static final class Film { String name, url, folder; long size, time; }

    static String host(Context c) { return c.getSharedPreferences("pc", Context.MODE_PRIVATE).getString("host", ""); }

    static boolean isPc(String url) { return url != null && url.contains(":" + PORT + "/f"); }

    /** Ağ işi. */
    static List<Film> list(Context c) {
        List<Film> out = new ArrayList<>();
        try {
            String base = "http://" + host(c) + ":" + PORT;
            HttpURLConnection k = (HttpURLConnection) new URL(base + "/list").openConnection();
            k.setConnectTimeout(1500);
            k.setReadTimeout(5000);
            InputStream in = k.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            in.close();
            k.disconnect();
            JSONArray a = new JSONArray(b.toString("UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Film f = new Film();
                f.name = pretty(o.optString("name"));
                f.url = base + o.optString("url");
                f.folder = o.optString("folder");
                f.size = o.optLong("size");
                f.time = o.optLong("mtime");
                out.add(f);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static final Pattern YEAR = Pattern.compile("[\\[(. _-]((?:19|20)\\d{2})(?:[\\]). _-]|$)");
    private static final Pattern JUNK = Pattern.compile("(?i)[. _-](2160p|1080p|720p|480p|4k|uhd|bluray|blu-ray|brrip|bdrip|web-?dl|webrip|hdrip|dvdrip|x26[45]|h\\.?26[45]|hevc|aac|ac3|dts|ddp?5\\.1|10bit|hdr|remux|yify|rarbg|tr(?:-| )?(?:dublaj|altyaz[ıi]))(?:[. _-]|$).*");

    /** "The.Matrix.1999.1080p.BluRay.x264.mkv" → "The Matrix (1999)" */
    static String pretty(String file) {
        String s = file.replaceAll("\\.[A-Za-z0-9]{2,4}$", "");
        String year = null;
        Matcher y = YEAR.matcher(s);
        if (y.find()) { year = y.group(1); s = s.substring(0, y.start()); }
        s = JUNK.matcher(s).replaceAll("");
        s = s.replaceAll("[._]+", " ").replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) s = file;
        return year == null ? s : s + " (" + year + ")";
    }

    static String size(long b) {
        return b >= 1L << 30 ? String.format(new Locale("tr"), "%.1f GB", b / (double) (1L << 30)) : (b >> 20) + " MB";
    }
}
