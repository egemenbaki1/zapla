package com.zapla.tv;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Telefonun sayfada yakaladığı harici altyazı dosyalarını (.srt / .vtt) indirir.
 * Türkçe altyazılar çoğu zaman Windows-1254 kodludur; UTF-8'e çevrilir ki ş, ğ, ı bozulmasın.
 */
final class Subs {
    static List<MediaItem.SubtitleConfiguration> fetch(Context ctx, String json, String ua, Map<String, String> headers) {
        List<MediaItem.SubtitleConfiguration> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONArray src = new JSONArray(json);
            // Türkçe görünenler öne: sitelerde 6'dan fazla altyazı olabiliyor, Türkçe sona düşmesin
            List<JSONObject> ordered = new ArrayList<>();
            for (int i = 0; i < src.length(); i++) {
                JSONObject o = src.optJSONObject(i);
                if (o == null) continue;
                if (looksTurkish(o)) ordered.add(0, o); else ordered.add(o);
            }
            File dir = new File(ctx.getCacheDir(), "subs");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) { ORIGINAL.remove(f.getAbsolutePath()); //noinspection ResultOfMethodCallIgnored
                f.delete(); }   // the old video's texts go too: track ext0 of this video is not ext0 of the last
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < ordered.size() && out.size() < 16; i++) {
                JSONObject o = ordered.get(i);
                if (!seen.add(o.optString("url"))) continue;
                String url = o.optString("url");
                Map<String, String> h = new java.util.HashMap<>(headers);
                JSONObject own = o.optJSONObject("headers");
                if (own != null) {
                    java.util.Iterator<String> it = own.keys();
                    while (it.hasNext()) { String k = it.next(); if (!k.equalsIgnoreCase("user-agent")) h.put(k, own.optString(k)); }
                }
                String text = download(url, ua, h);
                if (text == null) continue;
                String t = text.replace("\uFEFF", "").trim();
                boolean vtt = t.startsWith("WEBVTT");
                boolean srt = !vtt && t.contains("-->");
                if (!vtt && !srt) continue;
                File f = new File(dir, "sub" + i + (vtt ? ".vtt" : ".srt"));
                try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(t.getBytes(StandardCharsets.UTF_8)); }
                remember(f, t);
                String lang = o.optString("lang", "");
                String label = o.optString("label", "");
                // Dili metnin kendisinden bul: siteler etiketi çoğu zaman boş ya da yanlış veriyor
                String detected = detectLanguage(t);
                if (detected != null) {
                    String name = new Locale(detected).getDisplayLanguage(new Locale("tr"));
                    name = name.isEmpty() ? detected : Character.toUpperCase(name.charAt(0)) + name.substring(1);
                    String site = label.trim();
                    boolean siteSaysSame = !site.isEmpty() && site.toLowerCase(new Locale("tr")).contains(name.toLowerCase(new Locale("tr")));
                    label = siteSaysSame || site.isEmpty() || site.matches("(?i).*(altyaz|subtitle|track|\\d).*") ? name : name + " · " + site;
                    lang = detected;
                }
                if (label.isEmpty()) label = lang.isEmpty() ? "Altyazı " + (out.size() + 1) : new Locale(lang).getDisplayLanguage(new Locale("tr"));
                out.add(new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(f))
                        .setMimeType(vtt ? MimeTypes.TEXT_VTT : MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage(lang.isEmpty() ? null : lang)
                        .setLabel(label + " (dosya)")
                        .setSelectionFlags(0)
                        .setId("ext" + i)
                        .build());
                android.util.Log.i("Zapla", "altyazı eklendi: " + label + " " + (vtt ? "vtt" : "srt") + " " + t.length() + " karakter");
            }
        } catch (Exception e) {
            android.util.Log.w("Zapla", "altyazı okunamadı", e);
        }
        return out;
    }

    private static boolean looksTurkish(JSONObject o) {
        String s = (o.optString("lang") + " " + o.optString("label") + " " + o.optString("url")).toLowerCase(Locale.ROOT);
        return s.matches("(?s).*(\\btr\\b|turk|türk|tur\\b|_tr[._-]|-tr[._-]|/tr/).*");
    }

    /**
     * Altyazı metninin dilini sık kelime ve harflerden kabaca tahmin eder (ISO 639-1 kodu).
     * Emin değilse null döner.
     */
    static String detectLanguage(String text) {
        String s = text.length() > 40000 ? text.substring(0, 40000) : text;
        // zaman satırlarını, numaraları ve etiketleri at
        s = s.replaceAll("(?m)^.*-->.*$", " ").replaceAll("<[^>]+>", " ").replaceAll("\\{[^}]*\\}", " ");   // Android'in düzenli ifade motoru kapanan } için de kaçış ister
        s = " " + s.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\d\\s]+", " ") + " ";
        int letters = 0, cyr = 0, arab = 0, greek = 0, hebrew = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetter(c)) continue;
            letters++;
            Character.UnicodeBlock b = Character.UnicodeBlock.of(c);
            if (b == Character.UnicodeBlock.CYRILLIC) cyr++;
            else if (b == Character.UnicodeBlock.ARABIC) arab++;
            else if (b == Character.UnicodeBlock.GREEK) greek++;
            else if (b == Character.UnicodeBlock.HEBREW) hebrew++;
        }
        if (letters < 200) return null;
        if (cyr > letters * .3) return "ru";
        if (arab > letters * .3) return s.contains(" است ") || s.contains(" این ") ? "fa" : "ar";
        if (greek > letters * .3) return "el";
        if (hebrew > letters * .3) return "he";
        String[][] words = {
                {"tr", " ve ", " bir ", " bu ", " ne ", " için ", " değil ", " ama ", " çok ", " sen ", " ben ", " mı ", " mi ", " var ", " yok ", " şey ", " gibi "},
                {"en", " the ", " and ", " you ", " is ", " to ", " that ", " it ", " of ", " what ", " this ", " don ", " have "},
                {"es", " que ", " de ", " no ", " la ", " el ", " es ", " y ", " en ", " lo ", " por ", " qué ", " está "},
                {"fr", " le ", " la ", " les ", " et ", " est ", " vous ", " je ", " pas ", " que ", " une ", " c ", " ça "},
                {"de", " und ", " ich ", " nicht ", " die ", " der ", " das ", " ist ", " du ", " sie ", " ein ", " zu "},
                {"it", " che ", " non ", " di ", " è ", " il ", " un ", " per ", " sono ", " una ", " cosa ", " questo "},
                {"pt", " que ", " não ", " de ", " você ", " é ", " o ", " um ", " uma ", " para ", " com ", " está "},
                {"nl", " de ", " het ", " een ", " en ", " ik ", " je ", " niet ", " van ", " is ", " dat ", " wat "},
                {"pl", " nie ", " się ", " to ", " jest ", " na ", " że ", " co ", " jak ", " mnie ", " tak "},
                {"ro", " să ", " nu ", " și ", " este ", " ce ", " pe ", " cu ", " mă ", " într "},
        };
        String best = null;
        double bestScore = 0, second = 0;
        int totalWords = Math.max(1, s.split(" ").length);
        for (String[] w : words) {
            int hits = 0;
            for (int k = 1; k < w.length; k++) hits += count(s, w[k]);
            double score = hits / (double) totalWords;
            if (w[0].equals("tr")) {   // Türkçeye özgü harfler güçlü bir işaret
                int special = count(s, "ı") + count(s, "ş") + count(s, "ğ");
                score += special * 2.0 / Math.max(1, letters) * 10;
            }
            if (score > bestScore) { second = bestScore; bestScore = score; best = w[0]; }
            else if (score > second) second = score;
        }
        if (best == null || bestScore < 0.04 || bestScore < second * 1.3) return null;
        return best;
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) { n++; i += Math.max(1, needle.length() - 1); }
        return n;
    }

    private static String download(String url, String ua, Map<String, String> headers) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if (c.getResponseCode() >= 400) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 3 * 1024 * 1024) bo.write(buf, 0, n);
            in.close();
            return decode(bo.toByteArray());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Önce katı UTF-8 dene; geçersizse Türkçe Windows-1254 kabul et. */
    static String decode(byte[] b) {
        try {
            CharsetDecoder d = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return d.decode(ByteBuffer.wrap(b)).toString();
        } catch (Exception notUtf8) {
            try { return new String(b, Charset.forName("windows-1254")); }
            catch (Exception e) { return new String(b, StandardCharsets.ISO_8859_1); }
        }
    }

    @SuppressWarnings("unused")
    private static final int UNUSED = C.TRACK_TYPE_TEXT;

    /** İndirilen altyazıların asıl metni: gecikme ayarı hep asıldan hesaplanır. */
    private static final Map<String, String> ORIGINAL = new java.util.concurrent.ConcurrentHashMap<>();

    static void remember(File f, String text) { ORIGINAL.put(f.getAbsolutePath(), text); }

    /** The text as downloaded of the file behind track "ext" + i (null: not one of ours). */
    static String original(Context ctx, int i) {
        for (String ext : new String[]{".srt", ".vtt"}) {
            File f = new File(new File(ctx.getCacheDir(), "subs"), "sub" + i + ext);
            String t = f.exists() ? ORIGINAL.get(f.getAbsolutePath()) : null;
            if (t != null) return t;
        }
        return null;
    }

    /** Harici altyazı dosyalarındaki tüm zamanları kaydırır (+ geç, − erken). @return kaydırılan dosya sayısı */
    static int shift(Context ctx, double seconds) {
        File dir = new File(ctx.getCacheDir(), "subs");
        File[] files = dir.listFiles();
        if (files == null) return 0;
        long off = Math.round(seconds * 1000);
        java.util.regex.Pattern ts = java.util.regex.Pattern.compile("(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})([,.])(\\d{3})");   // WebVTT may leave the hours out
        int n = 0;
        for (File f : files) {
            String orig = ORIGINAL.get(f.getAbsolutePath());
            if (orig == null) continue;
            java.util.regex.Matcher m = ts.matcher(orig);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                long hh = m.group(1) == null ? 0 : Long.parseLong(m.group(1));
                long t = ((hh * 60 + Long.parseLong(m.group(2))) * 60 + Long.parseLong(m.group(3))) * 1000
                        + Long.parseLong(m.group(5)) + off;
                if (t < 0) t = 0;
                String r = m.group(1) == null && t < 3600000
                        ? String.format(Locale.ROOT, "%02d:%02d%s%03d", (t / 60000) % 60, (t / 1000) % 60, m.group(4), t % 1000)
                        : String.format(Locale.ROOT, "%02d:%02d:%02d%s%03d", t / 3600000, (t / 60000) % 60, (t / 1000) % 60, m.group(4), t % 1000);
                m.appendReplacement(sb, r);
            }
            m.appendTail(sb);
            try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(sb.toString().getBytes(StandardCharsets.UTF_8)); n++; }
            catch (Exception ignored) { }
        }
        return n;
    }
}
