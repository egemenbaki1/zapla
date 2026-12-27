package com.zapla.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zapla TV ana ekranı. Solda kumandayla gezilen menü (Ana Sayfa · Diziler · Favoriler · İzlenenler · Bağlantı · Çıkış),
 * sağda seçili bölümün rafları. Odaklanan kartın bilgisi ve işlemleri rafların üstündeki şeritte görünür.
 * Geri: içerikten menüye, menüden "çıkılsın mı?" sorusuna. Videolar telefonsuz açılır ({@link Grabber}).
 */
public class ReadyActivity extends Activity {
    static final String ACTION_RESUME = "com.zapla.tv.RESUME";
    static final String ACTION_PLAY_NEXT = "com.zapla.tv.PLAY_NEXT";
    /** Sedir rafından: yalnızca Zapla'nın kendi "kaldığın yerden" listesindeki sayfalar açılır. */
    static final String ACTION_OPEN = "com.zapla.tv.OPEN";
    /** Dışarıdan açılan video bitince/Geri'de Sedir'e dönülsün (bu ekran arkada kalmasın). */
    private boolean fromOutside;
    /** Oynatıcının istediği sıradaki bölüm (yalnızca uygulamanın kendisi açabilsin diye süreç içinde tutulur). */
    static volatile String allowedNext;
    /** Bilgisayardan gönderilen sayfa: yalnızca eşleşmiş PC'nin isteğiyle CastService açabilir. */
    static final String ACTION_SEND = "com.zapla.tv.SEND";
    static volatile String allowedSend;
    static volatile boolean visible;

