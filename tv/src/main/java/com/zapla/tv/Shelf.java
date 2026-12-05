package com.zapla.tv;

import android.content.Context;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Sedir'in ana ekran rafı için "kaldığın yerden" listesi: yarım kalan videolar ve dizilerin sıradaki
 * bölümleri (bitmiş diziler ve jeneriğe gelmiş videolar yok). Yalnızca kayıtlı bilgiden, ağ kullanmadan hesaplanır.
 */
final class Shelf {
    private Shelf() { }

    static final class Item {
        String kind;      // "continue" | "next"
        String show, episode, page;
        long pos, dur, time;
    }

    static List<Item> items(Context c, int max) {
        List<Item> out = new ArrayList<>();
        Set<String> seriesHandled = new HashSet<>();
        // Diziler: kataloğa göre devam edilecek bölüm
        for (Catalog.Series cs : Catalog.all(c)) {
            Catalog.Progress pr = Catalog.progress(c, cs);
            if (pr.latest == null) continue;   // hiç izlenmemiş dizi rafa girmez
            seriesHandled.add(cs.key);
            Catalog.Episode t = Catalog.resumeTarget(cs, pr);
            if (t == null) continue;            // dizi bitti
            Item it = new Item();
            JSONObject h = pr.byPath.get(Catalog.pathOf(t.page));
            boolean partial = pr.fraction(t) > 0;
            it.kind = partial ? "continue" : NewEpisodes.isNew(c, t) ? "new" : "next";
            it.show = cs.name == null || cs.name.isEmpty() ? Library.host(t.page) : cs.name;
            it.episode = L.seDot(t.season, t.number);
            it.page = t.page;
            if (partial && h != null) { it.pos = h.optLong("pos"); it.dur = h.optLong("dur"); }
            it.time = pr.latest.optLong("time");
            out.add(it);
        }
        // Dizi olmayan yarım videolar
        for (JSONObject h : History.list(c)) {
            JSONObject ex = h.optJSONObject("extras");
            String page = ex == null ? "" : ex.optString("page");
            if (page.isEmpty() || h.optBoolean("done")) continue;
            String sk = Library.seriesKey(page);
            if (sk != null && (seriesHandled.contains(sk) || Catalog.get(c, sk) != null)) continue;
            long d = h.optLong("dur"), p = h.optLong("pos");
            if (d > 0 && p >= d * 0.9) continue;
            Item it = new Item();
            it.kind = "continue";
            Library.Name n = Library.parse(h.optString("title"));
            it.show = n.show;
            it.episode = n.episode.isEmpty() ? Library.host(page) : n.episode;
            it.page = page;
            it.pos = p;
            it.dur = d;
            it.time = h.optLong("time");
            boolean dup = false;
            for (Item o : out) if (o.show.equalsIgnoreCase(it.show)) dup = true;   // aynı film farklı sitelerden
            if (!dup) out.add(it);
        }
        out.sort((a, b) -> Long.compare(b.time, a.time));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    /** Dışarıdan (Sedir) açılmak istenen sayfa bu listede mi? */
    static boolean contains(Context c, String page) {
        if (page == null) return false;
        for (Item it : items(c, 20)) if (Catalog.pathOf(it.page).equals(Catalog.pathOf(page))) return true;
        return false;
    }
}
