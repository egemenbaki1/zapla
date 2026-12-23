package com.zapla.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Fix the match": TMDB's first answers for a title, a search under another name, or no match at all. The choice is
 * stored for the title's show key, so a series' every episode (or a film's every copy) shares it.
 */
final class MatchFixer {
    private static final ExecutorService SEARCH = Executors.newSingleThreadExecutor();

    private MatchFixer() { }

    /** {@code show} and {@code year} are the parsed title the choice is stored under; {@code done} runs after a choice. */
    static void start(Activity a, String kind, String show, int year, Runnable done) {
        search(a, kind, show, year, show, done);
    }

    /** One line for a details screen: "TMDB:  Name (year)   ·   chosen by you", "no match", or null when TMDB is off. */
    static String line(Activity a, String kind, String show, int year) {
        if (!Tmdb.enabled(a)) return null;
        JSONObject m = Tmdb.meta(a, kind, show, year);
        String ml = Tmdb.label(m);
        if (ml != null) return "TMDB:  " + ml + (m.optBoolean("manual") ? L.t("   ·   elle seçildi", "   ·   chosen by you") : "");
        if (Tmdb.unmatched(a, kind, show, year)) return L.t("TMDB:  bulunamadı", "TMDB:  not found");
        return m != null ? L.t("TMDB:  eşleşme yok", "TMDB:  no match") : null;
    }

    private static void search(Activity a, String kind, String show, int year, String query, Runnable done) {
        Toast.makeText(a, L.t("TMDB'de aranıyor…", "Searching TMDB…"), Toast.LENGTH_SHORT).show();
        SEARCH.execute(() -> {
            List<JSONObject> found;
            // the stored year narrows the first search only; a name typed by the viewer searches every year
            try { found = Tmdb.candidates(a, kind, query, query.equals(show) ? year : 0, 6); } catch (Exception e) { found = null; }
            final List<JSONObject> list = found;
            a.runOnUiThread(() -> { if (!a.isDestroyed() && !a.isFinishing()) show(a, kind, show, year, query, list, done); });
        });
    }

    private static void show(Activity a, String kind, String show, int year, String query, List<JSONObject> list, Runnable done) {
        List<String> rows = new ArrayList<>();
        if (list != null) for (JSONObject c : list) {
            String o = c.optString("overview", "").trim();
            rows.add(Tmdb.label(c) + (o.isEmpty() ? "" : "\n" + (o.length() > 90 ? o.substring(0, 88) + "…" : o)));
        }
        final int found = rows.size();
        rows.add(L.t("Başka adla ara…", "Search another name…"));
        rows.add(L.t("Hiçbiri (eşleşme olmasın)", "None of these (no match)"));
        boolean film = TitleParser.FILM.equals(kind);
        String title = list == null ? L.t("TMDB'ye ulaşılamadı", "Couldn't reach TMDB")
                : found == 0 ? L.t("“" + query + "” için sonuç yok", "No results for “" + query + "”")
                : film ? L.t("Bu film hangisi?", "Which film is this?") : L.t("Bu dizi hangisi?", "Which series is this?");
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(rows.toArray(new String[0]), (d, which) -> {
                    if (which < found) {
                        Tmdb.choose(a, kind, show, year, list.get(which));
                        Toast.makeText(a, L.t("Eşleşme kaydedildi: ", "Match saved: ") + Tmdb.label(list.get(which)), Toast.LENGTH_SHORT).show();
                        if (done != null) done.run();
                    } else if (which == found) askName(a, kind, show, year, query, done);
                    else {
                        Tmdb.choose(a, kind, show, year, null);
                        if (done != null) done.run();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void askName(Activity a, String kind, String show, int year, String prefill, Runnable done) {
        EditText in = new EditText(a);
        in.setSingleLine(true);
        in.setText(prefill);
        in.setSelection(in.getText().length());
        boolean film = TitleParser.FILM.equals(kind);
        new AlertDialog.Builder(a)
                .setTitle(film ? L.t("Filmin adı", "Film name") : L.t("Dizinin adı", "Series name"))
                .setView(in)
                .setPositiveButton(L.t("Ara", "Search"), (d, w) -> {
                    String q = in.getText().toString().trim();
                    if (!q.isEmpty()) search(a, kind, show, year, q, done);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
