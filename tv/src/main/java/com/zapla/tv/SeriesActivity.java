package com.zapla.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

import org.json.JSONObject;

/**
 * Dizi sayfası (Netflix tarzı): afiş, konu, ilerleme, "Devam et", sezon sekmeleri ve bölüm kartları.
 * Bölümler telefona gerek kalmadan buradan açılır; kaldığı yerden devam eder.
 */
public class SeriesActivity extends Activity {
    static final String EXTRA_KEY = "seriesKey";
    private static final int BG = 0xFF0A0B0E;

    private Catalog.Series series;
    private Catalog.Progress progress;
    private int season;
    private Catalog.Episode focusedEp;

    private ImageView backdrop, poster;
    private TextView initial, title, meta, where, match, desc, progressText, btnResume, btnStart, btnFav, btnMark, btnMatch;
    private LinearLayout tabs, episodes;
    private HorizontalScrollView epScroll;
    private FrameLayout root, loading;
    private TextView loadingTitle, loadingText;
    private Grabber grabber;
    private int loadSeq;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::backAction);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Ui.sans700 == null) Ui.init(this, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));
        series = Catalog.get(this, getIntent().getStringExtra(EXTRA_KEY));
        if (series == null || series.count() == 0) { finish(); return; }

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setClipChildren(false);   // odaktaki düğme büyüyünce kenarı kesilmesin
        grabber = new Grabber(this, root);

        FrameLayout backBox = new FrameLayout(this);
        backBox.setClipToOutline(true);
        backBox.setOutlineProvider(ViewOutlineProvider.BOUNDS);
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(.5f);
        if (android.os.Build.VERSION.SDK_INT >= 31)
            backdrop.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(Ui.px(60), Ui.px(60), android.graphics.Shader.TileMode.CLAMP));
        backBox.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        root.addView(backBox, at(760, 0, 1160, 760));
        View fadeL = new View(this);
        fadeL.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{BG, 0xE60A0B0E, 0x660A0B0E, 0x000A0B0E}));
        root.addView(fadeL, at(760, 0, 1160, 760));
        View fadeB = new View(this);
        fadeB.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000A0B0E, 0xCC0A0B0E, BG}));
        root.addView(fadeB, at(0, 420, 1920, 360));

        TextView brand = Ui.text(this, Ui.sans700, 22, Ui.INK);
        brand.setText(Ui.BRAND.toUpperCase(new java.util.Locale("tr", "TR")) + L.t("   ·   DİZİ", "   ·   SERIES"));
        brand.setLetterSpacing(.32f);
        root.addView(brand, at(96, 58, 900, 40));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setClipChildren(false);
        title = Ui.text(this, Ui.sans700, 84, 0xFFFFFFFF);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(0, .95f);
        hero.addView(title);
        meta = Ui.text(this, Ui.sans600, 25, Ui.INK);
        meta.setPadding(0, Ui.px(16), 0, 0);
        hero.addView(meta);
        where = Ui.text(this, Ui.sans600, 21, Ui.INK_DIM);   // where it streams legally here (TMDB · JustWatch)
        where.setPadding(0, Ui.px(10), 0, 0);
        where.setVisibility(View.GONE);
        hero.addView(where);
        match = Ui.text(this, Ui.sans500, 19, Ui.INK_DIM);   // which TMDB entry this series was matched to
        match.setPadding(0, Ui.px(8), 0, 0);
        match.setVisibility(View.GONE);
        hero.addView(match);
        desc = Ui.text(this, Ui.sans500, 23, Ui.INK_DIM);
        desc.setShadowLayer(0, 0, 0, 0);
        desc.setMaxLines(3);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        desc.setLineSpacing(Ui.px(5), 1f);
        desc.setPadding(0, Ui.px(14), Ui.px(40), 0);
        hero.addView(desc);
        progressText = Ui.text(this, Ui.sans700, 20, Ui.GREEN);
        progressText.setLetterSpacing(.14f);
        progressText.setShadowLayer(0, 0, 0, 0);
        progressText.setPadding(0, Ui.px(18), 0, 0);
        hero.addView(progressText);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        btnResume = button(L.t("▶   Devam et", "▶   Resume"), v -> resume(false));
        btnStart = button(L.t("↺   Baştan başla", "↺   Start over"), v -> { List<Catalog.Episode> a = series.all(); if (!a.isEmpty()) play(a.get(0), true); });
        btnFav = button(L.t("♡   Favori", "♡   Favourite"), v -> toggleFav());
        buttons.addView(btnResume);
        buttons.addView(btnStart);
        buttons.addView(btnFav);
        btnMatch = button(L.t("✎   Eşleşmeyi düzelt", "✎   Fix the match"), v -> fixMatch(series.name));
        buttons.addView(btnMatch);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.topMargin = Ui.px(30);
        hero.addView(buttons, blp);
        root.addView(hero, at(96, 130, 1300, 520));

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setElevation(Ui.px(24));
        posterBox.setOutlineProvider(round(22));
        posterBox.setClipToOutline(true);
        posterBox.setBackgroundColor(0xFF2A3A4A);
        initial = Ui.text(this, Ui.serifMedium, 190, 0xE6FFFFFF);
        initial.setGravity(Gravity.CENTER);
        posterBox.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        posterBox.addView(poster, new FrameLayout.LayoutParams(-1, -1));
        root.addView(posterBox, at(1462, 120, 362, 525));

        // sezon sekmeleri
        HorizontalScrollView ts = new HorizontalScrollView(this);
        ts.setHorizontalScrollBarEnabled(false);
        ts.setFocusable(false);
        ts.setClipChildren(false);
        tabs = new LinearLayout(this);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        tabs.setPadding(Ui.px(96), Ui.px(8), Ui.px(96), Ui.px(8));
        ts.addView(tabs);
        root.addView(ts, at(0, 668, 1920, 84));

        // bölümler
        epScroll = new HorizontalScrollView(this);
        epScroll.setHorizontalScrollBarEnabled(false);
        epScroll.setFocusable(false);
        epScroll.setClipChildren(false);
        epScroll.setClipToPadding(false);
        episodes = new LinearLayout(this);
        episodes.setClipChildren(false);
        episodes.setClipToPadding(false);
        episodes.setPadding(Ui.px(96), Ui.px(14), Ui.px(96), Ui.px(14));
        epScroll.addView(episodes);
        root.addView(epScroll, at(0, 756, 1920, 214));

        btnMark = button(L.t("✓   Buraya kadar izlendi say", "✓   Mark watched up to here"), v -> markFocused());
        btnMark.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(20));
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(-2, Ui.px(56));
        mlp.leftMargin = Ui.px(96);
        mlp.topMargin = Ui.px(984);
        btnMark.setLayoutParams(mlp);
        root.addView(btnMark);

        // video hazırlanıyor
        loading = new FrameLayout(this);
        loading.setBackgroundColor(0xF00A0B0E);
        loading.setClickable(true);
        LinearLayout lc = new LinearLayout(this);
        lc.setOrientation(LinearLayout.VERTICAL);
        lc.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.RED));
        lc.addView(pb, new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72)));
        loadingTitle = Ui.text(this, Ui.sans700, 46, 0xFFFFFFFF);
        loadingTitle.setGravity(Gravity.CENTER);
        loadingTitle.setPadding(Ui.px(160), Ui.px(40), Ui.px(160), 0);
        lc.addView(loadingTitle, new LinearLayout.LayoutParams(-1, -2));
        loadingText = Ui.text(this, Ui.sans500, 26, Ui.INK_DIM);
        loadingText.setGravity(Gravity.CENTER);
        loadingText.setShadowLayer(0, 0, 0, 0);
        loadingText.setPadding(Ui.px(200), Ui.px(18), Ui.px(200), 0);
        lc.addView(loadingText, new LinearLayout.LayoutParams(-1, -2));
        loading.addView(lc, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        loading.setVisibility(View.GONE);
        root.addView(loading, new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
    }

    // ------------------------------------------------------------------ yardımcılar
    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.px(w), Ui.px(h));
        lp.leftMargin = Ui.px(x);
        lp.topMargin = Ui.px(y);
        return lp;
    }

    private static ViewOutlineProvider round(float r) {
        return new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.px(r)); }
        };
    }

    // ------------------------------------------------------------------ eşleşmeyi düzelt
    private final java.util.concurrent.ExecutorService search = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** TMDB's first answers for {@code query}; the choice holds for the whole series. */
    private void fixMatch(String query) {
        android.widget.Toast.makeText(this, L.t("TMDB'de aranıyor…", "Searching TMDB…"), android.widget.Toast.LENGTH_SHORT).show();
        search.execute(() -> {
            List<JSONObject> found;
            try { found = Tmdb.candidates(this, TitleParser.SERIES, query, 0, 6); } catch (Exception e) { found = null; }
            final List<JSONObject> list = found;
            runOnUiThread(() -> { if (!isDestroyed()) showMatches(query, list); });
        });
    }

    private void showMatches(String query, List<JSONObject> list) {
        List<String> rows = new java.util.ArrayList<>();
        if (list != null) for (JSONObject c : list) {
            String o = c.optString("overview", "").trim();
            rows.add(Tmdb.label(c) + (o.isEmpty() ? "" : "\n" + (o.length() > 90 ? o.substring(0, 88) + "…" : o)));
        }
        final int found = rows.size();
        rows.add(L.t("Başka adla ara…", "Search another name…"));
        rows.add(L.t("Hiçbiri (eşleşme olmasın)", "None of these (no match)"));
        String title = list == null ? L.t("TMDB'ye ulaşılamadı", "Couldn't reach TMDB")
                : found == 0 ? L.t("“" + query + "” için sonuç yok", "No results for “" + query + "”")
                : L.t("Bu dizi hangisi?", "Which series is this?");
        new android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(rows.toArray(new String[0]), (d, which) -> {
                    if (which < found) {
                        Tmdb.choose(this, TitleParser.SERIES, series.name, 0, list.get(which));
                        android.widget.Toast.makeText(this, L.t("Eşleşme kaydedildi: ", "Match saved: ") + Tmdb.label(list.get(which)), android.widget.Toast.LENGTH_SHORT).show();
                        fill();
                    } else if (which == found) askName(query);
                    else {
                        Tmdb.choose(this, TitleParser.SERIES, series.name, 0, null);
                        fill();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void askName(String prefill) {
        android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setText(prefill);
        in.setSelection(in.getText().length());
        new android.app.AlertDialog.Builder(this)
                .setTitle(L.t("Dizinin adı", "Series name"))
                .setView(in)
                .setPositiveButton(L.t("Ara", "Search"), (d, w) -> {
                    String q = in.getText().toString().trim();
                    if (!q.isEmpty()) fixMatch(q);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private TextView button(String text, View.OnClickListener l) {
        TextView b = Ui.text(this, Ui.sans700, 25, Ui.INK);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(Ui.px(32), 0, Ui.px(32), 0);
        b.setFocusable(true);
        b.setClickable(true);
        b.setDefaultFocusHighlightEnabled(false);
        b.setOnClickListener(l);
        b.setOnFocusChangeListener((v, has) -> {
            pill(b, has);
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(150).start();
        });
        pill(b, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.px(72));
        lp.rightMargin = Ui.px(18);
        b.setLayoutParams(lp);
        return b;
    }

    private static void pill(TextView b, boolean f) {
        b.setBackground(Ui.rounded(36, f ? 0xFFFFFFFF : 0x24FFFFFF, f ? 0 : 0x1FFFFFFF));
        b.setTextColor(f ? Ui.DARK : Ui.INK);
        b.setShadowLayer(0, 0, 0, 0);
    }

    private String first() {
        List<Catalog.Episode> a = series.all();
        return a.isEmpty() ? null : a.get(0).page;
    }

    // ------------------------------------------------------------------ içerik
    @Override
    protected void onResume() {
        super.onResume();
        progress = Catalog.progress(this, series);
        fill();
    }

    private void fill() {
        title.setText(series.name);
        int seasons = series.seasons.size(), total = series.count(), seen = 0;
        for (Catalog.Episode e : series.all()) if (progress.watched(e)) seen++;
        meta.setText(L.t(seasons + " Sezon   ·   " + total + " Bölüm   ·   ", seasons + " seasons   ·   " + total + " episodes   ·   ") + series.site);
        boolean tmdb = Tmdb.enabled(this);
        btnMatch.setVisibility(tmdb ? View.VISIBLE : View.GONE);
        JSONObject m = Tmdb.meta(this, TitleParser.SERIES, series.name, 0);
        String ml = Tmdb.label(m);
        match.setText(ml != null ? "TMDB:  " + ml + (m.optBoolean("manual") ? L.t("   ·   elle seçildi", "   ·   chosen by you") : "")
                : L.t("TMDB:  eşleşme yok", "TMDB:  no match"));
        match.setVisibility(tmdb ? View.VISIBLE : View.GONE);
        where.setVisibility(View.GONE);
        Tmdb.whereLater(this, TitleParser.SERIES, series.name, 0, line -> {
            if (isDestroyed()) return;
            where.setText(L.t("Yayında:  ", "Streaming on:  ") + line + "   ·   JustWatch");
            where.setVisibility(View.VISIBLE);
        });
        desc.setText(series.description == null ? "" : series.description);
        desc.setVisibility(series.description == null || series.description.isEmpty() ? View.GONE : View.VISIBLE);
        progressText.setText(seen == 0 ? L.t("HENÜZ İZLENMEDİ", "NOT STARTED YET") : seen == total ? L.t("TÜM BÖLÜMLER İZLENDİ ✓", "ALL EPISODES WATCHED ✓") : seen + " / " + total + L.t(" BÖLÜM İZLENDİ", " EPISODES WATCHED"));
        progressText.setTextColor(seen == total ? Ui.GREEN : seen == 0 ? Ui.INK_DIM : Ui.RED);

        Catalog.Episode target = Catalog.resumeTarget(series, progress);
        if (target == null) {
            btnResume.setText(L.t("▶   Baştan izle", "▶   Watch from the start"));
            btnStart.setVisibility(View.GONE);
        } else {
            boolean partial = progress.fraction(target) > 0;
            boolean started = seen > 0 || partial;
            btnResume.setText((started ? (partial ? L.t("▶   Devam et  ·  ", "▶   Resume  ·  ") : L.t("▶   Sıradaki  ·  ", "▶   Next  ·  ")) : L.t("▶   İzle  ·  ", "▶   Watch  ·  ")) + L.se(target.season, target.number));
            btnStart.setVisibility(started ? View.VISIBLE : View.GONE);
        }
        btnFav.setText(Library.isFavorite(this, series.page != null && !series.page.isEmpty() ? series.page : first()) ? L.t("✓   Favorilerde", "✓   In favourites") : L.t("♡   Favori", "♡   Favourite"));

        String artPage = first();
        Bitmap bm = Library.art(this, artPage, 400);
        poster.setImageBitmap(bm);
        backdrop.setImageBitmap(bm);
        initial.setText(series.name == null || series.name.isEmpty() ? "?" : series.name.substring(0, 1).toUpperCase(new java.util.Locale("tr")));

        if (season == 0) season = target != null ? target.season : series.seasons.firstKey();
        buildTabs();
        buildEpisodes(target, false);
        btnResume.post(btnResume::requestFocus);
    }

    private void buildTabs() {
        tabs.removeAllViews();
        for (Integer s : series.seasons.keySet()) {
            TextView t = Ui.text(this, Ui.sans700, 22, Ui.INK);
            t.setText(L.season(s));
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.px(28), 0, Ui.px(28), 0);
            t.setFocusable(true);
            t.setClickable(true);
            t.setDefaultFocusHighlightEnabled(false);
            boolean sel = s == season;
            styleTab(t, false, sel);
            final int sn = s;
            t.setOnFocusChangeListener((v, has) -> {
                styleTab(t, has, sn == season);
                if (has && sn != season) { season = sn; buildEpisodes(null); refreshTabs(); }
            });
            t.setOnClickListener(v -> { View c = episodes.getChildAt(0); if (c != null) c.requestFocus(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.px(58));
            lp.rightMargin = Ui.px(14);
            tabs.addView(t, lp);
        }
    }

    private void refreshTabs() {
        int i = 0;
        for (Integer s : series.seasons.keySet()) {
            View v = tabs.getChildAt(i++);
            if (v instanceof TextView) styleTab((TextView) v, v.hasFocus(), s == season);
        }
    }

    private static void styleTab(TextView t, boolean focused, boolean selected) {
        t.setBackground(Ui.rounded(29, focused ? 0xFFFFFFFF : selected ? 0x40FFFFFF : 0x14FFFFFF, 0));
        t.setTextColor(focused ? Ui.DARK : selected ? 0xFFFFFFFF : Ui.INK_DIM);
        t.setShadowLayer(0, 0, 0, 0);
    }

    private void buildEpisodes(Catalog.Episode focusOn) { buildEpisodes(focusOn, true); }

    /** focusOn: kaydırılacak (takeFocus ise odaklanılacak) bölüm. */
    private void buildEpisodes(Catalog.Episode focusOn, boolean takeFocus) {
        episodes.removeAllViews();
        List<Catalog.Episode> list = series.seasons.get(season);
        if (list == null) return;
        View toFocus = null;
        for (Catalog.Episode e : list) {
            View card = episodeCard(e);
            episodes.addView(card);
            if (focusOn != null && focusOn.season == e.season && focusOn.number == e.number) toFocus = card;
        }
        if (toFocus != null) {
            final View f = toFocus;
            episodes.post(() -> {
                if (takeFocus) f.requestFocus();
                epScroll.smoothScrollTo(Math.max(0, f.getLeft() - Ui.px(96)), 0);
            });
        }
    }

    private View episodeCard(Catalog.Episode e) {
        FrameLayout card = new FrameLayout(this);
        card.setFocusable(true);
        card.setClickable(true);
        card.setDefaultFocusHighlightEnabled(false);
        card.setBackground(Ui.rounded(20, 0xFF16191E, 0));
        card.setOutlineProvider(round(20));
        card.setClipToOutline(true);
        boolean watched = progress.watched(e);
        float frac = progress.fraction(e);

        TextView num = Ui.text(this, Ui.sans700, 76, watched ? 0x59FFFFFF : 0xE6FFFFFF);
        num.setText(String.valueOf(e.number));
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL);
        nl.leftMargin = Ui.px(26);
        card.addView(num, nl);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.px(118), Ui.px(26), Ui.px(24), Ui.px(22));
        TextView t = Ui.text(this, Ui.sans700, 24, 0xFFFFFFFF);
        t.setText(L.episode(e.number));
        col.addView(t);
        TextView s = Ui.text(this, Ui.sans600, 18, e.finale ? Ui.RED : Ui.INK_DIM);
        s.setShadowLayer(0, 0, 0, 0);
        s.setText(e.finale ? L.t("SEZON FİNALİ", "SEASON FINALE") : L.season(e.season));
        s.setLetterSpacing(e.finale ? .12f : 0f);
        s.setPadding(0, Ui.px(8), 0, 0);
        col.addView(s);
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        if (watched) {
            TextView w = Ui.text(this, Ui.sans700, 17, Ui.GREEN);
            w.setText(L.t("İZLENDİ ✓", "WATCHED ✓"));
            w.setLetterSpacing(.14f);
            w.setShadowLayer(0, 0, 0, 0);
            col.addView(w);
        } else if (frac > 0) {
            LinearLayout track = new LinearLayout(this);
            track.setBackground(Ui.rounded(3, 0x2EFFFFFF, 0));
            View fill = new View(this);
            fill.setBackground(Ui.rounded(3, Ui.RED, 0));
            track.addView(fill, new LinearLayout.LayoutParams(0, -1, Math.max(.04f, frac)));
            track.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1f - Math.max(.04f, frac)));
            col.addView(track, new LinearLayout.LayoutParams(-1, Ui.px(5)));
        }
        card.addView(col, new FrameLayout.LayoutParams(-1, -1));

        View ring = new View(this);
        GradientDrawable rg = Ui.rounded(20, 0, 0);
        rg.setStroke(Ui.px(4), 0xFFFFFFFF);
        ring.setBackground(rg);
        ring.setVisibility(View.INVISIBLE);
        card.addView(ring, new FrameLayout.LayoutParams(-1, -1));

        card.setOnFocusChangeListener((v, has) -> {
            ring.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(160).start();
            v.setElevation(has ? Ui.px(20) : 0);
            if (has) {
                focusedEp = e;
                btnMark.setText(progress.watched(e) ? "✓   " + L.t(e.season + ". Sezon " + e.number + ". Bölüm izlendi", "Season " + e.season + ", Episode " + e.number + " watched")
                        : "✓   " + L.t(e.season + ". Sezon " + e.number + ". Bölüm'e kadar izlendi say", "Mark watched up to Season " + e.season + ", Episode " + e.number));
            }
        });
        card.setOnClickListener(v -> play(e, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(330), Ui.px(176));
        lp.rightMargin = Ui.px(22);
        card.setLayoutParams(lp);
        return card;
    }

    // ------------------------------------------------------------------ işlemler
    private void resume(boolean fromStart) {
        Catalog.Episode t = Catalog.resumeTarget(series, progress);
        if (t == null) { List<Catalog.Episode> a = series.all(); if (a.isEmpty()) return; t = a.get(0); fromStart = true; }
        play(t, fromStart);
    }

    private void markFocused() {
        Catalog.Episode e = focusedEp;
        if (e == null || progress.watched(e)) return;
        // Bu bölüm ve öncekiler (geçmişi eksik kalan diziler için tek basışta)
        for (Catalog.Episode x : series.all()) {
            if (!progress.watched(x))
                History.markWatched(this, null, x.page, series.name + " " + x.season + ".Sezon " + x.number + ".Bölüm");
            if (x == e) break;
        }
        progress = Catalog.progress(this, series);
        Catalog.Episode next = Catalog.nextAfter(this, e.page);
        fill();
        if (next != null && next.season != season) { season = next.season; buildTabs(); }
        buildEpisodes(next != null ? next : e);
    }

    private void toggleFav() {
        String page = series.page != null && !series.page.isEmpty() ? series.page : first();
        if (page == null) return;
        boolean added = Library.toggleFavorite(this, page, series.name, null);
        btnFav.setText(added ? L.t("✓   Favorilerde", "✓   In favourites") : L.t("♡   Favori", "♡   Favourite"));
    }

    private void play(Catalog.Episode e, boolean fromStart) {
        final int seq = ++loadSeq;
        loadingTitle.setText(series.name + "  ·  " + L.se(e.season, e.number));
        loadingText.setText(L.t("Video hazırlanıyor…  " + Library.host(e.page) + " sayfası açılıyor", "Preparing the video…  opening " + Library.host(e.page)));
        loading.setVisibility(View.VISIBLE);
        loading.requestFocus();
        grabber.start(e.page, new Grabber.Callback() {
            @Override public void ready(Intent player) {
                if (seq != loadSeq) return;
                hideLoading();
                startActivity(player.putExtra("fromStart", fromStart));
            }
            @Override public void failed(String why) {
                if (seq != loadSeq) return;
                loadingText.setText(why + L.t(".\nBu bölümü telefondan gönderin.", ".\nSend this episode from your phone."));
                loading.postDelayed(() -> { if (seq == loadSeq) hideLoading(); }, 4000);
            }
        });
    }

    private void hideLoading() {
        loadSeq++;
        loading.setVisibility(View.GONE);
        btnResume.requestFocus();
    }

    @Override
    // API 26–32 fallback. Android 13+ registers backAction with the platform dispatcher in onCreate.
    @android.annotation.SuppressLint("GestureBackNavigation")
    public void onBackPressed() { backAction(); }

    private void backAction() {
        if (loading != null && loading.getVisibility() == View.VISIBLE) {
            grabber.cancel();
            hideLoading();
            return;
        }
        startActivity(new Intent(this, ReadyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (loading != null && loading.getVisibility() == View.VISIBLE && !e.isSystem())
            return true;
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onStart() { super.onStart(); CastService.visibleScreens++; }

    @Override
    protected void onStop() {
        super.onStop();
        CastService.visibleScreens = Math.max(0, CastService.visibleScreens - 1);
        if (grabber != null) grabber.cancel();
        if (loading != null) loading.setVisibility(View.GONE);
    }

    @Override
    protected void onDestroy() {
        if (grabber != null) grabber.cancel();
        super.onDestroy();
    }
}
