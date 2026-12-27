package com.zapla.tv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;

/** İzleme geçmişi: yarım kalan videoların konumu ve yeniden açmak için gereken bilgiler. */
final class History {
    private static final int MAX = 40;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("history", Context.MODE_PRIVATE); }

    static List<JSONObject> list(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("items", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                // Kaydın kendi videosunun başlığı (eski sürüm bazı kayıtlara sonraki videonun adını yazıyordu)
                JSONObject e = o.optJSONObject("extras");
                if (e != null && !e.optString("title").isEmpty()) o.put("title", e.optString("title"));
                out.add(o);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static void write(Context c, List<JSONObject> items) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < items.size() && i < MAX; i++) a.put(items.get(i));
        prefs(c).edit().putString("items", a.toString()).apply();
        WatchNextSync.later(c);   // Google TV's and Sedir's "continue watching" follow the history
    }

    /**
     * Videoyu tanıyan anahtar: telefonun gönderdiği sayfa adresi (her bölümün kendi sayfası vardır).
     * Sayfa yoksa başlık. Dizi sitelerinde tüm bölümlerin başlığı aynı olabildiği için başlık tek başına yetmez.
     */
    static String keyOf(String page, String title) {
        return page != null && !page.isEmpty() ? page : title;
    }

    private static String keyOfItem(JSONObject o) {
        return o.optString("key", o.optString("title"));
    }

    /** Süreleri bu kadar yakınsa aynı video sayılır (aynı videonun süresi oturumdan oturuma birkaç sn oynayabilir). */
    private static final long SAME_DUR_MS = 90_000;

    /**
     * Bazı siteler "sonraki bölüm"ü aynı sayfada, adresi ve başlığı değiştirmeden oynatır; telefon da her bölümü
     * aynı sayfa adresiyle gönderir. Bu yüzden kayıt sayfa adresi + video süresiyle eşleşir: aynı sayfadan gelen
     * farklı uzunluktaki video ayrı bölüm sayılır. (Eski kayıtların anahtarı yalnızca sayfa adresidir.)
     */
    private static boolean sameVideo(JSONObject o, String base, long durMs) {
        String k = keyOfItem(o);
        if (!k.equals(base) && !k.startsWith(base + "#")) return false;
        long d = o.optLong("dur", 0);
        return durMs <= 0 || d <= 0 || Math.abs(d - durMs) < SAME_DUR_MS;
    }

    /**
     * Konumu kaydet; en son izlenen en başa gelir. Biten videolar (bkz. finished) silinmez, "izlendi"
     * olarak kalır ki dizide hangi bölümde olunduğu görünsün. Çok kısa açılıp kapatılan (<60 sn) video
     * mevcut kaydı bozmaz.
     */
    /**
     * Watched: 90 % seen (Plex), or for anything 20 min or longer, inside the last 3 min (credits). The 3-minute
     * rule alone marked a 4-minute clip watched after one minute.
     */
    static boolean finished(long posMs, long durMs) { return finished(posMs, durMs, -1); }

    /**
     * Watched: 90 %, or (20 min and longer) the last 3 min, or the series' learned credits have begun. A 45 min episode
     * whose credits run 5 min is watched when they start (40:00), not at 40:30; stopping there no longer leaves it as
     * "5 min left" on the home. The learned value is trusted only as IntroSkip learns it: at most 8 min, on a video
     * longer than 10 min; 10 s of grace for a viewer who stops just before the credits.
     */
    static boolean finished(long posMs, long durMs, long creditsLeftMs) {
        if (durMs <= 0) return false;
        if (posMs >= durMs * 0.9 || durMs >= 20 * 60_000L && durMs - posMs < 180_000) return true;
        return creditsLeftMs > 0 && creditsLeftMs <= 8 * 60_000L && durMs > 10 * 60_000L
                && posMs >= durMs - creditsLeftMs - 10_000;
    }

    static void save(Context c, String base, String title, long posMs, long durMs, JSONObject extras) {
        save(c, base, title, posMs, durMs, extras, -1);
    }

    static void save(Context c, String base, String title, long posMs, long durMs, JSONObject extras, long creditsLeftMs) {
        if (base == null || base.isEmpty() || extras == null) return;
        NewEpisodes.seen(c, extras.optString("page", null));
        boolean finished = finished(posMs, durMs, creditsLeftMs);
        if (posMs < 60_000 && !finished) return;
        List<JSONObject> items = list(c);
        items.removeIf(o -> sameVideo(o, base, durMs));
        String key = durMs > 0 ? base + "#" + Math.round(durMs / 60000.0) : base;
        try {
            items.add(0, new JSONObject().put("key", key).put("title", title)
                    .put("pos", finished ? durMs : posMs).put("dur", durMs).put("done", finished)
                    .put("time", System.currentTimeMillis()).put("extras", extras));
        } catch (Exception ignored) { }
        write(c, items);
    }

    /**
     * Elle "izlendi" işareti (geçmişi eksik kalan diziler için). Kayıt varsa bitmiş sayılır ve öne alınır;
     * yoksa yalnızca sayfa ve başlıkla yeni bir "izlendi" kaydı açılır.
     */
    static void markWatched(Context c, String key, String page, String title) {
        List<JSONObject> items = list(c);
        JSONObject found = null;
        for (JSONObject o : items) if (key != null && key.equals(keyOfItem(o))) { found = o; break; }
        try {
            if (found != null) {
                items.remove(found);
                long d = found.optLong("dur");
                found.put("done", true).put("pos", d).put("time", System.currentTimeMillis());
                items.add(0, found);
            } else {
                if (page == null || page.isEmpty()) return;
                items.removeIf(o -> page.equals(keyOfItem(o)));
                items.add(0, new JSONObject().put("key", page).put("title", title).put("pos", 0).put("dur", 0)
                        .put("done", true).put("time", System.currentTimeMillis())
                        .put("extras", new JSONObject().put("page", page).put("title", title)));
            }
        } catch (Exception ignored) { }
        write(c, items);
    }

    /** Kaldığı yer (süre bilinince çağrılır); bitmiş ya da kaydı olmayan videolar baştan başlar. */
    static long positionFor(Context c, String base, long durMs) {
        if (base == null) return 0;
        for (JSONObject o : list(c))
            if (sameVideo(o, base, durMs)) return o.optBoolean("done") ? 0 : o.optLong("pos", 0);
        return 0;
    }

    /** Kaydı sayfa adresine (ve aynı sayfadaki bölümler için süreye) göre siler. */
    static void removeItem(Context c, String key) {
        List<JSONObject> items = list(c);
        items.removeIf(o -> key.equals(keyOfItem(o)));
        write(c, items);
    }

    static String keyOf(JSONObject o) { return keyOfItem(o); }

    /** 29.11.2026 kurulum denemesinin bıraktığı test kaydını bir kez temizler. */
    /** @return temizlik bu çağrıda yapıldıysa true */
    static boolean dropTestEntries(Context c) {
        if (prefs(c).getBoolean("cleaned2", false)) return false;
        List<JSONObject> items = list(c);
        items.removeIf(o -> {
            JSONObject e = o.optJSONObject("extras");
            String page = e == null ? "" : e.optString("page");
            // VLC denemesi ve Ddizi (ddizi.tel) yakalama denemelerinin bıraktığı kayıtlar
            return o.optString("title").startsWith("VLC testi") || page.contains("ddizi.tel/");
        });
        write(c, items);
        prefs(c).edit().putBoolean("cleaned2", true).apply();
        return true;
    }

    static void remove(Context c, String title) {
        List<JSONObject> items = list(c);
        items.removeIf(o -> title.equals(o.optString("title")));
        write(c, items);
    }

    /** Oynatıcıya giden intent'in bilgilerini JSON olarak saklar. */
    static JSONObject extrasOf(Intent i) {
        try {
            JSONObject o = new JSONObject();
            for (String k : new String[]{"url", "title", "page", "type", "audioUrl", "audioUrls", "videoUrls", "subtitles"})
                if (i.getStringExtra(k) != null) o.put(k, i.getStringExtra(k));
            o.put("headers", new JSONObject(CastService.asMap(i.getSerializableExtra("headers"))));
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    /** Kayıttan oynatıcıyı yeniden açacak intent. */
    static Intent intentFor(Context c, JSONObject item) {
        JSONObject e = item.optJSONObject("extras");
        Intent i = new Intent(c, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (e == null) return i;
        Iterator<String> it = e.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k.equals("headers")) continue;
            i.putExtra(k, e.optString(k));
        }
        HashMap<String, String> h = new HashMap<>();
        JSONObject hj = e.optJSONObject("headers");
        if (hj != null) { Iterator<String> hk = hj.keys(); while (hk.hasNext()) { String k = hk.next(); h.put(k, hj.optString(k)); } }
        i.putExtra("headers", h);
        return i;
    }

    static String time(long ms) {
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60;
        return h > 0 ? h + L.t(" sa ", " h ") + m + L.t(" dk", " min") : m + L.t(" dk", " min");
    }
}