    private static final int BG = 0xFF0A0B0E;
    private static final int NAV_W = 340, CX = 384;   // menü genişliği, içeriğin sol kenarı
    private static final String CONTINUE = "continue", NEXT = "next", FAV = "fav", DONE = "done", SERIES = "series", LATER = "later", MATCH = "match";
    /** The phone saved a page for later while Home is open: show it at once. Held here, the prefs keep only a weak reference. */
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener laterListener = (p, k) -> {
        if ("later".equals(k)) runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) { rebuild(); fetchLaterPosters(); } });
    };

    /** A page the phone just saved gets its poster now, not at the next visit (only pages still without one). */
    private void fetchLaterPosters() {
        final List<String> missing = new ArrayList<>();
        for (JSONObject l : Library.later(this)) {
            String p = l.optString("page");
            if (!p.isEmpty() && !Library.artFile(this, p).exists()) missing.add(p);
        }
        if (missing.isEmpty()) return;
        try {
            io.execute(() -> {
                for (String p : missing) {
                    if (Thread.currentThread().isInterrupted()) return;
                    Library.ensureArt(this, p);
                    if (Library.artFile(this, p).exists()) runOnUiThread(() -> updatePosters(p));
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException closing) { /* the screen is closing */ }
    }
    private static final int S_HOME = 0, S_SERIES = 1, S_FILMS = 2, S_FAVS = 3, S_DONE = 4, S_CONNECT = 5, S_EXIT = 6;
    private static String[] nav() { return new String[]{L.t("⌂    Ana Sayfa", "⌂    Home"), L.t("▤    Diziler", "▤    Series"), L.t("▶    Filmler", "▶    Films"), L.t("♡    Favoriler", "♡    Favourites"), L.t("✓    İzlenenler", "✓    Watched"), L.t("⇄    Bağlantı", "⇄    Connect"), L.t("✕    Çıkış", "✕    Exit")}; }
    private static String[] titles() { return new String[]{L.t("Ana Sayfa", "Home"), L.t("Diziler", "Series"), L.t("Filmler", "Films"), L.t("Favoriler", "Favourites"), L.t("İzlenenler", "Watched"), L.t("Bağlantı", "Connect"), ""}; }

    /** Raftaki bir video ya da dizi. */
    private static final class Entry {
        String kind, page, title, key, seriesKey;
        long pos, dur;
        boolean done, started;
        JSONObject history, extras;
        Library.Name name;
        String matchKind;   // MATCH cards: the TitleParser kind and year TMDB was asked with
        int matchYear;

        String id() { return kind + "|" + (key != null ? key : page); }
    }

    private FrameLayout root, loading, dialog;
    private LinearLayout nav, content, info, buttons, rails, pairPanel, codeRow, connectPanel;
    private final List<TextView> navItems = new ArrayList<>();
    private int section = S_HOME;
    private ImageView backdrop, backdrop2;
    private Ambient ambient;
    private String heroShownId;   // the card the info strip last described: a new one slides in
    private TextView sectionTitle, sectionSub, statusText, eyebrow, infoTitle, infoEpisode, infoMeta, infoRemain;
    private LinearLayout infoProgress;
    private View infoFill, infoRest;
    private TextView btnPlay, btnEpisodes, btnRestart, btnFav, btnWatched, btnMatch, btnRemove, dlgExit, dlgStay;
    private TextView loadingTitle, loadingText;
    private ScrollView railScroll;
    private String pendingSeries;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Map<String, List<ImageView>> posterViews = new HashMap<>();
    private final Map<String, Entry> byId = new LinkedHashMap<>();
    private final List<Entry> nextEps = new ArrayList<>();
    private final List<Entry> pcEntries = new ArrayList<>();
    private String pcSig = "";

    /** "Bilgisayarım": bilgisayardaki film sunucusundan liste (kapalıysa raf görünmez). */
    private void loadPc() {
        io.execute(() -> {
            List<PcFiles.Film> films = PcFiles.list(this);
            StringBuilder sig = new StringBuilder();
            List<Entry> out = new ArrayList<>();
            for (PcFiles.Film f : films) {
                sig.append(f.url).append('|');
                Entry e = new Entry();
                e.kind = "pc";
                e.page = "";
                e.key = f.url;
                e.title = f.name;
                e.name = Library.parse(f.name);
                try {
                    JSONObject h = new JSONObject().put("title", f.name).put("extras", new JSONObject()
                            .put("url", f.url).put("title", f.name).put("page", f.url));
                    JSONObject old = null;
                    for (JSONObject x : History.list(this)) {
                        JSONObject ex = x.optJSONObject("extras");
                        if (ex != null && f.url.equals(ex.optString("page"))) { old = x; break; }
                    }
                    if (old != null) { e.pos = old.optLong("pos"); e.dur = old.optLong("dur"); e.done = old.optBoolean("done"); }
                    e.history = h;
                    e.extras = h.getJSONObject("extras");
                } catch (Exception ignored) { }
                out.add(e);
            }
            final String sg = sig.toString();
            android.util.Log.i("Zapla", "Bilgisayarım: " + out.size() + " film");
            runOnUiThread(() -> {
                if (sg.equals(pcSig)) return;
                pcSig = sg;
                pcEntries.clear();
                pcEntries.addAll(out);
                if (section == S_HOME) rebuild();
            });
        });
    }
    private Entry heroEntry;
    private String focusedId;
    private Grabber grabber;
    private int loadSeq;
    private boolean openingSettings, exiting, suppressNavFocus, pendingContentFocus;
    /** Oynatıcı / dizi ekranı buradan açıldı: Geri ile bu ekrana dönülsün diye kapanma. */
    private boolean internalLaunch;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LocalNet.ask(this);   // Android 17, target 37: the phone's connections to the TV need it
        getSharedPreferences("library", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(laterListener);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::backAction);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Ui.init(this, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));
        CastService.start(this);
        WatchNextSync.later(this);
        int restored = Backup.restorePending(this);   // zapla-backup.json left in Zapla's folder (moving to a new TV)
        if (restored > 0) Guide.toast(this, L.t("Yedek geri yüklendi", "Backup restored"), android.widget.Toast.LENGTH_LONG);
        NewEpisodes.schedule(this);
        if (getIntent() != null && getIntent().getBooleanExtra("noticetest", false))
            Notice.show(this, "WhatsApp", L.t("Deneme bildirimi", "Test notification"), L.t("Telefona gelen bildirimler TV'de böyle görünür.", "Notifications from your phone look like this on the TV."));
        if (History.dropTestEntries(this)) Catalog.drop(this, "ddizi.tel");   // tek seferlik: deneme kayıtları

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        grabber = new Grabber(this, root);

        // ---- arka plan: odaklanan içeriğin afişi (bulanık), yalnızca bilgi şeridinin arkasında
        FrameLayout backBox = new FrameLayout(this);
        backBox.setClipToOutline(true);
        backBox.setOutlineProvider(ViewOutlineProvider.BOUNDS);
        // one background each: no offscreen layer needed while their alpha fades (a plain View would get one, full screen)
        View room = new View(this) { @Override public boolean hasOverlappingRendering() { return false; } };
        View room2 = new View(this) { @Override public boolean hasOverlappingRendering() { return false; } };
        backdrop = new ImageView(this);
        backdrop2 = new ImageView(this);
        for (ImageView v : new ImageView[]{backdrop, backdrop2}) {
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (android.os.Build.VERSION.SDK_INT >= 31)
                v.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(Ui.px(70), Ui.px(70), android.graphics.Shader.TileMode.CLAMP));
            backBox.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
        ambient = new Ambient(backdrop, backdrop2, .45f, room, room2);
        root.addView(backBox, at(1000, 0, 920, 520));
        View fadeL = new View(this);
        fadeL.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{BG, 0xCC0A0B0E, 0x000A0B0E}));
        root.addView(fadeL, at(1000, 0, 920, 520));
        View fadeB = new View(this);
        fadeB.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000A0B0E, BG}));
        root.addView(fadeB, at(1000, 300, 920, 220));
        // ambiyans: the room's light in the poster's colour. Over the picture and its fades (under them, the fades'
        // page-coloured edges drew a dark box in the lit room), under the text, the menu and the cards.
        root.addView(room, new FrameLayout.LayoutParams(-1, -1));
        root.addView(room2, new FrameLayout.LayoutParams(-1, -1));
        // the status line (dim text) sits over the picture's top edge: a bright poster left it at 3.8:1 even before the
        // light; this shade keeps it readable over any picture and light (Ambient.TOP_SHADE)
        View topShade = new View(this);
        topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, Ambient.TOP_SHADE));
        root.addView(topShade, at(NAV_W, 0, 1920 - NAV_W, 170));   // full width: a box edge at x 1000 showed in the light

        buildNav();
        buildContent();
        buildPairPanel();
        buildLoading();
        buildDialog();

        setContentView(root);

        Guide.attach(this);   // spoken guide (off unless turned on)
        restorePlace();
        handleResume(getIntent());
    }

    // ------------------------------------------------------------------ yer hafızası
    /** Leaving Zapla closes this screen; the section and the card in focus are kept so coming back lands there. */
    private static final long PLACE_TTL = 12 * 60 * 60 * 1000L;

    private void savePlace() {
        getSharedPreferences("place", MODE_PRIVATE).edit()
                .putInt("section", section).putString("focus", focusedId)
                .putLong("at", exiting ? 0 : System.currentTimeMillis()).apply();   // "Çıkış" starts fresh next time
    }

    private void restorePlace() {
        android.content.SharedPreferences sp = getSharedPreferences("place", MODE_PRIVATE);
        if (System.currentTimeMillis() - sp.getLong("at", 0) > PLACE_TTL) return;
        int s = sp.getInt("section", S_HOME);
        if (s < 0 || s >= navItems.size()) return;
        section = s;
        focusedId = sp.getString("focus", null);
        styleNav();
    }

    // ------------------------------------------------------------------ yerleşim
    private void buildNav() {
        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(Ui.px(40), Ui.px(56), Ui.px(28), Ui.px(48));
        nav.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF101216, 0xFF0C0D10}));
        nav.setClipChildren(false);
        TextView brand = Ui.text(this, Ui.sans700, 26, 0xFFFFFFFF);
        brand.setText(Ui.BRAND.toUpperCase(new java.util.Locale("tr", "TR")));
        brand.setLetterSpacing(.34f);
        brand.setPadding(Ui.px(22), 0, 0, Ui.px(70));
        nav.addView(brand);
        String[] NAV = nav();
        for (int i = 0; i < NAV.length; i++) {
            if (i == S_EXIT) nav.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));   // Çıkış en altta
            final int idx = i;
            TextView t = Ui.text(this, Ui.sans700, 25, Ui.INK_DIM);
            t.setText(NAV[i]);
            t.setContentDescription(Spoken.nav(NAV[i]));   // a screen reader says the word, not the symbol
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setSingleLine(true);
            t.setPadding(Ui.px(24), 0, Ui.px(16), 0);
            t.setFocusable(true);
            t.setClickable(true);
            t.setDefaultFocusHighlightEnabled(false);
            t.setOnFocusChangeListener((v, has) -> {
                styleNav();
                if (!suppressNavFocus && has && idx != S_EXIT && idx != section) selectSection(idx, false);
                if (has) showSectionInfo();
            });
            t.setOnClickListener(v -> {
                if (idx == S_EXIT) showExitDialog();
                else focusContent();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.px(68));
            lp.bottomMargin = Ui.px(8);
            nav.addView(t, lp);
            navItems.add(t);
        }
        root.addView(nav, new FrameLayout.LayoutParams(Ui.px(NAV_W), -1));
        styleNav();
    }

    private void styleNav() {
        for (int i = 0; i < navItems.size(); i++) {
            TextView t = navItems.get(i);
            boolean f = t.hasFocus(), sel = i == section;
            t.setBackground(f ? Ui.rounded(34, 0xFFFFFFFF, 0) : sel ? Ui.rounded(34, 0x1FFFFFFF, 0) : null);
            t.setTextColor(f ? Ui.DARK : sel ? 0xFFFFFFFF : Ui.INK_DIM);
            t.setShadowLayer(0, 0, 0, 0);
        }
    }

    private void buildContent() {
        // başlık + bağlantı durumu
        sectionTitle = Ui.text(this, Ui.sans700, 52, 0xFFFFFFFF);
        root.addView(sectionTitle, at(CX, 50, 900, 72));
        statusText = Ui.text(this, Ui.sans600, 20, Ui.INK_DIM);
        statusText.setShadowLayer(0, 0, 0, 0);
        statusText.setGravity(Gravity.END);
        root.addView(statusText, at(1100, 72, 724, 36));
        View led = Ui.led(this, Ui.GREEN, 12);
        root.addView(led, at(1832, 82, 12, 12));

        // bilgi şeridi: odaklanan içerik ya da bölüm açıklaması
        info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        eyebrow = Ui.text(this, Ui.sans700, 18, Ui.RED);
        eyebrow.setLetterSpacing(.22f);
        eyebrow.setShadowLayer(0, 0, 0, 0);
        info.addView(eyebrow);
        infoTitle = Ui.text(this, Ui.sans700, 44, 0xFFFFFFFF);
        infoTitle.setSingleLine(true);
        infoTitle.setEllipsize(TextUtils.TruncateAt.END);
        infoTitle.setPadding(0, Ui.px(10), 0, 0);
        info.addView(infoTitle);
        infoEpisode = Ui.text(this, Ui.sans600, 25, Ui.INK);
        infoEpisode.setSingleLine(true);
        infoEpisode.setEllipsize(TextUtils.TruncateAt.END);
        infoEpisode.setPadding(0, Ui.px(8), 0, 0);
        info.addView(infoEpisode);
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        infoMeta = Ui.text(this, Ui.sans500, 21, Ui.INK_DIM);
        infoMeta.setShadowLayer(0, 0, 0, 0);
        metaRow.addView(infoMeta);
        infoProgress = new LinearLayout(this);
        infoProgress.setBackground(Ui.rounded(3, 0x33FFFFFF, 0));
        infoFill = new View(this);
        infoFill.setBackground(Ui.rounded(3, Ui.RED, 0));
        infoRest = new View(this);
        infoProgress.addView(infoFill, new LinearLayout.LayoutParams(0, -1, 0f));
        infoProgress.addView(infoRest, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(Ui.px(260), Ui.px(5));
        pl.leftMargin = Ui.px(24);
        metaRow.addView(infoProgress, pl);
        infoRemain = Ui.text(this, Ui.sans600, 20, Ui.INK);
        infoRemain.setPadding(Ui.px(14), 0, 0, 0);
        metaRow.addView(infoRemain);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, -2);
        ml.topMargin = Ui.px(10);
        info.addView(metaRow, ml);

        buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        btnPlay = button(L.t("▶   Oynat", "▶   Play"), v -> { if (heroEntry != null) play(heroEntry, false); });
        btnEpisodes = button(L.t("☰   Bölümler", "☰   Episodes"), v -> openSeries(heroEntry));
        btnRestart = button(L.t("↺   Baştan", "↺   From the start"), v -> { if (heroEntry != null) play(heroEntry, true); });
        btnFav = button(L.t("♡   Favori", "♡   Favourite"), v -> toggleFav());
        btnWatched = button(L.t("✓   İzlendi say", "✓   Mark as watched"), v -> markWatched());
        btnMatch = button(L.t("✎   Eşleşmeyi düzelt", "✎   Fix the match"), v -> fixFilmMatch());
        btnRemove = button(L.t("Kaldır", "Remove"), v -> removeHero());
        for (TextView b : new TextView[]{btnPlay, btnEpisodes, btnRestart, btnFav, btnWatched, btnMatch, btnRemove}) buttons.addView(b);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.topMargin = Ui.px(22);
        info.addView(buttons, bl);
        FrameLayout.LayoutParams il = at(CX, 150, 1500, 300);
        root.addView(info, il);

        // raflar: odaklanan raf her zaman görünür alanın üstüne hizalanır (üst üste binme olmaz)
        railScroll = new ScrollView(this);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.setFocusable(false);
        railScroll.setSmoothScrollingEnabled(true);
        railScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        rails = new LinearLayout(this);
        rails.setOrientation(LinearLayout.VERTICAL);
        rails.setClipChildren(false);
        rails.setClipToPadding(false);
        rails.setPadding(0, 0, 0, Ui.px(420));
        railScroll.addView(rails);
        root.addView(railScroll, at(NAV_W, 470, 1920 - NAV_W, 610));

        // bağlantı bölümü
        connectPanel = new LinearLayout(this);
        connectPanel.setOrientation(LinearLayout.VERTICAL);
        connectPanel.setVisibility(View.GONE);
        root.addView(connectPanel, at(CX, 470, 1400, 560));
        content = new LinearLayout(this);   // (yalnızca odak engeli için işaret)
    }

    private void buildPairPanel() {
        pairPanel = new LinearLayout(this);
        pairPanel.setOrientation(LinearLayout.VERTICAL);
        pairPanel.setPadding(Ui.px(44), Ui.px(36), Ui.px(44), Ui.px(40));
        pairPanel.setBackground(Ui.rounded(28, 0xF2161A1F, 0x33FFFFFF));
        pairPanel.setElevation(Ui.px(30));
        TextView ph = Ui.text(this, Ui.sans700, 20, Ui.GREEN);
        ph.setText(L.t("TELEFONLA EŞLEŞTİR", "PAIR WITH YOUR PHONE"));
        ph.setLetterSpacing(.2f);
        ph.setShadowLayer(0, 0, 0, 0);
        pairPanel.addView(ph);
        TextView pt = Ui.text(this, Ui.sans600, 28, Ui.INK);
        pt.setText(L.t("Bu kodu telefona ya da bilgisayara girin:", "Enter this code on your phone or computer:"));
        pt.setPadding(0, Ui.px(14), 0, Ui.px(22));
        pairPanel.addView(pt);
        codeRow = new LinearLayout(this);
        pairPanel.addView(codeRow);
        pairPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        pp.setMargins(0, Ui.px(130), Ui.px(96), 0);
        root.addView(pairPanel, pp);
    }

    private void buildLoading() {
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
        loadingTitle.setMaxLines(2);
        loadingTitle.setEllipsize(TextUtils.TruncateAt.END);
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
    }

    private void buildDialog() {
        dialog = new FrameLayout(this);
        dialog.setBackgroundColor(0xD9000000);
        dialog.setClickable(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.px(64), Ui.px(52), Ui.px(64), Ui.px(52));
        box.setBackground(Ui.rounded(32, 0xFF15181D, 0x26FFFFFF));
        TextView q = Ui.text(this, Ui.sans700, 40, 0xFFFFFFFF);
        q.setText(L.t(Ui.BRAND + "'den çıkılsın mı?", "Exit " + Ui.BRAND + "?"));
        box.addView(q);
        TextView d = Ui.text(this, Ui.sans500, 23, Ui.INK_DIM);
        d.setShadowLayer(0, 0, 0, 0);
        d.setGravity(Gravity.CENTER);
        d.setText(L.t("Uygulama kapanır; telefondan yayın için yeniden açmanız gerekir.", "The app closes; open it again to cast from your phone."));
        d.setPadding(0, Ui.px(14), 0, Ui.px(36));
        box.addView(d);
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        dlgExit = button(L.t("✕   Çık", "✕   Exit"), v -> exitApp());
        dlgStay = button(L.t("Vazgeç", "Cancel"), v -> hideExitDialog());
        row.addView(dlgExit);
        row.addView(dlgStay);
        box.addView(row);
        dialog.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        dialog.setVisibility(View.GONE);
        root.addView(dialog, new FrameLayout.LayoutParams(-1, -1));
    }

    // ------------------------------------------------------------------ yardımcılar
    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.px(w), Ui.px(h));
        lp.leftMargin = Ui.px(x);
        lp.topMargin = Ui.px(y);
        return lp;
    }

    private static ViewOutlineProvider roundOutline(float r) {
        return new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.px(r)); }
        };
    }

    private TextView button(String text, View.OnClickListener l) {
        TextView b = Ui.text(this, Ui.sans700, 22, Ui.INK);
        b.setText(text);
        Spoken.follow(b);   // a screen reader says "Play", not "▶ Play"
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(Ui.px(28), 0, Ui.px(28), 0);
        b.setFocusable(true);
        b.setClickable(true);
        b.setDefaultFocusHighlightEnabled(false);
        b.setOnClickListener(l);
        b.setOnFocusChangeListener((v, has) -> {
            pill(b, has);
            v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(150).start();
        });
        pill(b, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.px(60));
        lp.rightMargin = Ui.px(16);
        b.setLayoutParams(lp);
        return b;
    }

    private static void pill(TextView b, boolean focused) {
        b.setBackground(Ui.rounded(30, focused ? 0xFFFFFFFF : 0x24FFFFFF, focused ? 0 : 0x1FFFFFFF));
        b.setTextColor(focused ? Ui.DARK : Ui.INK);
        b.setShadowLayer(0, 0, 0, 0);
    }

    static int tint(String s) {   // also the series page's light without a poster
        int h = Math.abs((s == null ? "" : s).hashCode());
        return android.graphics.Color.HSVToColor(new float[]{h % 360, .55f, .42f});
    }

    private static String initial(String s) {
        if (s == null || s.trim().isEmpty()) return "S";
        return s.trim().substring(0, 1).toUpperCase(new java.util.Locale("tr"));
    }

    private boolean inNav(View v) {
        while (v != null) {
            if (v == nav) return true;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    // ------------------------------------------------------------------ yaşam döngüsü
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleResume(intent);
    }

    /** Sedir'daki "İzlemeye devam et" kartı ya da oynatıcının "Sıradaki bölüm" isteği. */
    private void handleResume(Intent i) {
        if (i != null && BuildConfig.DEBUG && i.getBooleanExtra("clipcheck", false)) {   // adb: focus clipping check
            i.removeExtra("clipcheck");
            ClipCheck.run(this, root);
            return;
        }
        // set the language from outside (tests, support): extra "lang" = "tr", "en" or "system"
        if (i != null && i.hasExtra("lang")) {
            String tag = i.getStringExtra("lang");
            i.removeExtra("lang");
            if ("system".equals(tag)) tag = "";
            if (tag != null && (tag.isEmpty() || Lang.translated(tag))) { Lang.set(this, tag); return; }
        }
        if (i != null && "com.zapla.tv.CATALOG".equals(i.getAction())) {
            selectSection(sectionForKind(i.getStringExtra("kind")), true);
            return;
        }
        if (i != null && ACTION_OPEN.equals(i.getAction())) {
            String page = i.getStringExtra("page");
            if (page == null || !Shelf.contains(this, page)) return;
            Entry e = null;
            for (JSONObject h : History.list(this)) {
                JSONObject ex = h.optJSONObject("extras");
                if (ex != null && Catalog.pathOf(ex.optString("page")).equals(Catalog.pathOf(page))) { e = fromHistory(h); break; }
            }
            if (e == null) {
                e = new Entry();
                e.kind = NEXT;
                e.page = page;
                e.title = i.getStringExtra("title");
                e.name = Library.parse(e.title);
            }
            fromOutside = true;
            play(e, false);
            return;
        }
        if (i != null && ACTION_SEND.equals(i.getAction())) {   // bilgisayardan gönderilen sayfa (CastService /send)
            String page = i.getStringExtra("page");
            if (page == null || !page.equals(allowedSend)) return;
            allowedSend = null;
            Entry e = new Entry();
            e.kind = NEXT;
            e.page = page;
            e.title = i.getStringExtra("title");
            e.name = Library.parse(e.title);
            if (e.name.show.isEmpty()) e.name.show = Library.host(page);
            fromOutside = true;
            play(e, false);
            return;
        }
        if (i != null && ACTION_PLAY_NEXT.equals(i.getAction())) {
            String page = i.getStringExtra("page");
            if (page == null || !page.equals(allowedNext)) return;
            allowedNext = null;
            Entry e = new Entry();
            e.kind = NEXT;
            e.page = page;
            e.title = i.getStringExtra("title");
            e.name = Library.parse(e.title);
            play(e, false);
            return;
        }
        if (i == null || !ACTION_RESUME.equals(i.getAction())) return;
        String t = i.getStringExtra("title");
        for (JSONObject h : History.list(this))
            if (h.optString("title").equals(t)) { play(fromHistory(h), false); return; }
    }

    @Override
    protected void onStart() {
        super.onStart();
        CastService.visibleScreens++;
        visible = true;
        CastService.pairListener = this::showPairing;
    }

    @Override
    protected void onStop() {
        super.onStop();
        CastService.visibleScreens = Math.max(0, CastService.visibleScreens - 1);
        visible = false;
        CastService.pairListener = null;
        grabber.cancel();
        hideLoading();
        if (!openingSettings && !internalLaunch && !isFinishing() && !isChangingConfigurations()) { savePlace(); finish(); }   // not while recreating for a language change
        if (!openingSettings && !internalLaunch && !exiting) CastService.idle(this);
        openingSettings = false;
    }

    @Override
    protected void onDestroy() {
        getSharedPreferences("library", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(laterListener);
        ambient.release();
        grabber.cancel();
        io.shutdownNow();
        super.onDestroy();
    }

    private boolean firstResume = true;

    @Override
    protected void onResume() {
        super.onResume();
        internalLaunch = false;
        String ip = wifiIp();
        statusText.setText(ip == null ? L.t("Ağ bağlantısı yok", "No network") : L.t("HAZIR   ·   ", "READY   ·   ") + CastService.deviceName(this) + "   ·   " + ip);
        showPairing();
        rebuild();
        refreshInBackground();
        if (firstResume) {
            firstResume = false;
            // Açılışta odak menüde; kaldığı kart hatırlanıyorsa rebuild() oraya götürür
            if (!pendingContentFocus) {
                navItems.get(section).post(() -> {
                    if (getCurrentFocus() == null || (focusedId == null && !inNav(getCurrentFocus())))
                        navItems.get(section).requestFocus();
                });
            }
        }
    }

    // ------------------------------------------------------------------ kumanda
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
        if (dialog.getVisibility() == View.VISIBLE) { hideExitDialog(); return; }
        View f = getCurrentFocus();
        if (f != null && !inNav(f)) navItems.get(section).requestFocus();
        else showExitDialog();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        // Let Activity dispatch legacy Back events, including while a dialog is visible.
        if (e.isSystem()) return super.dispatchKeyEvent(e);
        if (loading.getVisibility() == View.VISIBLE) return true;
        if (dialog.getVisibility() == View.VISIBLE) {
            View f = getCurrentFocus();
            if (e.getAction() == KeyEvent.ACTION_DOWN && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
            if (e.getAction() == KeyEvent.ACTION_DOWN && k == KeyEvent.KEYCODE_DPAD_LEFT) { dlgExit.requestFocus(); return true; }
            if (e.getAction() == KeyEvent.ACTION_DOWN && k == KeyEvent.KEYCODE_DPAD_RIGHT) { dlgStay.requestFocus(); return true; }
            if (f != dlgExit && f != dlgStay) dlgStay.requestFocus();
            return super.dispatchKeyEvent(e);
        }
        View f = getCurrentFocus();
        if (e.getAction() == KeyEvent.ACTION_DOWN && f != null && inNav(f) && k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            focusContent();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Maps a CATALOG intent's "kind" extra to a section index. */
    static int sectionForKind(String kind) {
        if (TitleParser.SERIES.equals(kind)) return S_SERIES;
        if (TitleParser.FILM.equals(kind) || TitleParser.OTHER.equals(kind)) return S_FILMS;
        return S_HOME;
    }

    /** Menüden sağa: seçili bölümün ilk kartı (yoksa ilk düğme). */
    private void focusContent() {
        View target = null;
        if (section == S_CONNECT) target = firstFocusable(connectPanel);
        else {
            target = focusedId != null ? rails.findViewWithTag(focusedId) : null;
            if (target == null) target = firstFocusable(rails);
        }
        if (target != null) target.requestFocus();
        else if (section >= 0 && section < navItems.size()) navItems.get(section).requestFocus();
    }

    private static View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            if (c.isFocusable() && !(c instanceof ViewGroup && ((ViewGroup) c).getChildCount() > 0 && !(c instanceof FrameLayout))) return c;
            if (c instanceof ViewGroup) { View x = firstFocusable((ViewGroup) c); if (x != null) return x; }
        }
        return null;
    }

    private void selectSection(int s, boolean focus) {
        section = s;
        focusedId = null;
        pendingContentFocus = focus;
        styleNav();
        rebuild();
        if (focus) {
            if (s >= 0 && s < navItems.size()) navItems.get(s).requestFocus();
            rails.post(() -> {
                if (!pendingContentFocus) return;
                pendingContentFocus = false;
                focusContent();
            });
        }
    }

    // ------------------------------------------------------------------ çıkış
    private void showExitDialog() {
        dialog.setVisibility(View.VISIBLE);
        dialog.setAlpha(0f);
        dialog.animate().alpha(1f).setDuration(180).start();
        nav.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        railScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        buttons.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        dlgStay.requestFocus();
    }

    private void hideExitDialog() {
        dialog.setVisibility(View.GONE);
        nav.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        railScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        buttons.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        navItems.get(S_EXIT).requestFocus();
    }

    /** Uygulamayı tamamen kapatır: yayın alıcısı da durur. */
    private void exitApp() {
        exiting = true;
        grabber.cancel();
        try { stopService(new Intent(this, CastService.class)); } catch (Exception ignored) { }
        finishAndRemoveTask();
    }

    // ------------------------------------------------------------------ veri
    private Entry fromHistory(JSONObject h) {
        Entry e = new Entry();
        e.history = h;
        e.extras = h.optJSONObject("extras");
        e.page = e.extras == null ? "" : e.extras.optString("page");
        e.title = h.optString("title");
        e.key = History.keyOf(h);
        e.pos = h.optLong("pos");
        e.dur = h.optLong("dur");
        // jeneriğe gelmiş (≥ %90) video da izlenmiş sayılır
        e.done = h.optBoolean("done") || (e.dur > 0 && e.pos >= e.dur * 0.9);
        e.kind = e.done ? DONE : CONTINUE;
        e.name = Library.parse(e.title);
        return e;
    }

    /** Dizinin kataloğuna göre bu bölüm "devam et"te gösterilmeli mi (dizi bittiyse ya da sonraki bölümler izlendiyse hayır). */
    private boolean stillCurrent(Entry e) {
        String sk = Library.seriesKey(e.page);
        Catalog.Series cs = sk == null ? null : Catalog.get(this, sk);
        if (cs == null) return true;
        Catalog.Episode t = Catalog.resumeTarget(cs, Catalog.progress(this, cs));
        return t != null && Catalog.pathOf(t.page).equals(Catalog.pathOf(e.page));
    }

    private void rebuild() {
        List<Entry> cont = new ArrayList<>(), done = new ArrayList<>(), favs = new ArrayList<>();
        Map<String, Entry> latestByPage = new HashMap<>();
        Set<String> seriesSeen = new HashSet<>();
        final Map<String, Integer> watchRank = new HashMap<>();   // series key (or page) → place in history, 0 = newest
        for (JSONObject h : History.list(this)) {
            Entry e = fromHistory(h);
            String rk = Library.seriesKey(e.page);
            if (rk == null) rk = e.page;
            if (!watchRank.containsKey(rk)) watchRank.put(rk, watchRank.size());
            if (!e.page.isEmpty() && !latestByPage.containsKey(e.page)) latestByPage.put(e.page, e);
            String sk = Library.seriesKey(e.page);
            boolean newest = sk == null || seriesSeen.add(sk);   // dizide yalnızca en son bölüm
            if (e.done) done.add(e);
            else if (newest && stillCurrent(e)) cont.add(e);
        }
        // saved on the phone for later: until it is played (then it is in the history and leaves this list)
        List<Entry> later = new ArrayList<>();
        for (JSONObject o : Library.later(this)) {
            String pg = o.optString("page");
            if (latestByPage.containsKey(pg)) { Library.removeLater(this, pg); continue; }
            Entry e = new Entry();
            e.kind = LATER;
            e.page = pg;
            e.title = o.optString("title");
            if (e.title.isEmpty()) e.title = Library.host(pg);
            e.name = Library.parse(e.title);
            later.add(e);
        }
        for (JSONObject f : Library.favorites(this)) {
            Entry e = new Entry();
            e.kind = FAV;
            e.page = f.optString("page");
            e.title = f.optString("title");
            e.extras = f.optJSONObject("extras");
            Entry h = latestByPage.get(e.page);
            if (h != null) { e.pos = h.pos; e.dur = h.dur; e.done = h.done; e.history = h.history; e.key = h.key; }
            e.name = Library.parse(e.title);
            favs.add(e);
        }

        View focused = getCurrentFocus();
        boolean focusOnButtons = focused != null && focused.getParent() == buttons;
        String keep = focusedId;
        boolean focusInNav = focused != null ? inNav(focused) : keep == null;   // nothing focused yet (back from a screen): go back to the card
        boolean focusInRails = focused != null && !focusOnButtons && !focusInNav;
        boolean wasSuppress = suppressNavFocus;
        suppressNavFocus = true;
        if (focusInRails) {
            // Removing the focused card from rails must not drop focus onto navItems.get(0) and revert section to Home
            nav.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            buttons.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        try {
            rails.removeAllViews();
            posterViews.clear();
            byId.clear();
            String[] TITLES = titles();
            sectionTitle.setText(TITLES[Math.min(section, TITLES.length - 1)]);
            connectPanel.setVisibility(section == S_CONNECT ? View.VISIBLE : View.GONE);
            railScroll.setVisibility(section == S_CONNECT ? View.GONE : View.VISIBLE);
            switch (section) {
                case S_HOME:
                    // one card per series: the half-watched episode, or the next one once it is finished
                    addRail(L.t("İzlemeye devam et", "Continue watching"), UpNext.merge(cont, nextEps, x -> Library.seriesKey(x.page), x -> {
                        String rk = Library.seriesKey(x.page);
                        Integer r = watchRank.get(rk != null ? rk : x.page);
                        return r == null ? Integer.MAX_VALUE : r;
                    }));
                    addRail(L.t("Telefondan gelenler", "Sent from your phone"), later);
                    addRail(L.t("Dizilerim", "My series"), seriesEntries());
                    addRail(L.t("Favoriler", "Favourites"), favs);
                    addRail(L.t("Bilgisayarım", "My computer"), pcEntries);
                    addRail(L.t("Son izlenenler", "Recently watched"), done.size() > 12 ? done.subList(0, 12) : done);
                    addRail(L.t("Eşleşme bekleyenler", "Waiting for a match"), unmatched());
                    break;
                case S_SERIES:
                    addRail(L.t("Dizilerim", "My series"), seriesEntries());
                    addRail(L.t("Sıradaki bölümler", "Next episodes"), nextEps);
                    break;
                case S_FILMS: addFilmRails(); break;
                case S_FAVS: addRail(L.t("Favoriler", "Favourites"), favs); break;
                case S_DONE: addRail(L.t("İzlenenler", "Watched"), done); break;
                case S_CONNECT: buildConnect(); break;
            }
            if (byId.isEmpty() && section != S_CONNECT) addEmpty();
        } finally {
            if (focusInRails) {
                nav.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                buttons.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            }
            suppressNavFocus = wasSuppress;
        }

        if (pendingSeries != null) {
            for (Entry n : nextEps) {
                if (!pendingSeries.equals(Library.seriesKey(n.page)) || !byId.containsKey(n.id())) continue;
                pendingSeries = null;
                focusedId = n.id();
                showHero(n);
                btnWatched.requestFocus();
                return;
            }
        }
        Entry target = keep != null ? byId.get(keep) : null;
        if (target != null) showHero(target);
        else if (focusInNav || byId.isEmpty()) showSectionInfo();
        if (focusOnButtons || focusInNav || pendingContentFocus) return;
        if (target == null) {
            if (focusInRails && section >= 0 && section < navItems.size()) navItems.get(section).requestFocus();
            return;
        }
        final String tid = target.id();
        rails.post(() -> {
            View card = rails.findViewWithTag(tid);
            if (card != null) card.requestFocus();
            else if (section >= 0 && section < navItems.size()) navItems.get(section).requestFocus();
        });
    }

    /** Series and films TMDB found nothing for: no poster, no genre. One press opens "Fix the match". */
    private List<Entry> unmatched() {
        List<Entry> out = new ArrayList<>();
        if (!Tmdb.enabled(this)) return out;
        for (Catalog.Series cs : Catalog.all(this)) {
            if (cs.name == null || cs.name.isEmpty() || !Tmdb.unmatched(this, TitleParser.SERIES, cs.name, 0)) continue;
            out.add(matchEntry(TitleParser.SERIES, cs.name, 0, cs.key, cs.all().isEmpty() ? "" : cs.all().get(0).page));
        }
        for (Index.Show s : Index.shows(this, TitleParser.FILM)) {
            if (s.name == null || s.name.isEmpty() || !Tmdb.unmatched(this, TitleParser.FILM, s.name, s.year)) continue;
            out.add(matchEntry(TitleParser.FILM, s.name, s.year, s.key, s.items.get(0).optString("page")));
        }
        return out;
    }

    private static Entry matchEntry(String kind, String show, int year, String key, String page) {
        Entry e = new Entry();
        e.kind = MATCH;
        e.key = kind + ":" + key;
        e.page = page;
        e.title = show;
        e.name = new Library.Name();
        e.name.show = show;
        e.name.episode = TitleParser.SERIES.equals(kind) ? L.t("Dizi", "Series") : year > 0 ? L.t("Film · ", "Film · ") + year : L.t("Film", "Film");
        e.matchKind = kind;
        e.matchYear = year;
        return e;
    }

    private void fixMatch(Entry e) {
        MatchFixer.start(this, e.matchKind, e.name.show, e.matchYear, () -> {
            rebuild();
            if (heroEntry == null || byId.containsKey(heroEntry.id())) return;
            // the card left its rail (matched now): the hero would keep describing it, so move to the first card
            rails.postDelayed(() -> {   // after the dialog has gone and handed focus back (to the card that no longer exists)
                if (isFinishing()) return;
                View first = firstCard(rails);
                if (first != null) first.requestFocus();
                else showSectionInfo();
            }, 300);
        });
    }

    private static View firstCard(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getTag() instanceof String && c.isFocusable()) return c;
            if (c instanceof ViewGroup) { View f = firstCard((ViewGroup) c); if (f != null) return f; }
        }
        return null;
    }

    /** Films and other videos from the title index: unfinished first, then by genre (TMDB) or all, then the rest. */
    private void addFilmRails() {
        List<Entry> going = new ArrayList<>(), all = new ArrayList<>(), other = new ArrayList<>();
        Map<String, List<Entry>> byGenre = new LinkedHashMap<>();
        for (Index.Show s : Index.shows(this, TitleParser.FILM)) {
            Entry e = fromIndex(s.items.get(0));
            all.add(e);
            if (!e.done && e.pos > 0) going.add(e);
            for (String g : s.genres) byGenre.computeIfAbsent(g, k -> new ArrayList<>()).add(e);
        }
        for (Index.Show s : Index.shows(this, TitleParser.OTHER)) for (JSONObject o : s.items) other.add(fromIndex(o));
        addRail(L.t("İzlemeye devam et", "Continue watching"), going);
        if (byGenre.isEmpty()) addRail(L.t("Filmler", "Films"), all);
        else {
            List<Map.Entry<String, List<Entry>>> g = new ArrayList<>(byGenre.entrySet());
            g.sort((a, b) -> b.getValue().size() - a.getValue().size());   // the biggest genre first
            for (Map.Entry<String, List<Entry>> x : g) addRail(x.getKey(), x.getValue());
        }
        addRail(L.t("Diğer videolar", "Other videos"), other.size() > 40 ? other.subList(0, 40) : other);
    }

    /** A title-index entry as a card: it plays like a history entry (same extras, same resume position). */
    private Entry fromIndex(JSONObject o) {
        Entry e = new Entry();
        e.history = o;
        e.extras = o.optJSONObject("extras");
        e.page = o.optString("page");
        e.title = o.optString("title");
        e.key = o.optString("key");
        e.pos = o.optLong("pos");
        e.dur = o.optLong("dur");
        e.done = o.optBoolean("watched");
        e.kind = e.done ? DONE : CONTINUE;
        e.name = Library.parse(e.title);
        if (!o.optString("show").isEmpty()) e.name.show = o.optString("show");
        return e;
    }

    private void addEmpty() {
        TextView t = Ui.text(this, Ui.sans500, 26, Ui.INK_DIM);
        t.setShadowLayer(0, 0, 0, 0);
        t.setPadding(Ui.px(CX - NAV_W), Ui.px(20), Ui.px(80), 0);
        t.setText(section == S_FAVS ? L.t("Henüz favori yok. Bir içeriğin üzerindeyken \"Favori\" düğmesine basın.", "No favourites yet. Press \"Favourite\" on anything you like.")
                : section == S_SERIES ? L.t("Henüz dizi yok. Bir dizinin bölümünü izlediğinizde burada dizi olarak listelenir.", "No series yet. Watch an episode and its series appears here.")
                : section == S_DONE ? L.t("Henüz izlenen video yok.", "Nothing watched yet.")
                : section == S_FILMS ? L.t("Henüz film yok. Telefondan bir film ya da video gönderdiğinizde burada listelenir.", "No films yet. Films and videos you send from your phone appear here.")
                : L.t("Telefonda " + Ui.BRAND + " uygulamasını açıp bir video gönderin. İzledikleriniz burada listelenir; sonra telefona gerek kalmadan buradan açabilirsiniz.", "Open " + Ui.BRAND + " on your phone and send a video. What you watch is listed here, so later you can open it without the phone."));
        rails.addView(t);
    }

    /** Menüdeyken bilgi şeridi bölümü anlatır. */
    private void showSectionInfo() {
        heroEntry = null;
        int idx = navItems.indexOf(getCurrentFocus());
        int s = idx >= 0 ? idx : section;
        String[][] text = {
                {L.t("HOŞ GELDİNİZ", "WELCOME"), L.t("Kaldığınız yerden devam edin", "Pick up where you left off"), L.t("İzlemeye devam ettikleriniz, sıradaki bölümler ve dizileriniz.", "What you are watching, next episodes and your series.")},
                {L.t("DİZİLER", "SERIES"), L.t("Dizileriniz", "Your series"), L.t("Her dizinin tüm sezon ve bölümleri; kaldığınız bölümden devam edin.", "Every season and episode of each series; continue from where you stopped.")},
                {L.t("FİLMLER", "FILMS"), L.t("Filmler ve videolar", "Films and videos"), L.t("Gönderdiğiniz filmler" + (Tmdb.enabled(this) ? " türlerine göre" : "") + " ve diğer videolar.", "The films you sent" + (Tmdb.enabled(this) ? ", by genre," : "") + " and other videos.")},
                {L.t("FAVORİLER", "FAVOURITES"), L.t("Favorileriniz", "Your favourites"), L.t("Favorilere eklediğiniz diziler ve filmler.", "Series and films you added to favourites.")},
                {L.t("GEÇMİŞ", "HISTORY"), L.t("İzledikleriniz", "Watched"), L.t("Sonuna kadar izlediğiniz videolar; yeniden izleyebilirsiniz.", "Videos you watched to the end; watch them again.")},
                {L.t("BAĞLANTI", "CONNECT"), L.t("Telefonla bağlan", "Connect your phone"), L.t("Telefondan video göndermek için cihaz bilgileri ve eşleştirme.", "Device details and pairing for sending videos from your phone.")},
                {L.t("ÇIKIŞ", "EXIT"), L.t("Uygulamayı kapat", "Close the app"), L.t("OK ile " + Ui.BRAND + "'i kapatın.", "Press OK to close " + Ui.BRAND + ".")}};
        eyebrow.setText(text[s][0]);
        eyebrow.setTextColor(s == S_EXIT ? Ui.INK_DIM : Ui.RED);
        infoTitle.setText(text[s][1]);
        infoEpisode.setText(text[s][2]);
        infoEpisode.setVisibility(View.VISIBLE);
        infoMeta.setText("");
        infoProgress.setVisibility(View.GONE);
        infoRemain.setText("");
        buttons.setVisibility(View.GONE);
        ambient.clear();
        heroShownId = null;
    }

    // ------------------------------------------------------------------ bağlantı bölümü
    private void buildConnect() {
        connectPanel.removeAllViews();
        String ip = wifiIp();
        TextView name = Ui.text(this, Ui.sans700, 64, 0xFFFFFFFF);
        name.setText(CastService.deviceName(this));
        connectPanel.addView(name);
        TextView how = Ui.text(this, Ui.sans500, 26, Ui.INK);
        how.setText(L.t("Telefonda " + Ui.BRAND + " uygulamasını açın; bu TV kendiliğinden bulunur.", "Open " + Ui.BRAND + " on your phone; it finds this TV by itself."));
        how.setPadding(0, Ui.px(14), 0, 0);
        connectPanel.addView(how);
        TextView addr = Ui.text(this, Ui.sans500, 22, Ui.INK_DIM);
        addr.setShadowLayer(0, 0, 0, 0);
        addr.setText(ip == null ? L.t("Ağ bağlantısı yok — TV'yi Wi-Fi'a bağlayın", "No network — connect the TV to Wi‑Fi") : L.t("Ağ adresi   ", "Network address   ") + ip);
        addr.setPadding(0, Ui.px(12), 0, Ui.px(30));
        connectPanel.addView(addr);
        boolean granted = Settings.canDrawOverlays(this);
        TextView perm = button(granted ? L.t("●   Başka uygulama açıkken de yayın açılır", "●   Casts open even while another app is on") : L.t("Başka uygulama açıkken de yayın açılsın", "Open casts while another app is on"), v -> askOverlay());
        if (granted) { perm.setFocusable(false); perm.setTextColor(Ui.GREEN); perm.setBackground(null); perm.setPadding(0, 0, 0, 0); }
        String permNote = L.t("İzin verilmezse telefondan yayın yalnızca " + Ui.BRAND + " açıkken gelir. İzin vermek için seçin.", "Without it, casts arrive only while " + Ui.BRAND + " is open. Select to allow.");
        Spoken.live(perm, () -> Settings.canDrawOverlays(this)
                ? Spoken.toggle(L.t("Başka uygulama açıkken de yayın açılması", "Opening casts while another app is on"), true, null)
                : Spoken.toggle(L.t("Başka uygulama açıkken de yayın açılması", "Opening casts while another app is on"), false, permNote));
        connectPanel.addView(perm);
        if (!granted) {
            TextView note = Ui.text(this, Ui.sans500, 20, Ui.INK_DIM);
            note.setShadowLayer(0, 0, 0, 0);
            note.setText(L.t("İzin verilmezse telefondan yayın yalnızca " + Ui.BRAND + " açıkken gelir.", "Without this permission, casts from your phone arrive only while " + Ui.BRAND + " is open."));
            note.setPadding(0, Ui.px(14), 0, 0);
            connectPanel.addView(note);
        }
        LinearLayout options = new LinearLayout(this);
        options.setPadding(0, Ui.px(24), 0, 0);
        options.addView(button(L.t("Gizlilik ve lisanslar", "Privacy and licenses"), v -> {
            internalLaunch = true;
            startActivity(new android.content.Intent(this, LegalActivity.class));
        }));
        TextView keyboard = button(L.t("Telefon klavyesi", "Phone keyboard"), v -> keyboardConsent());
        Spoken.live(keyboard, () -> Spoken.toggle(L.t("Telefon klavyesi", "Phone keyboard"), TypeService.allowed(this) && TypeService.ready(),
                TypeService.allowed(this) && TypeService.ready() ? L.t("Ayarlar için seçin", "Select for settings") : L.t("Açmak için seçin", "Select to turn on")));
        options.addView(keyboard);
        TextView guide = button(L.t("Sesli rehber", "Spoken guide"), v -> {
            Guide.set(this, !Guide.on(this));
            v.setContentDescription(Spoken.toggle(L.t("Sesli rehber", "Spoken guide"), Guide.on(this), null));
        });
        Spoken.live(guide, () -> Spoken.toggle(L.t("Sesli rehber", "Spoken guide"), Guide.on(this),
                L.t("Odaktaki öğeyi sesli okur; TalkBack gerekmez", "Says what the focus is on; no TalkBack needed")));
        options.addView(guide);
        TextView voice = button(L.t("Net diyalog", "Clear dialogue"), v -> {
            ClearVoice.set(this, !ClearVoice.on(this));
            v.setContentDescription(Spoken.toggle(L.t("Net diyalog", "Clear dialogue"), ClearVoice.on(this), null));
            Guide.toast(this, ClearVoice.on(this) ? L.t("Net diyalog açık: konuşmalar öne çıkar, ani yüksek sesler kısılır", "Clear dialogue on: voices stand out, sudden loud sounds are held down")
                    : L.t("Net diyalog kapalı", "Clear dialogue off"), android.widget.Toast.LENGTH_SHORT);
        });
        Spoken.live(voice, () -> Spoken.toggle(L.t("Net diyalog", "Clear dialogue"), ClearVoice.on(this),
                L.t("Konuşmaları öne çıkarır, ani yüksek sesleri kısar; az işitenler ve gece için", "Lifts voices and holds down sudden loud sounds; for hard of hearing and late nights")));
        options.addView(voice);
        connectPanel.addView(options);
    }

    private void keyboardConsent() {
        boolean allowed = TypeService.allowed(this);
        android.app.AlertDialog.Builder prompt = new android.app.AlertDialog.Builder(this)
                .setTitle(L.t("Telefon klavyesi", "Phone keyboard"))
                .setMessage(getString(R.string.type_service_desc) + "\n\n" + L.t(
                        "Erişilebilirlik hizmeti etkinleştirildiğinde telefonun gönderdiği yazıyı diğer uygulamalara da ekleyebilir. Mevcut metni saklamaz veya iletmez. Temel kumanda ve video aktarımı bu izin olmadan çalışır.",
                        "The accessibility service can enter text from your phone in other apps. Existing text is not saved or transmitted. Basic remote control and casting work without this permission."))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(allowed ? L.t("Erişilebilirlik ayarları", "Accessibility settings") :
                        L.t("İzin ver ve ayarları aç", "Allow and open settings"), (dialog, which) -> {
                    TypeService.allow(this, true);
                    try {
                        openingSettings = true;
                        startActivity(new android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (android.content.ActivityNotFoundException e) {
                        openingSettings = false;
                        TypeService.allow(this, allowed);
                        Guide.toast(this, L.t("Ayarlar açılamadı", "Settings unavailable"),
                                android.widget.Toast.LENGTH_SHORT);
                    }
                });
        if (allowed) prompt.setNeutralButton(L.t("İzni geri al", "Revoke access"), (dialog, which) -> TypeService.allow(this, false));
        prompt.show();
    }

    // ------------------------------------------------------------------ raflar ve kartlar
    private List<Entry> seriesEntries() {
        List<Entry> out = new ArrayList<>();
        Map<String, Integer> order = new HashMap<>();
        int i = 0;
        for (JSONObject h : History.list(this)) {
            JSONObject ex = h.optJSONObject("extras");
            String sk = Library.seriesKey(ex == null ? "" : ex.optString("page"));
            if (sk != null && !order.containsKey(sk)) order.put(sk, i++);
        }
        for (Catalog.Series cs : Catalog.all(this)) {
            Entry e = new Entry();
            e.kind = SERIES;
            e.seriesKey = cs.key;
            e.key = cs.key;
            List<Catalog.Episode> eps = cs.all();
            e.page = eps.isEmpty() ? "" : eps.get(0).page;
            e.name = new Library.Name();
            e.name.show = cs.name == null ? "" : cs.name;
            Catalog.Progress pr = Catalog.progress(this, cs);
            int seen = 0;
            for (Catalog.Episode ep : eps) if (pr.watched(ep)) seen++;
            Catalog.Episode t = Catalog.resumeTarget(cs, pr);
            e.name.episode = L.t(cs.seasons.size() + " Sezon · " + eps.size() + " Bölüm", L.n(cs.seasons.size(), "season", "seasons") + " · " + L.n(eps.size(), "episode", "episodes"));
            e.pos = seen;
            e.dur = eps.size();
            e.done = t == null && !eps.isEmpty();
            e.started = seen > 0 || pr.latest != null || !pr.byPath.isEmpty();
            e.title = t == null ? "" : t.season + "x" + t.number;
            out.add(e);
        }
        out.sort((a, b) -> Integer.compare(order.getOrDefault(a.seriesKey, 999), order.getOrDefault(b.seriesKey, 999)));
        Set<String> names = new HashSet<>();
        out.removeIf(e -> !names.add(e.name.show.toLowerCase(new java.util.Locale("tr")).trim()));
        return out;
    }

    private void openSeries(Entry e) {
        if (e == null) return;
        String sk = e.seriesKey != null ? e.seriesKey : Library.seriesKey(e.page);
        if (sk == null || Catalog.get(this, sk) == null) return;
        internalLaunch = true;
        startActivity(new Intent(this, SeriesActivity.class).putExtra(SeriesActivity.EXTRA_KEY, sk));
    }

    private void addRail(String title, List<Entry> items) {
        if (items.isEmpty()) return;
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setClipChildren(false);
        rail.setClipToPadding(false);
        TextView h = Ui.text(this, Ui.sans700, 24, Ui.INK);
        h.setText(title);
        h.setPadding(Ui.px(CX - NAV_W), Ui.px(6), 0, Ui.px(4));
        rail.addView(h);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFocusable(false);
        hs.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(Ui.px(CX - NAV_W), Ui.px(20), Ui.px(96), Ui.px(30));
        for (Entry e : items) {
            if (byId.containsKey(e.id())) continue;
            byId.put(e.id(), e);
            row.addView(card(e, rail));
        }
        if (row.getChildCount() == 0) return;   // every card already sits higher up (a film in two genres): no empty heading
        hs.addView(row);
        rail.addView(hs);
        rails.addView(rail);
    }

    private View card(Entry e, View rail) {
        FrameLayout card = new FrameLayout(this);
        card.setTag(e.id());
        card.setFocusable(true);
        card.setClickable(true);
        card.setDefaultFocusHighlightEnabled(false);
        card.setBackground(Ui.rounded(20, 0xFF16191E, 0));
        card.setOutlineProvider(roundOutline(20));
        card.setClipToOutline(true);

        FrameLayout art = new FrameLayout(this);
        art.setBackgroundColor(tint(e.name.show));
        TextView ini = Ui.text(this, Ui.serifMedium, 80, 0xD9FFFFFF);
        ini.setText(initial(e.name.show));
        ini.setGravity(Gravity.CENTER);
        art.addView(ini, new FrameLayout.LayoutParams(-1, -1));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        card.addView(art, new FrameLayout.LayoutParams(Ui.px(130), -1));
        if (!e.page.isEmpty()) {
            posterViews.computeIfAbsent(e.page, k -> new ArrayList<>()).add(iv);
            Bitmap b = Library.art(this, e.page, 200);
            if (b != null) iv.setImageBitmap(b);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.px(22), Ui.px(20), Ui.px(22), Ui.px(18));
        TextView t = Ui.text(this, Ui.sans700, 24, 0xFFFFFFFF);
        t.setText(e.name.show);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setLineSpacing(0, .95f);
        col.addView(t);
        TextView s = Ui.text(this, Ui.sans600, 19, Ui.INK_DIM);
        s.setShadowLayer(0, 0, 0, 0);
        s.setText(!e.name.episode.isEmpty() ? e.name.episode : Library.host(e.page));
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setPadding(0, Ui.px(6), 0, 0);
        col.addView(s);
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        col.addView(footer(e));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -1);
        clp.leftMargin = Ui.px(130);
        card.addView(col, clp);

        View ring = new View(this);
        GradientDrawable rg = Ui.rounded(20, 0, 0);
        rg.setStroke(Ui.px(4), 0xFFFFFFFF);
        ring.setBackground(rg);
        ring.setVisibility(View.INVISIBLE);
        card.addView(ring, new FrameLayout.LayoutParams(-1, -1));

        card.setOnFocusChangeListener((v, has) -> {
            ring.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
            v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(160).start();
            v.setElevation(has ? Ui.px(20) : 0);
            if (has) {
                focusedId = e.id();
                showHero(e);
                railScroll.smoothScrollTo(0, rail.getTop());   // odaktaki raf görünür alanın en üstünde
            }
        });
        card.setContentDescription(Spoken.card(e.name.show, e.name.episode, spokenState(e)));
        card.setOnClickListener(v -> { if (e.kind.equals(MATCH)) fixMatch(e); else if (e.kind.equals(SERIES)) openSeries(e); else play(e, false); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(410), Ui.px(186));
        lp.rightMargin = Ui.px(26);
        card.setLayoutParams(lp);
        return card;
    }

    static String seriesBadgeText(boolean done, long seen, long total, boolean started, String nextLabel) {
        if (done) return L.t("TÜMÜ İZLENDİ ✓", "ALL WATCHED ✓");
        String next = (nextLabel == null || nextLabel.isEmpty()) ? "1x1" : nextLabel;
        if (seen == 0 && !started) return L.t("BAŞLA · " + next, "START · " + next);
        if (seen == 0) return L.t("DEVAM ET · " + next, "RESUME · " + next);
        return seen + "/" + total + L.t(" · SIRADAKİ ", " · NEXT ") + next;
    }

    static String seriesMetaText(boolean done, long seen, long total, boolean started, String nextLabel) {
        if (done) return L.t("tüm bölümler izlendi", "all episodes watched");
        if (seen == 0 && !started) return L.t("henüz izlenmedi", "not started yet");
        if (seen == 0) {
            String next = (nextLabel == null || nextLabel.isEmpty()) ? "1x1" : nextLabel;
            return L.t("izleniyor · " + next, "watching · " + next);
        }
        return seen + " / " + total + L.t(" bölüm izlendi", " episodes watched");
    }

    /** The card's state as a screen reader says it: the same facts as its badge, in plain words. */
    private String spokenState(Entry e) {
        if (e.kind.equals(SERIES)) return seriesMetaText(e.done, e.pos, e.dur, e.started, e.title);
        if (e.kind.equals(NEXT)) return L.t("yeni bölüm", "new episode");
        if (e.done) return L.t("izlendi", "watched");
        if (e.kind.equals(LATER)) return L.t("telefondan, sonra izle", "from your phone, watch later");
        if (e.kind.equals(MATCH)) return L.t("eşleşme bekliyor, seçince düzelt", "needs a match, select to fix");
        if (e.dur <= 0) return e.kind.equals(FAV) ? L.t("favori", "favourite") : "";
        return Spoken.duration(History.time(Math.max(0, e.dur - e.pos))) + L.t(" kaldı", " left");
    }

    private View footer(Entry e) {
        if (e.kind.equals(SERIES)) {
            int color = e.done ? Ui.GREEN : (e.pos == 0 && !e.started ? Ui.INK_DIM : Ui.RED);
            return badge(seriesBadgeText(e.done, e.pos, e.dur, e.started, e.title), color);
        }
        if (e.kind.equals(NEXT)) return badge(L.t("YENİ BÖLÜM", "NEW EPISODE"), Ui.RED);
        if (e.done) return badge(L.t("İZLENDİ ✓", "WATCHED ✓"), Ui.GREEN);
        if (e.kind.equals(LATER)) return badge(L.t("SONRA İZLE", "WATCH LATER"), Ui.INK_DIM);
        if (e.kind.equals(MATCH)) return badge(L.t("✎ EŞLEŞTİR", "✎ FIX MATCH"), Ui.RED);
        if (e.dur <= 0) return badge(e.kind.equals(FAV) ? L.t("♡ FAVORİ", "♡ FAVOURITE") : Library.host(e.page).toUpperCase(java.util.Locale.ROOT), Ui.INK_DIM);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView left = Ui.text(this, Ui.sans600, 17, Ui.INK_DIM);
        left.setShadowLayer(0, 0, 0, 0);
        left.setText(History.time(Math.max(0, e.dur - e.pos)) + L.t(" kaldı", " left"));
        left.setPadding(0, 0, 0, Ui.px(8));
        box.addView(left);
        LinearLayout track = new LinearLayout(this);
        track.setBackground(Ui.rounded(2.5f, 0x2EFFFFFF, 0));
        View fill = new View(this);
        fill.setBackground(Ui.rounded(2.5f, Ui.RED, 0));
        float frac = Math.max(.03f, Math.min(1f, e.pos / (float) e.dur));
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, frac));
        track.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1f - frac));
        box.addView(track, new LinearLayout.LayoutParams(-1, Ui.px(5)));
        return box;
    }

    private TextView badge(String text, int color) {
        TextView b = Ui.text(this, Ui.sans700, 16, color);
        b.setText(text);
        b.setLetterSpacing(.14f);
        b.setShadowLayer(0, 0, 0, 0);
        return b;
    }

    // ------------------------------------------------------------------ bilgi şeridi (odaklanan içerik)
    private void showHero(Entry e) {
        heroEntry = e;
        if (e.kind.equals(MATCH)) { showMatchHero(e); return; }
        boolean series = e.kind.equals(SERIES), next = e.kind.equals(NEXT);
        boolean partial = !series && !e.done && e.dur > 0 && e.pos > 0 && !next;
        eyebrow.setText(series ? L.t("DİZİ", "SERIES") : next ? L.t("SIRADAKİ BÖLÜM", "NEXT EPISODE") : e.kind.equals(FAV) ? L.t("FAVORİ", "FAVOURITE") : e.kind.equals(LATER) ? L.t("TELEFONDAN · SONRA İZLE", "FROM YOUR PHONE · WATCH LATER") : e.done ? L.t("İZLENDİ", "WATCHED") : L.t("İZLEMEYE DEVAM ET", "CONTINUE WATCHING"));
        eyebrow.setTextColor(e.done && !next ? Ui.GREEN : Ui.RED);
        infoTitle.setText(e.name.show);
        infoEpisode.setText(e.name.episode);
        infoEpisode.setVisibility(e.name.episode.isEmpty() ? View.GONE : View.VISIBLE);
        String host = Library.host(e.page);
        if (series) infoMeta.setText(host + "   ·   " + seriesMetaText(e.done, e.pos, e.dur, e.started, e.title));
        else {
            TitleParser.Parsed fp = filmOf(e);
            String tm = fp == null ? null : MatchFixer.line(this, TitleParser.FILM, fp.show, fp.year);
            infoMeta.setText(host + (e.dur > 0 ? "   ·   " + History.time(e.dur) : "") + (tm != null ? "   ·   " + tm : ""));
        }
        boolean bar = partial || (series && e.pos > 0 && !e.done);
        infoProgress.setVisibility(bar ? View.VISIBLE : View.GONE);
        infoRemain.setText("");
        if (bar) {
            float frac = series ? e.pos / (float) Math.max(1, e.dur) : Math.max(.02f, Math.min(1f, e.pos / (float) e.dur));
            ((LinearLayout.LayoutParams) infoFill.getLayoutParams()).weight = frac;
            ((LinearLayout.LayoutParams) infoRest.getLayoutParams()).weight = 1f - frac;
            infoProgress.requestLayout();
            infoRemain.setText(series ? L.t("Sıradaki: ", "Next: ") + e.title : History.time(Math.max(0, e.dur - e.pos)) + L.t(" kaldı", " left"));
        }

        if (series) {
            btnPlay.setText(L.t("☰   Bölümler", "☰   Episodes"));
            btnPlay.setOnClickListener(v -> openSeries(e));
        } else {
            btnPlay.setText(partial ? L.t("▶   Devam et", "▶   Resume") : e.done && !next ? L.t("▶   Tekrar izle", "▶   Watch again") : L.t("▶   Oynat", "▶   Play"));
            btnPlay.setOnClickListener(v -> { if (heroEntry != null) play(heroEntry, false); });
        }
        String sk = Library.seriesKey(e.page);
        btnEpisodes.setVisibility(!series && sk != null && Catalog.get(this, sk) != null ? View.VISIBLE : View.GONE);
        btnRestart.setVisibility(partial ? View.VISIBLE : View.GONE);
        btnFav.setVisibility(!series && !e.page.isEmpty() ? View.VISIBLE : View.GONE);
        btnFav.setText(Library.isFavorite(this, e.page) ? L.t("✓   Favorilerde", "✓   In favourites") : L.t("♡   Favori", "♡   Favourite"));
        btnWatched.setVisibility(!series && (next || (!e.done && e.history != null)) ? View.VISIBLE : View.GONE);
        btnMatch.setVisibility(!series && Tmdb.enabled(this) && filmOf(e) != null ? View.VISIBLE : View.GONE);
        btnRemove.setVisibility(!series && (e.kind.equals(LATER) || (e.history != null && !next && !e.kind.equals(FAV))) ? View.VISIBLE : View.GONE);
        buttons.setVisibility(View.VISIBLE);

        ambient.show(e.page, () -> Library.art(this, e.page, 400), tint(e.name.show));
        arrive(e);
    }

    /**
     * A new card in focus: its text comes in from a little to the right and brightens, so the eye sees that the strip
     * now speaks of another card (it was rewritten in one frame). The same card refreshed (favourite toggled) does not
     * move. With animations removed in the TV's settings the text is simply there.
     */
    private void arrive(Entry e) {
        String id = e.id();
        if (id.equals(heroShownId)) return;
        heroShownId = id;
        info.animate().cancel();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { info.setAlpha(1f); info.setTranslationX(0); return; }
        info.setAlpha(.25f);
        info.setTranslationX(Ui.px(18));
        info.animate().alpha(1f).translationX(0).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
    }

    /** A series or film TMDB found nothing for: say so, and make "Fix the match" the one action. */
    private void showMatchHero(Entry e) {
        eyebrow.setText(L.t("TMDB'DE BULUNAMADI", "NOT FOUND ON TMDB"));
        eyebrow.setTextColor(Ui.RED);
        infoTitle.setText(e.name.show);
        infoEpisode.setText(e.name.episode);
        infoEpisode.setVisibility(View.VISIBLE);
        infoMeta.setText(L.t("Afiş, tür ve özet için doğru kaydı seçin ya da başka bir adla arayın.",
                "Pick the right entry, or search under another name, to get the poster, genres and summary."));
        infoProgress.setVisibility(View.GONE);
        infoRemain.setText("");
        btnPlay.setText(L.t("✎   Eşleştir", "✎   Fix the match"));
        btnPlay.setOnClickListener(v -> { if (heroEntry != null && heroEntry.kind.equals(MATCH)) fixMatch(heroEntry); });
        for (View b : new View[]{btnEpisodes, btnRestart, btnFav, btnWatched, btnMatch, btnRemove}) b.setVisibility(View.GONE);
        buttons.setVisibility(View.VISIBLE);
        ambient.clear();
        arrive(e);
    }

    /** The film this card is, as the library parsed it; null for episodes and other videos. */
    private static TitleParser.Parsed filmOf(Entry e) {
        if (e == null) return null;
        TitleParser.Parsed p = TitleParser.parse(e.title, e.page);
        return TitleParser.FILM.equals(p.kind) && !p.show.isEmpty() ? p : null;
    }

    /** A film matched to the wrong TMDB entry (genres, where it streams): pick the right one; the Films rails follow. */
    private void fixFilmMatch() {
        Entry e = heroEntry;
        TitleParser.Parsed p = filmOf(e);
        if (p == null) return;
        MatchFixer.start(this, TitleParser.FILM, p.show, p.year, () -> {
            rebuild();
            if (heroEntry != null) showHero(heroEntry);
            btnMatch.requestFocus();
        });
    }

    private void toggleFav() {
        Entry e = heroEntry;
        if (e == null || e.page.isEmpty()) return;
        boolean added = Library.toggleFavorite(this, e.page, e.title, e.extras);
        Guide.toast(this, added ? L.t("Favorilere eklendi", "Added to favourites") : L.t("Favorilerden çıkarıldı", "Removed from favourites"), android.widget.Toast.LENGTH_SHORT);
        rebuild();
        btnFav.requestFocus();
    }

    private void markWatched() {
        Entry e = heroEntry;
        if (e == null) return;
        History.markWatched(this, e.key, e.page, e.title);
        pendingSeries = Library.seriesKey(e.page);
        focusedId = "done|" + (e.key != null ? e.key : e.page);
        Guide.toast(this, e.name.show + (e.name.episode.isEmpty() ? "" : " · " + e.name.episode) + L.t(" izlendi sayıldı", " marked as watched"),
                android.widget.Toast.LENGTH_SHORT);
        rebuild();
        refreshInBackground();
    }

    private void removeHero() {
        Entry e = heroEntry;
        if (e != null && e.kind.equals(LATER)) {   // taken off the phone's list
            Library.removeLater(this, e.page);
            focusedId = null;
            rebuild();
            focusContent();
            return;
        }
        if (e == null || e.key == null) return;
        History.removeItem(this, e.key);
        focusedId = null;
        rebuild();
        focusContent();
    }

    // ------------------------------------------------------------------ oynatma
    private void play(Entry e, boolean fromStart) {
        if (e.page != null && e.page.startsWith("http") && !PcFiles.isPc(e.page)) {
            final int seq = ++loadSeq;
            showLoading(e);
            grabber.start(e.page, new Grabber.Callback() {
                @Override public void ready(Intent player) {
                    if (seq != loadSeq) return;
                    hideLoading();
                    if (LATER.equals(e.kind)) Library.removeLater(ReadyActivity.this, e.page);   // it plays now: the catalog and history take over
                    internalLaunch = !fromOutside;
                    fromOutside = false;
                    startActivity(player.putExtra("fromStart", fromStart));
                }
                @Override public void failed(String why) {
                    if (seq != loadSeq) return;
                    if (e.history != null) {
                        hideLoading();
                        internalLaunch = !fromOutside;
                        fromOutside = false;
                        startActivity(History.intentFor(ReadyActivity.this, e.history).putExtra("fromStart", fromStart));
                        return;
                    }
                    loadingText.setText(why + L.t(".\nBu videoyu telefondan gönderin.", ".\nSend this video from your phone."));
                    loading.postDelayed(() -> { if (seq == loadSeq) hideLoading(); }, 4000);
                }
            });
            return;
        }
        if (e.history != null) startActivity(History.intentFor(this, e.history).putExtra("fromStart", fromStart));
    }

    private void showLoading(Entry e) {
        loadingTitle.setText(e.name.show + (e.name.episode.isEmpty() ? "" : "  ·  " + e.name.episode));
        loadingText.setText(L.t("Video hazırlanıyor…  ", "Preparing the video…  ") + Library.host(e.page));
        loading.setVisibility(View.VISIBLE);
        loading.setAlpha(0f);
        loading.animate().alpha(1f).setDuration(200).start();
        loading.requestFocus();
    }

    private void hideLoading() {
        loadSeq++;
        if (loading.getVisibility() != View.VISIBLE) return;
        loading.setVisibility(View.GONE);
        View card = focusedId == null ? null : rails.findViewWithTag(focusedId);
        if (card != null) card.requestFocus(); else navItems.get(section).requestFocus();
    }

    // ------------------------------------------------------------------ arka plan: kapaklar, katalog, sıradaki bölümler
    private void refreshInBackground() {
        loadPc();
        final List<String> pages = new ArrayList<>();
        final Map<String, Entry> latestBySeries = new LinkedHashMap<>();
        final Set<String> unfinished = new HashSet<>(), known = new HashSet<>();
        for (JSONObject h : History.list(this)) {
            Entry e = fromHistory(h);
            if (e.page.isEmpty()) continue;
            if (!pages.contains(e.page)) pages.add(e.page);
            known.add(e.page);
            if (!e.done) unfinished.add(e.page);
            String sk = Library.seriesKey(e.page);
            if (sk != null && !latestBySeries.containsKey(sk)) latestBySeries.put(sk, e);
        }
        for (JSONObject f : Library.favorites(this)) if (!pages.contains(f.optString("page"))) pages.add(f.optString("page"));
        // "sent from your phone" cards had no poster until they were played: they are looked up like the others
        for (JSONObject l : Library.later(this)) { String lp = l.optString("page"); if (!lp.isEmpty() && !pages.contains(lp)) pages.add(lp); }

        io.execute(() -> {
            Library.dropOldArtFails(this);
            for (String p : pages) {
                if (Thread.currentThread().isInterrupted()) return;
                boolean had = Library.artFile(this, p).exists();
                Library.ensureArt(this, p);
                if (!had && Library.artFile(this, p).exists()) runOnUiThread(() -> updatePosters(p));
            }
            boolean catalogChanged = false;
            for (Entry last : latestBySeries.values()) {
                if (Thread.currentThread().isInterrupted()) return;
                Catalog.Series before = Catalog.get(this, Library.seriesKey(last.page));
                Catalog.Series after = Catalog.ensure(this, last.page, last.title);
                if (after != null && (before == null || before.updated != after.updated)) catalogChanged = true;
            }
            final boolean refreshSeries = catalogChanged;
            List<Entry> found = new ArrayList<>();
            for (Entry last : latestBySeries.values()) {
                if (Thread.currentThread().isInterrupted()) return;
                if (!last.done) continue;
                JSONObject n = Library.nextEpisode(this, last.page);
                if (n == null || unfinished.contains(n.optString("page")) || known.contains(n.optString("page"))) continue;
                Entry e = new Entry();
                e.kind = NEXT;
                e.page = n.optString("page");
                e.title = n.optString("title");
                e.name = Library.parse(e.title);
                found.add(e);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (sameIds(found, nextEps) && !refreshSeries) return;
                nextEps.clear();
                nextEps.addAll(found);
                rebuild();
            });
        });
    }

    private static boolean sameIds(List<Entry> a, List<Entry> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).page.equals(b.get(i).page)) return false;
        return true;
    }

    private void updatePosters(String page) {
        for (Map.Entry<String, List<ImageView>> m : posterViews.entrySet()) {
            if (!Library.artFile(this, m.getKey()).equals(Library.artFile(this, page))) continue;
            Bitmap b = Library.art(this, m.getKey(), 200);
            if (b != null) for (ImageView iv : m.getValue()) iv.setImageBitmap(b);
        }
        if (heroEntry != null) showHero(heroEntry);
    }

    // ------------------------------------------------------------------ eşleştirme ve izin
    private void showPairing() {
        String pin = CastService.shownPin;
        codeRow.removeAllViews();
        if (pin == null) { pairPanel.setVisibility(View.GONE); return; }
        pairPanel.setVisibility(View.VISIBLE);
        for (int i = 0; i < pin.length(); i++) {
            TextView d = Ui.text(this, Ui.sans700, 60, 0xFFFFFFFF);
            d.setText(String.valueOf(pin.charAt(i)));
            d.setGravity(Gravity.CENTER);
            d.setPadding(0, 0, 0, Ui.px(5));
            d.setBackground(Ui.key(18));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(104), Ui.px(124));
            lp.rightMargin = i < pin.length() - 1 ? Ui.px(14) : 0;
            codeRow.addView(d, lp);
        }
    }

    private void askOverlay() {
        if (Settings.canDrawOverlays(this)) return;
        try {
            openingSettings = true;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            Guide.toast(this, L.t("Bu cihaz izin ekranını desteklemiyor", "This device has no permission screen for this"), android.widget.Toast.LENGTH_LONG);
        }
    }

    private String wifiIp() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
            if (lp != null) for (LinkAddress la : lp.getLinkAddresses())
                if (la.getAddress() instanceof Inet4Address) return la.getAddress().getHostAddress();
        } catch (Exception ignored) { }
        return null;
    }
}
