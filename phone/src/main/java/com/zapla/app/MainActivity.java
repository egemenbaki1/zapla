package com.zapla.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity implements Tv.Listener {
    private static final int BG = Look.BG, PANEL = Look.PANEL, INK = Look.INK, DIM = Look.DIM, ACCENT = Look.RED, DARK = Look.BG;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Sniffer sniffer = new Sniffer();
    private Tv tv;
    private SharedPreferences prefs;

    private WebView web;
    private EditText address;
    private ProgressBar progress;
    private TextView tvChip, blockedText, castButton, banner;
    private LinearLayout remote;
    private TextView remoteTitle, remoteTime, playPause;
    private SeekBar seek;
    private boolean userSeeking;

    private volatile String pageUrl = "", pageSite = "", lastFrameUrl = null;
    private int blocked = 0;
    private String pendingRedirect;

    // ------------------------------------------------------------------ kurulum
    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    private void languagePicker() { languagePicker(false); }

    /** Every language in the world; translated ones first. Untranslated ones fall back to English. */
    private void languagePicker(boolean firstRun) {
        String cur = Lang.tag(this);
        List<Sheet.Row> rows = new ArrayList<>();
        rows.add(new Sheet.Row(L.s(R.string.lang_system), L.s(R.string.lang_system_sub), () -> Lang.set(this, ""))
                .selected(cur.isEmpty()).tag(cur.isEmpty() ? L.s(R.string.selected) : null));
        for (String code : Lang.all()) {
            boolean done = Lang.translated(code);
            String local = Lang.localName(this, code), own = Lang.nativeName(code);
            rows.add(new Sheet.Row(own, (own.equalsIgnoreCase(local) ? "" : local + " · ")
                    + (done ? L.s(R.string.lang_translated) : L.s(R.string.lang_untranslated)), () -> Lang.set(this, code))
                    .selected(code.equals(cur)).tag(code.equals(cur) ? L.s(R.string.selected) : null).dim(!done));
        }
        android.app.Dialog d = Sheet.list(this, L.s(firstRun ? R.string.lang_choose_title : R.string.lang_title), null, rows);
        // Closed without choosing: keep the default language and continue to the welcome note.
        // (Choosing a language reloads the screen, which shows the welcome note itself.)
        if (firstRun && d != null) d.setOnDismissListener(x -> {
            Lang.markChosen(this);
            ui.post(() -> { if (!isDestroyed() && !isChangingConfigurations()) firstRun(); });
        });
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::backAction);
        }
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        buildUi();
        sniffer.setOnChange(() -> ui.post(this::updateBottom));
        applyDesktopMode();
        tv = new Tv(this, this);
        if (!handleIntent(getIntent())) showStartPage();
        firstRun();
    }

    /** İlk açılışta: Zapla'nın ne olduğu ve içerik sorumluluğu (mağaza incelemesi ve kullanıcı için açık bilgi). */
    private void firstRun() {
        // First launch: pick a language (defaults to the device language if translated, otherwise English)
        if (!Lang.chosen(this)) { ui.postDelayed(() -> { if (!isFinishing()) languagePicker(true); }, 400); return; }
        if (prefs.getBoolean("welcomed", false)) return;
        ui.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || isChangingConfigurations()) return;
            Sheet.message(this, L.s(R.string.welcome_title), L.s(R.string.welcome_body), L.s(R.string.got_it));
            prefs.edit().putBoolean("welcomed", true).apply();
        }, 600);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == LocalNet.REQUEST && results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) tv.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        LocalNet.ask(this);   // Android 17, target 37: without it the TV can't be found or reached
        tv.start();
        onTvChanged(tv.name, tv.host);
        if (web != null) web.onResume();
        ui.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        tv.stop();
        ui.removeCallbacks(poll);
        if (web != null) web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    // API 26–32 fallback. Android 13+ registers backAction with the platform dispatcher in onCreate.
    @android.annotation.SuppressLint("GestureBackNavigation")
    public void onBackPressed() { backAction(); }  // pre-33 navigation

    private void backAction() {
        if (remoteBox.getVisibility() == View.VISIBLE) { showRemote(false); return; }
        if (web.canGoBack()) { web.goBack(); return; }
        finish();
    }

    private boolean handleIntent(Intent i) {
        if (i == null) return false;
        String url = null;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) url = i.getData().toString();
        else if (Intent.ACTION_SEND.equals(i.getAction())) {
            String text = i.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null) {
                Matcher m = Pattern.compile("https?://\\S+").matcher(text);
                if (m.find()) url = m.group();
            }
        }
        if (url == null) return false;
        go(url);
        String id = youTubeId(url);
        if (Intent.ACTION_SEND.equals(i.getAction()) && id != null) {
            boolean music = "music.youtube.com".equalsIgnoreCase(android.net.Uri.parse(url).getHost());
            ui.post(() -> chooseYouTube(id, music));
        }
        return true;
    }

    private int dp(float v) { return Look.dp(this, v); }

    private TextView text(float sp, int color, boolean bold) { return Look.text(this, sp, color, bold ? 700 : 500); }

    private GradientDrawable round(int color, float r) { return Look.round(this, color, r); }

    private View deck, castKey, castLed, tvLed, liveBar;
    private TextView posText, durText, audioVal, subVal, qualVal, setVal, remoteTag;
    private boolean castingActive;

    @SuppressLint("SetJavaScriptEnabled")
    private void buildUi() {
        Look.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        // --- adres çubuğu
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(6), dp(8));
        TextView home = keyButton("⌂", 20);
        home.setContentDescription(L.s(R.string.cd_home));
        home.setOnClickListener(v -> showStartPage());
        bar.addView(home, new LinearLayout.LayoutParams(dp(46), dp(48)));
        address = new EditText(this);
        address.setSingleLine(true);
        address.setHint(L.s(R.string.hint_address));
        address.setHintTextColor(Look.MUTED);
        address.setTextColor(Look.WHITE);
        address.setTypeface(Look.weight(600));
        address.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        address.setBackground(round(PANEL, 12));
        address.setPadding(dp(14), 0, dp(14), 0);
        address.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setSelectAllOnFocus(true);
        address.setOnEditorActionListener((v, id, e) -> { go(address.getText().toString()); return true; });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(46), 1);
        alp.leftMargin = dp(8);
        bar.addView(address, alp);
        TextView goBtn = keyButton("→", 19);
        goBtn.setContentDescription(L.s(R.string.cd_go));
        goBtn.setOnClickListener(v -> go(address.getText().toString()));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(46), dp(48));
        glp.leftMargin = dp(8);
        bar.addView(goBtn, glp);
        TextView more = text(22, Look.INK, true);
        more.setText("⋮");
        more.setGravity(Gravity.CENTER);
        more.setContentDescription(L.s(R.string.cd_menu));
        more.setOnClickListener(this::pageMenu);
        bar.addView(more, new LinearLayout.LayoutParams(dp(40), dp(48)));
        root.addView(bar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(BG));
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(2)));

        // --- tarayıcı (+ üstünde açılan kumanda)
        FrameLayout webBox = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportMultipleWindows(true);              // window.open -> onCreateWindow -> engelle
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        installHooks();
        webBox.addView(web, new FrameLayout.LayoutParams(-1, -1));

        banner = text(13, Look.INK, false);
        banner.setBackground(round(0xF023272E, 14));
        banner.setPadding(dp(14), dp(12), dp(14), dp(12));
        banner.setVisibility(View.GONE);
        banner.setOnClickListener(v -> {
            if (pendingRedirect != null) { String u = pendingRedirect; pendingRedirect = null; banner.setVisibility(View.GONE); web.loadUrl(u); }
        });
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        blp.setMargins(dp(12), 0, dp(12), dp(12));
        webBox.addView(banner, blp);

        android.widget.ScrollView remoteScroll = new android.widget.ScrollView(this);
        remoteScroll.setBackgroundColor(BG);
        remoteScroll.setFillViewport(true);
        remote = buildRemote();
        remoteScroll.addView(remote);
        remoteScroll.setVisibility(View.GONE);
        remoteScroll.setClickable(true);
        remoteBox = remoteScroll;
        webBox.addView(remoteScroll, new FrameLayout.LayoutParams(-1, -1));
        root.addView(webBox, new LinearLayout.LayoutParams(-1, 0, 1));

        // --- kontrol masası
        LinearLayout d = new LinearLayout(this);
        d.setOrientation(LinearLayout.VERTICAL);
        d.setBackgroundColor(Look.DECK);
        d.setPadding(dp(14), dp(10), dp(14), dp(14));
        deck = d;

        TextView live = text(14, Look.WHITE, true);
        live.setText(L.s(R.string.live_bar));
        live.setGravity(Gravity.CENTER_VERTICAL);
        live.setPadding(dp(14), 0, dp(14), 0);
        live.setMinHeight(dp(44));
        live.setBackground(round(0xFF3A1513, 12));
        live.setTextColor(0xFFFF6B61);
        live.setVisibility(View.GONE);
        live.setOnClickListener(v -> showRemote(true));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
        llp.bottomMargin = dp(10);
        d.addView(live, llp);
        liveBar = live;

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setMinimumHeight(dp(36));
        status.setPadding(dp(2), 0, dp(2), dp(8));
        tvLed = Look.led(this, Look.OFF, 9);
        status.addView(tvLed);
        tvChip = text(13, Look.INK, true);
        tvChip.setPadding(dp(8), 0, dp(8), 0);
        tvChip.setSingleLine(true);
        tvChip.setEllipsize(TextUtils.TruncateAt.END);
        status.addView(tvChip, new LinearLayout.LayoutParams(0, -2, 1));
        status.setOnClickListener(v -> askManualIp());
        blockedText = text(12, DIM, false);
        status.addView(blockedText);
        d.addView(status);

        LinearLayout key = new LinearLayout(this);
        key.setGravity(Gravity.CENTER_VERTICAL);
        key.setPadding(dp(18), 0, dp(18), dp(4));
        key.setMinimumHeight(dp(66));
        key.setBackground(Look.key(this, 16));
        castLed = Look.led(this, Look.OFF, 16);
        key.addView(castLed);
        castButton = text(18, Look.WHITE, true);
        castButton.setTypeface(Look.weight(800));
        castButton.setPadding(dp(14), 0, dp(8), 0);
        castButton.setSingleLine(true);
        castButton.setEllipsize(TextUtils.TruncateAt.END);
        key.addView(castButton, new LinearLayout.LayoutParams(0, -2, 1));
        castHint = text(12, DIM, true);
        key.addView(castHint);
        key.setOnClickListener(v -> castClicked());
        key.setOnLongClickListener(v -> { watchLater(); return true; });   // save the page on the TV, play it later from there
        Look.pressable(key);
        castKey = key;
        d.addView(key, new LinearLayout.LayoutParams(-1, -2));
        root.addView(d);

        setContentView(root);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(Look.DECK);
        updateBottom();
    }

    private View remoteBox;
    private TextView castHint;

    /** Tam ekran kumanda: program monitörü, ilerleme, büyük tuşlar ve ayar kutuları. */
    private LinearLayout buildRemote() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(4), dp(16), dp(16));

        TextView back = text(14, DIM, true);
        back.setText(L.s(R.string.back_to_browser));
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setMinHeight(dp(48));
        back.setOnClickListener(v -> showRemote(false));
        r.addView(back);

        // program monitörü
        LinearLayout pgm = new LinearLayout(this);
        pgm.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pbg = round(PANEL, 18);
        pbg.setStroke(dp(2), ACCENT);
        pgm.setBackground(pbg);
        pgm.setPadding(dp(16), dp(14), dp(16), dp(18));
        remoteTag = text(11, Look.WHITE, true);
        remoteTag.setLetterSpacing(.1f);
        remoteTag.setPadding(dp(9), dp(5), dp(9), dp(5));
        remoteTag.setBackground(round(ACCENT, 7));
        LinearLayout.LayoutParams tg = new LinearLayout.LayoutParams(-2, -2);
        pgm.addView(remoteTag, tg);
        remoteTitle = text(22, Look.WHITE, true);
        remoteTitle.setTypeface(Look.weight(800));
        remoteTitle.setMaxLines(2);
        remoteTitle.setEllipsize(TextUtils.TruncateAt.END);
        remoteTitle.setLineSpacing(dp(2), 1f);
        remoteTitle.setPadding(0, dp(16), 0, dp(6));
        pgm.addView(remoteTitle);
        remoteTime = text(13, DIM, false);
        remoteTime.setLineSpacing(dp(2), 1f);
        pgm.addView(remoteTime);
        r.addView(pgm);

        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        seek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF4B515A));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(Look.WHITE));
        seek.setPadding(dp(4), 0, dp(4), 0);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            double dur;
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { if (fromUser && dur > 0) posText.setText(time(p / 1000.0 * dur)); }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; dur = sb.getTag() instanceof Double ? (Double) sb.getTag() : 0; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                if (dur > 0) control("seek", sb.getProgress() / 1000.0 * dur);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(40));
        slp.topMargin = dp(10);
        r.addView(seek, slp);
        LinearLayout times = new LinearLayout(this);
        times.setPadding(dp(4), 0, dp(4), 0);
        posText = text(12, DIM, true);
        durText = text(12, DIM, true);
        durText.setGravity(Gravity.END);
        times.addView(posText, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(durText, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(times);

        LinearLayout keys = new LinearLayout(this);
        keys.setPadding(0, dp(18), 0, 0);
        TextView back10 = keyButton("−10", 18);
        back10.setContentDescription(L.s(R.string.cd_back10));
        back10.setOnClickListener(v -> control("seekBy", -10));
        playPause = keyButton("❚❚", 24);
        playPause.setBackground(Look.redKey(this, 18));
        playPause.setContentDescription(L.s(R.string.cd_playpause));
        playPause.setOnClickListener(v -> control("toggle", 0));
        TextView fwd10 = keyButton("+10", 18);
        fwd10.setContentDescription(L.s(R.string.cd_fwd10));
        fwd10.setOnClickListener(v -> control("seekBy", 10));
        keys.addView(back10, keyLp(1f, dp(76), true));
        keys.addView(playPause, keyLp(1.35f, dp(76), true));
        keys.addView(fwd10, keyLp(1f, dp(76), false));
        r.addView(keys);

        LinearLayout vol = new LinearLayout(this);
        vol.setPadding(0, dp(10), 0, 0);
        TextView vd = keyButton(L.s(R.string.vol_down), 15);
        vd.setOnClickListener(v -> control("volDown", 0));
        TextView vu = keyButton(L.s(R.string.vol_up), 15);
        vu.setOnClickListener(v -> control("volUp", 0));
        vol.addView(vd, keyLp(1f, dp(52), true));
        vol.addView(vu, keyLp(1f, dp(52), false));
        r.addView(vol);

        LinearLayout g1 = new LinearLayout(this), g2 = new LinearLayout(this);
        g1.setPadding(0, dp(18), 0, 0);
        g2.setPadding(0, dp(10), 0, 0);
        audioVal = chip(g1, L.s(R.string.chip_audio), L.s(R.string.choose), v -> pickTrack("audio"), true);
        subVal = chip(g1, L.s(R.string.chip_subs), L.s(R.string.choose), v -> pickTrack("text"), false);
        qualVal = chip(g2, L.s(R.string.chip_quality), L.s(R.string.auto), v -> pickTrack("video"), true);
        setVal = chip(g2, L.s(R.string.chip_settings), L.s(R.string.speed_sleep), v -> settingsMenu(), false);
        r.addView(g1);
        r.addView(g2);

        nextEpBtn = keyButton(L.s(R.string.next_episode), 16);
        nextEpBtn.setOnClickListener(v -> openNextEpisode());
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, dp(56));
        nlp.topMargin = dp(14);
        r.addView(nextEpBtn, nlp);

        View spacer = new View(this);
        r.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView stop = text(14, DIM, true);
        stop.setText(L.s(R.string.stop_casting));
        stop.setGravity(Gravity.CENTER);
        stop.setMinHeight(dp(52));
        stop.setOnClickListener(v -> {
            control("stop", 0);
            castingActive = false;
            showRemote(false);
            RemoteNotification.hide(this);
            FileServer.stop(this);
        });
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.topMargin = dp(12);
        r.addView(stop, stlp);
        return r;
    }

    private LinearLayout.LayoutParams keyLp(float weight, int h, boolean gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, h, weight);
        if (gap) lp.rightMargin = dp(10);
        return lp;
    }

    private TextView keyButton(String label, float sp) {
        TextView b = text(sp, Look.WHITE, true);
        b.setTypeface(Look.weight(800));
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, 0, 0, dp(3));
        b.setBackground(Look.key(this, 14));
        Look.pressable(b);
        return b;
    }

    private TextView chip(LinearLayout row, String label, String value, View.OnClickListener l, boolean gap) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(PANEL, 12));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setMinimumHeight(dp(60));
        c.addView(Look.label(this, label, DIM));
        TextView v = text(15, Look.WHITE, true);
        v.setText(value);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setPadding(0, dp(5), 0, 0);
        c.addView(v);
        c.setOnClickListener(l);
        row.addView(c, keyLp(1f, -2, gap));
        return v;
    }

    private TextView nextEpBtn;
    private String castPage;

    /** Dizinin sonraki bölümünün sayfasını açar; video yakalanınca "TV'de oynat" ile gönderilir. */
    private void openNextEpisode() {
        String next = Pages.nextEpisode(castPage != null ? castPage : pageUrl);
        if (next == null) return;
        showRemote(false);
        go(next);
        showBanner(L.s(R.string.next_episode_opening), null);
    }

    // ---------------- YouTube: TV'deki YouTube uygulamasında, aynı saniyeden
    private static final Pattern YT_ID = Pattern.compile("(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|live/|embed/)|youtu\\.be/)([A-Za-z0-9_-]{11})");

    static String youTubeId(String url) {
        if (url == null) return null;
        Matcher m = YT_ID.matcher(url);
        return m.find() ? m.group(1) : null;
    }

    private void chooseYouTube(String id, boolean music) {
        if (isFinishing() || isDestroyed()) return;
        boolean tr = Lang.current(this).startsWith("tr");
        new android.app.AlertDialog.Builder(this).setTitle(music ? "YouTube Music" : "YouTube")
            .setItems(new String[]{tr ? "TV’de oynat" : "Play on TV", tr ? "Sedir’de alarm olarak ayarla" : "Use as a Sedir alarm"}, (dialog, which) -> {
                if (which == 0) { castYouTube(id); return; }
                if (!tv.connected()) { askManualIp(); return; }
                try {
                    tv.post("/alarm-song", new JSONObject().put("id", id).put("music", music), (r, e) -> {
                        if (e instanceof Tv.PairingRequired || isFinishing() || isDestroyed()) return;
                        boolean ok = r != null && r.optBoolean("ok");
                        Sheet.message(this, tr ? "Sedir alarmı" : "Sedir alarm", ok
                            ? (tr ? "TV’de Alarm → Yeni alarm → Telefondan seç bölümünü aç. Saati seçip alarmı kaydet." : "On TV open Alarm → New alarm → From phone. Choose a time and save.")
                            : (tr ? "Gönderilemedi. Zapla TV ve Sedir’i güncelle, ardından tekrar dene." : "Could not send. Update Zapla TV and Sedir, then retry."), L.s(R.string.ok));
                    });
                } catch (org.json.JSONException ignored) { }
            }).show();
    }

    private void castYouTube(String id) {
        if (!tv.connected()) { askManualIp(); return; }
        web.evaluateJavascript("(function(){var v=document.querySelector('video');if(!v)return 0;v.pause();return Math.floor(v.currentTime||0);})()", t -> {
            int sec = 0;
            try { sec = Integer.parseInt(t.replaceAll("[^0-9]", "")); } catch (Exception ignored) { }
            try {
                JSONObject body = new JSONObject().put("id", id).put("t", sec);
                castButton.setText(L.s(R.string.sending));
                tv.post("/youtube", body, (res, err) -> {
                    updateBottom();
                    if (err instanceof Tv.PairingRequired) return;
                    if (res != null && "tv_app_closed".equals(res.optString("error"))) { tvAppClosed(); return; }
                    if (err != null || res == null || !res.optBoolean("ok")) {
                        if (res != null && "no_youtube".equals(res.optString("error")))
                            Sheet.message(this, L.s(R.string.no_youtube_title), L.s(R.string.no_youtube_body), L.s(R.string.ok));
                        else tvUnreachable();
                        return;
                    }
                    Pages.add(prefs, Pages.WATCHED, pageUrl, web.getTitle());
                    Toast.makeText(this, L.s(R.string.opened_in_youtube), Toast.LENGTH_SHORT).show();
                });
            } catch (Exception ignored) { }
        });
    }

    /** Kumandayı aç/kapat; kapalıyken yayın sürüyorsa masada "YAYINDA" şeridi kalır. */
    private void showRemote(boolean show) {
        remoteBox.setVisibility(show ? View.VISIBLE : View.GONE);
        deck.setVisibility(show ? View.GONE : View.VISIBLE);
        liveBar.setVisibility(!show && castingActive ? View.VISIBLE : View.GONE);
        if (show) {
            castingActive = true;
            hideKeyboard();
            castPage = pageUrl;
            nextEpBtn.setVisibility(Pages.nextEpisode(castPage) != null ? View.VISIBLE : View.GONE);
            remoteTag.setText(L.s(R.string.on_air_tag, (tv.name == null ? "TV" : tv.name).toUpperCase(Locale.getDefault())));
        }
    }

    // ------------------------------------------------------------------ gezinme
    private void go(String input) {
        String s = input.trim();
        if (s.isEmpty()) return;
        String url;
        if (s.matches("(?i)^https?://.*")) url = s;
        else if (s.contains(".") && !s.contains(" ")) url = "https://" + s;
        else url = "https://www.google.com/search?q=" + Uri.encode(s);
        hideKeyboard();
        web.loadUrl(url);
    }

    private void hideKeyboard() {
        address.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(address.getWindowToken(), 0);
    }

    private static String esc(String s) { return android.text.Html.escapeHtml(s == null ? "" : s); }

    /** "3 sa önce", "dün" gibi kısa zaman. */
    private static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return L.s(R.string.ago_now);
        if (m < 60) return L.s(R.string.ago_min, (int) m);
        if (m < 24 * 60) return L.s(R.string.ago_hour, (int) (m / 60));
        if (m < 48 * 60) return L.s(R.string.ago_yesterday);
        return L.s(R.string.ago_days, (int) (m / 1440));
    }

    private void showStartPage() {
        StringBuilder watched = new StringBuilder();
        for (JSONObject w : Pages.list(prefs, Pages.WATCHED)) {
            String page = w.optString("url"), next = Pages.nextEpisode(page);
            watched.append("<div class='card'><a class='site' href='").append(esc(page)).append("'><i class='live'></i><span>")
                    .append(esc(w.optString("title"))).append("<small>").append(esc(Uri.parse(page).getHost())).append(" · ")
                    .append(ago(w.optLong("time"))).append("</small></span></a>");
            if (next != null) watched.append("<a class='next' href='").append(esc(next)).append("'>").append(esc(L.s(R.string.next_episode))).append("</a>");
            watched.append("</div>");
        }
        StringBuilder marks = new StringBuilder();
        for (String[] b : bookmarks())
            marks.append("<a class='site' href='").append(esc(b[1])).append("'><i class='on'></i><span>")
                    .append(esc(b[0])).append("<small>").append(esc(String.valueOf(Uri.parse(b[1]).getHost())))
                    .append("</small></span></a>");
        StringBuilder links = new StringBuilder();
        for (JSONObject p : Pages.list(prefs, Pages.VISITED)) {
            String u = p.optString("url");
            String t = p.optString("title");
            links.append("<a class='site' href='").append(esc(u)).append("'><i></i><span>").append(esc(t.isEmpty() ? u : t))
                    .append("<small>").append(esc(u.replaceFirst("^https?://(www\\.)?", ""))).append("</small></span></a>");
        }
        boolean fresh = watched.length() == 0 && marks.length() == 0 && links.length() == 0;
        String html = "<!doctype html><html lang='" + Lang.current(this) + "'><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>@font-face{font-family:M;src:url('/manrope.ttf');font-weight:200 800}"
                + "*{box-sizing:border-box}body{margin:0;background:#111316;color:#e9edf2;font-family:M,sans-serif;padding:26px 16px 32px;-webkit-tap-highlight-color:transparent}"
                + ".mark{font-size:12px;font-weight:800;letter-spacing:.14em;color:#8a919b}"
                + "h1{font-size:30px;font-weight:800;line-height:1.1;margin:10px 0 8px;color:#fff;letter-spacing:-.01em}"
                + "p{color:#8a919b;line-height:1.5;font-size:15px;margin:0 0 22px;font-weight:500}"
                + ".steps{display:grid;gap:8px}.step{display:flex;gap:14px;align-items:center;background:#1a1d22;border-radius:14px;padding:14px;font-size:15px;font-weight:600}"
                + ".n{flex:none;width:30px;height:32px;border-radius:9px;background:linear-gradient(#2a2e35,#1f2228);border-bottom:3px solid #050607;"
                + "display:grid;place-items:center;font-weight:800;color:#fff;font-size:14px}.n.r{background:linear-gradient(#ff5147,#e2271d);border-bottom-color:#8a1009}"
                + "h2{font-size:12px;font-weight:800;letter-spacing:.12em;color:#8a919b;margin:30px 2px 10px}"
                + ".site{display:flex;align-items:center;gap:12px;background:#1a1d22;color:#fff;text-decoration:none;border-radius:14px;padding:14px;margin:0 0 8px;font-size:15px;font-weight:700;min-height:56px}"
                + ".site i{flex:none;width:9px;height:9px;border-radius:50%;background:#3a3f47}.site i.on{background:#2fd06b}.site i.live{background:#ff3b30}"
                + ".site span{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.site small{display:block;color:#8a919b;font-weight:500;font-size:12px;margin-top:3px;overflow:hidden;text-overflow:ellipsis}"
                + ".card{background:#1a1d22;border-radius:14px;margin:0 0 8px;overflow:hidden}.card .site{margin:0;border-radius:0}"
                + ".next{display:flex;align-items:center;justify-content:center;min-height:48px;margin:0 10px 10px;border-radius:12px;color:#fff;text-decoration:none;font-weight:800;font-size:15px;"
                + "background:linear-gradient(#ff5147,#e2271d);border-bottom:3px solid #8a1009}</style></head><body>"
                + "<div class='mark'>" + Look.BRAND.toUpperCase(Locale.ROOT) + "</div>"
                + (fresh ? "<h1>" + esc(L.s(R.string.start_h1)).replace("\n", "<br>") + "</h1><p>" + esc(L.s(R.string.start_lead)) + "</p>"
                + "<div class='steps'><div class='step'><span class='n'>1</span>" + esc(L.s(R.string.start_step1)) + "</div>"
                + "<div class='step'><span class='n'>2</span>" + esc(L.s(R.string.start_step2)) + "</div>"
                + "<div class='step'><span class='n r'>3</span>" + esc(L.s(R.string.start_step3)) + "</div></div>" : "")
                + (watched.length() == 0 ? "" : "<h2>" + esc(L.s(R.string.sec_watched)) + "</h2>" + watched)
                + (marks.length() == 0 ? "" : "<h2>" + esc(L.s(R.string.sec_bookmarks)) + "</h2>" + marks)
                + (links.length() == 0 ? "" : "<h2>" + esc(L.s(R.string.sec_visited)) + "</h2>" + links)
                + "</body></html>";
        sniffer.clear();
        pageUrl = "";
        address.setText("");
        web.loadDataWithBaseURL("https://start.zapla/", html, "text/html", "utf-8", null);
        updateBottom();
    }

    // ---------------- yer imleri ve masaüstü görünümü
    private static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private List<String[]> bookmarks() {
        List<String[]> l = new ArrayList<>();
        for (String line : prefs.getString("bookmarks", "").split("\n")) {
            int i = line.indexOf('|');
            if (i > 0) l.add(new String[]{line.substring(0, i), line.substring(i + 1)});
        }
        return l;
    }

    private void saveBookmarks(List<String[]> l) {
        StringBuilder sb = new StringBuilder();
        for (String[] b : l) sb.append(b[0].replace("|", " ").replace("\n", " ")).append('|').append(b[1]).append('\n');
        prefs.edit().putString("bookmarks", sb.toString()).apply();
    }

    private boolean isBookmarked(String url) {
        for (String[] b : bookmarks()) if (b[1].equals(url)) return true;
        return false;
    }

    private void pageMenu(View anchor) {
        boolean onPage = pageUrl != null && !pageUrl.isEmpty();
        boolean marked = onPage && isBookmarked(pageUrl);
        boolean desktop = prefs.getBoolean("desktop", false);
        List<Sheet.Row> rows = new ArrayList<>();
        if (onPage) rows.add(new Sheet.Row(marked ? L.s(R.string.menu_bookmark_remove) : L.s(R.string.menu_bookmark_add), null, () -> pageAction(1, onPage, marked, desktop)));
        rows.add(new Sheet.Row(L.s(R.string.menu_desktop), L.s(R.string.menu_desktop_sub), () -> pageAction(2, onPage, marked, desktop))
                .selected(desktop).tag(desktop ? L.s(R.string.tag_on) : null));
        if (onPage) rows.add(new Sheet.Row(L.s(R.string.menu_reload), null, () -> pageAction(3, onPage, marked, desktop)));
        rows.add(new Sheet.Row(L.s(R.string.menu_start), null, () -> pageAction(4, onPage, marked, desktop)));
        rows.add(new Sheet.Row(L.s(R.string.menu_local), L.s(R.string.menu_local_sub), () -> pageAction(5, onPage, marked, desktop)));
        if (onPage) {
            boolean off = adblockOff();
            rows.add(new Sheet.Row(off ? L.s(R.string.menu_adblock_on) : L.s(R.string.menu_adblock_off),
                    off ? L.s(R.string.menu_adblock_off_now, pageSite) : L.s(R.string.menu_adblock_hint),
                    this::toggleAdblockHere).selected(off).tag(off ? L.s(R.string.tag_off) : null));
        }
        String lt = Lang.tag(this);
        rows.add(new Sheet.Row(L.s(R.string.menu_language), lt.isEmpty() ? L.s(R.string.lang_system) : Lang.nativeName(lt), this::languagePicker));
        rows.add(new Sheet.Row(L.s(R.string.menu_legal), L.s(R.string.menu_legal_sub),
                () -> startActivity(new Intent(this, LegalActivity.class))));
        Sheet.list(this, L.s(R.string.menu_title), null, rows);
    }

    private boolean pageAction(int id, boolean onPage, boolean marked, boolean desktop) {
        {
            switch (id) {
                case 1: {
                    List<String[]> l = bookmarks();
                    if (marked) l.removeIf(b -> b[1].equals(pageUrl));
                    else l.add(0, new String[]{web.getTitle() == null || web.getTitle().isEmpty() ? Uri.parse(pageUrl).getHost() : web.getTitle(), pageUrl});
                    saveBookmarks(l);
                    Toast.makeText(this, marked ? L.s(R.string.bookmark_removed) : L.s(R.string.bookmark_added), Toast.LENGTH_SHORT).show();
                    return true;
                }
                case 2:
                    prefs.edit().putBoolean("desktop", !desktop).apply();
                    applyDesktopMode();
                    if (onPage) web.reload();
                    Toast.makeText(this, !desktop ? L.s(R.string.desktop_on) : L.s(R.string.desktop_off), Toast.LENGTH_SHORT).show();
                    return true;
                case 3: web.reload(); return true;
                case 4: showStartPage(); return true;
                case 5: pick("video/*", PICK_VIDEO); return true;
            }
            return false;
        }
    }

    // ---------------- telefondaki video
    private static final int PICK_VIDEO = 10;

    private void pick(String type, int code) {
        if (!tv.connected()) { askManualIp(); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        try { startActivityForResult(i, code); }
        catch (Exception e) { Toast.makeText(this, L.s(R.string.picker_failed), Toast.LENGTH_LONG).show(); }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (code == PICK_VIDEO) castLocalVideo(u);
    }

    /** Telefondaki videoyu küçük bir yerel sunucuyla TV'ye açar. */
    private void castLocalVideo(Uri u) {
        Toast.makeText(this, L.s(R.string.local_preparing), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String url = FileServer.share(this, u);
                String name = FileServer.displayName(this, u);
                String t = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
                JSONObject body = new JSONObject().put("url", url).put("title", t).put("type", "file").put("headers", new JSONObject());
                ui.post(() -> tv.post("/play", body, (res, err) -> {
                    if (err instanceof Tv.PairingRequired) return;
                    if (res != null && "tv_app_closed".equals(res.optString("error"))) { tvAppClosed(); return; }
                    if (res == null || !res.optBoolean("ok")) { tvUnreachable(); return; }
                    remoteTitle.setText(t);
                    showRemote(true);
                    notifPlaying = null;
                    RemoteNotification.show(this, t, true);
                }));
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, L.s(R.string.local_failed, e.getMessage()), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private String mobileUa;

    private void applyDesktopMode() {
        WebSettings s = web.getSettings();
        if (mobileUa == null) mobileUa = s.getUserAgentString();
        boolean d = prefs.getBoolean("desktop", false);
        s.setUserAgentString(d ? DESKTOP_UA : mobileUa);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
    }

    /** Açılan sayfanın tam adresini (yalnızca site adını değil) ve başlığını hatırla. */
    private void remember(String url, String title) {
        String host = Uri.parse(url).getHost();
        if (host == null || host.equals("start.zapla") || AdBlock.isSearchEngine(host)) return;
        Pages.add(prefs, Pages.VISITED, url, title);
    }

    private void showBanner(String msg, String redirect) {
        pendingRedirect = redirect;
        banner.setText(msg);
        banner.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideBanner);
        ui.postDelayed(hideBanner, 4500);
    }

    private final Runnable hideBanner = () -> { banner.setVisibility(View.GONE); pendingRedirect = null; };

    private void countBlocked() {
        blocked++;
        ui.post(this::updateBottom);
    }

    // ------------------------------------------------------------------ WebView
    private static final WebResourceResponse EMPTY() {
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }

    /** Sayfanın (ve service worker'ının) her isteği: reklamı engelle, video/altyazı yakala. */
    private WebResourceResponse inspect(WebResourceRequest r) {
        Uri u = r.getUrl();
        if (!adblockOff() && AdBlock.blocked(u)) { countBlocked(); return AdBlock.replacement(u); }
        Map<String, String> h = r.getRequestHeaders();
        String accept = h == null ? null : h.get("Accept");
        if (!r.isForMainFrame() && accept != null && accept.startsWith("text/html")) lastFrameUrl = u.toString();
        String ref = lastFrameUrl != null ? lastFrameUrl : pageUrl;
        if (sniffer.offer(u.toString(), h, ref)) ui.post(MainActivity.this::onVideoFound);
        else if (sniffer.offerSubtitle(u.toString(), h, ref)) ui.post(MainActivity.this::updateBottom);
        return null;
    }

    /** Kullanıcı bu sitede reklam engelini kapattı mı (video engellendiğinde çıkış yolu). */
    private boolean adblockOff() {
        String s = pageSite;
        return s != null && !s.isEmpty() && prefs.getStringSet("noblock", java.util.Collections.emptySet()).contains(s);
    }

    private void toggleAdblockHere() {
        java.util.Set<String> set = new java.util.HashSet<>(prefs.getStringSet("noblock", java.util.Collections.emptySet()));
        boolean off = set.contains(pageSite);
        if (off) set.remove(pageSite); else set.add(pageSite);
        prefs.edit().putStringSet("noblock", set).apply();
        Toast.makeText(this, off ? L.s(R.string.adblock_back_on) : L.s(R.string.adblock_turned_off, pageSite), Toast.LENGTH_LONG).show();
        web.reload();
    }

    /** Tüm çerçevelere içerik dinleyicisini kur (gömülü oynatıcılar, blob listeler). */
    private void installHooks() {
        java.util.Set<String> all = new java.util.HashSet<>(java.util.Collections.singletonList("*"));
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER))
                androidx.webkit.WebViewCompat.addWebMessageListener(web, "zapla", all, (view, msg, origin, isMain, reply) -> onHookMessage(msg.getData()));
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, Hook.SCRIPT, all);
            else hookFallback = true;   // eski WebView: sayfa yüklenince ana çerçeveye ekle
        } catch (Exception e) { hookFallback = true; }
        // service worker üzerinden yapılan istekler de görünsün
        try {
            android.webkit.ServiceWorkerController.getInstance().setServiceWorkerClient(new android.webkit.ServiceWorkerClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) { return inspect(r); }
            });
        } catch (Exception ignored) { }
    }

    private boolean hookFallback;

    /** Dinleyiciden gelen bildirim: {type: list|blob|media, url, text, frame} */
    private void onHookMessage(String data) {
        if (data == null) return;
        try {
            JSONObject o = new JSONObject(data);
            String type = o.optString("type"), url = o.optString("url"), text = o.optString("text"), frame = o.optString("frame", pageUrl);
            switch (type) {
                case "list":
                    if (sniffer.offerList(url, text, frame)) onVideoFound();
                    break;
                case "media":
                    if (sniffer.offerFile(url, frame)) onVideoFound();
                    break;
                case "dash":
                    if (sniffer.offerDash(url, frame)) onVideoFound();
                    break;
                case "sub": {
                    JSONObject meta = text.isEmpty() ? new JSONObject() : new JSONObject(text);
                    String lang = meta.optString("lang").toLowerCase(Locale.ROOT);
                    if (lang.length() > 2 && lang.startsWith("tur")) lang = "tr";
                    Map<String, String> sh = new java.util.HashMap<>();
                    sh.put("Referer", frame);
                    if (sniffer.offerSubtitle(url, lang, meta.optString("label"), sh)) updateBottom();
                    break;
                }
                case "blob":
                    // sayfada çözülmüş liste: göreli adresleri çöz, telefondan TV'ye sun
                    new Thread(() -> {
                        try {
                            String fixed = absolutize(text, frame);
                            if (fixed.contains("blob:")) return;   // iç içe blob listeler TV'den alınamaz
                            String served = FileServer.serveText(this, fixed);
                            ui.post(() -> { if (sniffer.offerList(served, fixed, frame)) onVideoFound(); });
                        } catch (Exception ignored) { }
                    }).start();
                    break;
            }
        } catch (Exception ignored) { }
    }

    /** Listedeki göreli parça adreslerini çerçeve adresine göre tam adrese çevirir. */
    private static String absolutize(String text, String base) {
        StringBuilder sb = new StringBuilder();
        java.util.regex.Pattern uriAttr = java.util.regex.Pattern.compile("URI=\"([^\"]+)\"");
        for (String line : text.split("\n")) {
            String l = line.trim();
            try {
                if (!l.isEmpty() && !l.startsWith("#") && !l.matches("(?i)^(https?|blob):.*"))
                    l = new java.net.URL(new java.net.URL(base), l).toString();
                else if (l.startsWith("#") && l.contains("URI=\"")) {
                    java.util.regex.Matcher m = uriAttr.matcher(l);
                    StringBuffer out = new StringBuffer();
                    while (m.find()) {
                        String v = m.group(1);
                        if (!v.matches("(?i)^(https?|blob|data):.*")) v = new java.net.URL(new java.net.URL(base), v).toString();
                        m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement("URI=\"" + v + "\""));
                    }
                    m.appendTail(out);
                    l = out.toString();
                }
            } catch (Exception ignored) { }
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            // başlangıç sayfasının yazı tipi uygulamanın içinden
            if ("https://start.zapla/manrope.ttf".equals(r.getUrl().toString())) {
                try { return new WebResourceResponse("font/ttf", null, getAssets().open("fonts/manrope.ttf")); }
                catch (Exception ignored) { }
            }
            return inspect(r);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            String scheme = u.getScheme() == null ? "" : u.getScheme();
            if (!scheme.equals("http") && !scheme.equals("https")) { countBlocked(); return true; } // intent://, market:// vb.
            if (adblockOff()) return false;
            if (AdBlock.blocked(u)) { countBlocked(); showBanner(L.s(R.string.redirect_blocked), null); return true; }
            if (!r.isForMainFrame()) return false;
            String target = AdBlock.site(u.getHost());
            boolean crossSite = !pageSite.isEmpty() && !target.equals(pageSite) && !AdBlock.isSearchEngine(pageSite) && !pageSite.equals("start.zapla");
            if (crossSite && !r.hasGesture()) {
                countBlocked();
                showBanner(L.s(R.string.redirect_cross, u.getHost()), u.toString());
                return true;
            }
            return false;
        }

        @Override
        public void onPageStarted(WebView v, String url, Bitmap fav) {
            if (url.startsWith("https://start.zapla")) return;
            Uri u = Uri.parse(url);
            boolean newPage = !url.equals(pageUrl);
            pageUrl = url;
            pageSite = AdBlock.site(u.getHost());
            lastFrameUrl = null;
            if (newPage) sniffer.clear();
            if (!address.hasFocus()) address.setText(url);
            updateBottom();
        }

        /** Tek sayfa siteleri (YouTube, bazı dizi siteleri) adresi sayfayı yenilemeden değiştirir. */
        @Override
        public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
            if (url == null || url.startsWith("https://start.zapla") || url.startsWith("data:") || url.equals(pageUrl)) return;
            Uri now = Uri.parse(url), before = Uri.parse(pageUrl == null ? "" : pageUrl);
            boolean newPath = !String.valueOf(now.getPath()).equals(String.valueOf(before.getPath()))
                    || youTubeId(url) != null && !youTubeId(url).equals(youTubeId(pageUrl));
            pageUrl = url;
            if (newPath) sniffer.clear();
            if (!address.hasFocus()) address.setText(url);
            updateBottom();
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            if (url.startsWith("https://start.zapla")) return;
            remember(url, v.getTitle());
            if (!adblockOff()) v.evaluateJavascript(CLEANER, null);
            if (hookFallback) v.evaluateJavascript(Hook.SCRIPT, null);   // eski WebView: yalnızca ana çerçeve
        }
    }

    /** Sayfadaki tıklamayı çalan şeffaf katmanları ve window.open'ı etkisizleştirir. */
    // Oynatıcının üzerindeki katmanlara (oynat düğmesi, kontrol katmanı) dokunulmaz; yalnızca başka siteye
    // bağlantı içeriyorsa (tıklama tuzağı) kaldırılır. Oynatıcının dışındaki büyük boş katmanlar kaldırılır.
    private static final String CLEANER = "(function(){try{window.open=function(){return null};"
            + "var overPlayer=function(r){var hit=false;document.querySelectorAll('video,iframe,canvas').forEach(function(p){var q=p.getBoundingClientRect();"
            + "if(q.width*q.height<20000)return;var w=Math.min(r.right,q.right)-Math.max(r.left,q.left),h=Math.min(r.bottom,q.bottom)-Math.max(r.top,q.top);"
            + "if(w>0&&h>0&&w*h>q.width*q.height*0.3)hit=true;});return hit;};"
            + "var foreignLink=function(e){var l=e.tagName==='A'?[e]:Array.prototype.slice.call(e.querySelectorAll('a[href]'));"
            + "return l.some(function(a){try{return new URL(a.href,location.href).host!==location.host;}catch(x){return false;}});};"
            + "var clean=function(){var vw=innerWidth,vh=innerHeight;document.querySelectorAll('body *').forEach(function(e){"
            + "var s=getComputedStyle(e);if((s.position==='fixed'||s.position==='absolute')&&parseInt(s.zIndex||0)>999){"
            + "var r=e.getBoundingClientRect();if(r.width*r.height>vw*vh*0.5&&!e.querySelector('video,iframe,canvas')&&(e.innerText||'').trim().length<40){"
            + "if(!overPlayer(r)||foreignLink(e))e.remove();}}});"
            + "document.querySelectorAll('iframe[src*=\"ads\"],iframe[src*=\"banner\"],ins.adsbygoogle').forEach(function(e){e.remove()});};"
            + "clean();var n=0,t=setInterval(function(){clean();if(++n>8)clearInterval(t)},1500);}catch(e){}})();";

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onCreateWindow(WebView v, boolean dialog, boolean userGesture, android.os.Message resultMsg) {
            countBlocked();   // açılır pencere
            return false;
        }

        @Override
        public void onProgressChanged(WebView v, int p) {
            progress.setProgress(p);
            progress.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE);
        }

        @Override
        public boolean onJsAlert(WebView v, String url, String message, android.webkit.JsResult result) {
            result.cancel();   // reklam uyarı kutuları
            return true;
        }
    }

    // ------------------------------------------------------------------ yayın
    private void onVideoFound() {
        updateBottom();
        if (sniffer.count() == 1) {
            castKey.animate().scaleX(1.04f).scaleY(1.04f).setDuration(150)
                    .withEndAction(() -> castKey.animate().scaleX(1f).scaleY(1f).setDuration(150).start()).start();
        }
    }

    private void updateBottom() {
        int n = sniffer.count();
        int subs = sniffer.subtitles().size();
        if (youTubeId(pageUrl) != null) {   // YouTube: akış değil, TV'nin kendi YouTube uygulaması
            castButton.setText(L.s(R.string.cast_play));
            castButton.setTextColor(Look.WHITE);
            castHint.setText(L.s(R.string.hint_youtube));
            Look.setLed(castLed, ACCENT);
            blockedText.setText(blocked == 0 ? L.s(R.string.adblock_on) : L.s(R.string.ads_blocked, blocked));
            return;
        }
        castButton.setText(n == 0 ? L.s(R.string.cast_waiting) : L.s(R.string.cast_play));
        castButton.setTextColor(n == 0 ? Look.DIM : Look.WHITE);
        castHint.setText(n == 0 ? L.s(R.string.cast_hint_press) : (n > 1 ? L.s(R.string.sources_n, n) : L.s(R.string.source_one)) + (subs > 0 ? L.s(R.string.with_subs) : ""));
        Look.setLed(castLed, n == 0 ? Look.OFF : ACCENT);
        blockedText.setText(blocked == 0 ? L.s(R.string.adblock_on) : L.s(R.string.ads_blocked, blocked));
    }

    @Override
    public void onTvChanged(String name, String host) {
        tvChip.setText(host == null ? L.s(R.string.tv_searching) : L.s(R.string.tv_connected, name == null ? "TV" : name));
        tvChip.setTextColor(host == null ? DIM : Look.INK);
        Look.setLed(tvLed, host == null ? Look.OFF : Look.GREEN);
        if (host != null) LibraryCopy.onConnected(this, tv);
    }

    private boolean pairing;

    /** TV bu telefonu tanımıyor: TV ekranında çıkan 4 haneli kodu sor. */
    @Override
    public void onPairingRequired() {
        if (pairing || isFinishing()) return;
        pairing = true;
        tv.pairStart((r, e) -> { });
        Sheet.input(this, L.s(R.string.pair_title), L.s(R.string.pair_body),
                "• • • •", InputType.TYPE_CLASS_NUMBER, null, L.s(R.string.pair_button),
                code -> tv.pairConfirm(code, (res, err) -> {
                    pairing = false;
                    boolean ok = res != null && res.optBoolean("ok");
                    Toast.makeText(this, ok ? L.s(R.string.paired) : L.s(R.string.pair_wrong), Toast.LENGTH_LONG).show();
                }),
                () -> pairing = false);
    }

    private void askManualIp() {
        Sheet.input(this, L.s(R.string.manual_title), L.s(R.string.manual_body, Look.BRAND),
                L.s(R.string.manual_hint), InputType.TYPE_CLASS_PHONE, tv.host, L.s(R.string.connect),
                ip -> tv.setManual(ip), null);
    }

    private void castClicked() {
        String yt = youTubeId(pageUrl);
        if (yt != null) { chooseYouTube(yt, "music.youtube.com".equalsIgnoreCase(android.net.Uri.parse(pageUrl).getHost())); return; }
        List<Sniffer.Video> list = sniffer.list();
        if (list.isEmpty()) {
            Toast.makeText(this, L.s(R.string.play_first), Toast.LENGTH_LONG).show();
            return;
        }
        if (!tv.connected()) { askManualIp(); return; }
        if (list.size() == 1) { send(list.get(0)); return; }
        // Tek bir ana liste varsa doğrudan onu gönder: ses ve tüm kaliteler onun içinde
        List<Sniffer.Video> masters = new ArrayList<>();
        for (Sniffer.Video v : list) if (v.kind.equals("master")) masters.add(v);
        if (masters.size() == 1) { send(masters.get(0)); return; }

        // Görüntü, ses ve diğer kaliteler ayrı listelerdeyse hepsini birlikte gönder
        List<Sniffer.Video> pageVids = new ArrayList<>(), allVids = new ArrayList<>(), auds = new ArrayList<>();
        for (Sniffer.Video v : list) {
            if (!v.type.equals("hls") || v.likelyAd()) continue;
            if (v.kind.equals("audio")) auds.add(v);
            else if (v.kind.equals("media")) { allVids.add(v); if (!v.sibling) pageVids.add(v); }
        }
        final Sniffer.Video mainVideo = !pageVids.isEmpty() ? pageVids.get(0) : allVids.isEmpty() ? null : allVids.get(0);
        // Diğer kaliteler: sayfanın yüklediği önce, sonra bulunanlar
        final List<Sniffer.Video> qualities = new ArrayList<>();
        if (mainVideo != null) { qualities.add(mainVideo); for (Sniffer.Video v : allVids) if (v != mainVideo) qualities.add(v); }
        // Tüm ses listeleri (ör. Türkçe dublaj + orijinal), sayfanın yüklediği sırayla
        final List<Sniffer.Video> allAudio = new ArrayList<>(auds);
        allAudio.sort((a, b) -> Long.compare(a.time, b.time));
        // Ses listesi tanınamadıysa sayfanın yüklediği ikinci listeyi ses adayı say; TV hangisinin ne olduğunu kendisi ayırır
        final boolean guessedAudio = allAudio.isEmpty() && pageVids.size() >= 2;
        if (guessedAudio) allAudio.add(pageVids.get(1));

        // Kısa reklam klipleri ve bulunan diğer kaliteler dışında tek bir video varsa doğrudan gönder
        List<Sniffer.Video> real = new ArrayList<>();
        for (Sniffer.Video v : list) if (!v.likelyAd() && !v.sibling && !v.kind.equals("audio")) real.add(v);
        if (mainVideo != null && !guessedAudio && (pageVids.size() == 1 || real.size() == 1)) { send(mainVideo, allAudio, qualities); return; }
        if (real.size() == 1 && mainVideo == null) { send(real.get(0)); return; }

        final List<Sheet.Row> rows = new ArrayList<>();
        if (mainVideo != null && !allAudio.isEmpty()) {
            rows.add(new Sheet.Row(L.s(R.string.src_combined),
                    (allAudio.size() > 1 ? L.s(R.string.src_langs, allAudio.size()) : L.s(R.string.src_audio_separate))
                            + (qualities.size() > 1 ? L.s(R.string.src_qualities, qualities.size()) : ""),
                    () -> send(mainVideo, allAudio, qualities)).selected(true).tag(L.s(R.string.recommended)));
        }
        for (int i = 0; i < list.size(); i++) {
            final Sniffer.Video v = list.get(i);
            String[] parts = v.label().split("\n", 2);
            Sheet.Row row = new Sheet.Row(parts[0], parts.length > 1 ? parts[1] : "", () -> send(v)).dim(v.likelyAd());
            if (rows.isEmpty()) row.selected(true).tag(L.s(R.string.recommended));
            rows.add(row);
        }
        Sheet.list(this, L.s(R.string.sources_title), L.s(R.string.sources_body, list.size()), rows);
    }

    private void send(Sniffer.Video v) { send(v, new ArrayList<>(), new ArrayList<>()); }

    /** "Watch later on TV": only the page goes; the TV finds the video on it when the viewer picks it there. */
    private void watchLater() {
        if (pageUrl == null || !pageUrl.startsWith("http")) { Toast.makeText(this, L.s(R.string.later_no_page), Toast.LENGTH_SHORT).show(); return; }
        if (!tv.connected()) { askManualIp(); return; }
        try {
            JSONObject body = new JSONObject().put("page", pageUrl).put("title", web.getTitle() == null ? "" : web.getTitle());
            tv.post("/later", body, (res, err) -> {
                if (err instanceof Tv.PairingRequired) return;
                if (err != null || res == null || !res.optBoolean("ok")) { tvUnreachable(); return; }
                Toast.makeText(this, L.s(R.string.later_ok), Toast.LENGTH_LONG).show();
            });
        } catch (Exception e) {
            Toast.makeText(this, L.s(R.string.send_failed, e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    /** TV cevap vermedi: Zapla TV kapalıdır (çıkınca kapanır) ya da ağ farklıdır. */
    private void tvUnreachable() {
        Sheet.message(this, L.s(R.string.open_tv_title, Look.BRAND), L.s(R.string.unreachable_body, Look.BRAND), L.s(R.string.ok));
    }

    /** TV'de başka bir uygulama açık ve Cast TV öne gelemiyor. */
    private void tvAppClosed() {
        Sheet.message(this, L.s(R.string.open_tv_title, Look.BRAND), L.s(R.string.appclosed_body, Look.BRAND), L.s(R.string.ok));
    }

    private org.json.JSONArray subtitlesJson() {
        org.json.JSONArray arr = new org.json.JSONArray();
        try {
            for (Sniffer.Sub s : sniffer.subtitles())
                arr.put(new JSONObject().put("url", s.url).put("lang", s.lang).put("label", s.label).put("headers", new JSONObject(s.headers)));
        } catch (Exception ignored) { }
        return arr;
    }

    private void send(Sniffer.Video v, List<Sniffer.Video> audios, List<Sniffer.Video> qualities) {
        try {
            org.json.JSONArray aus = new org.json.JSONArray(), vus = new org.json.JSONArray();
            for (Sniffer.Video a : audios) aus.put(a.url);
            for (Sniffer.Video q : qualities) vus.put(q.url);
            JSONObject body = new JSONObject()
                    .put("url", v.url)
                    .put("audioUrls", aus)
                    .put("videoUrls", vus)
                    .put("subtitles", subtitlesJson())
                    .put("type", v.type)
                    .put("title", web.getTitle() == null ? "" : web.getTitle())
                    .put("page", pageUrl)   // TV kaldığı yeri bölüme göre hatırlar (tüm bölümlerin başlığı aynı olabilir)
                    .put("headers", new JSONObject(v.headers));
            castButton.setText(L.s(R.string.sending));
            tv.post("/play", body, (res, err) -> {
                updateBottom();
                if (err instanceof Tv.PairingRequired) return;   // eşleştirme penceresi açılıyor
                if (res != null && "tv_app_closed".equals(res.optString("error"))) { tvAppClosed(); return; }
                if (err != null || res == null || !res.optBoolean("ok")) { tvUnreachable(); return; }
                // Telefondaki oynatıcıyı durdur ki ses iki yerden gelmesin
                web.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause()})", null);
                remoteTitle.setText(web.getTitle());
                Pages.add(prefs, Pages.WATCHED, pageUrl, web.getTitle());
                showRemote(true);
                if (android.os.Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
                notifPlaying = null;
                RemoteNotification.show(this, web.getTitle(), true);
                Toast.makeText(this, L.s(R.string.cast_ok), Toast.LENGTH_SHORT).show();
            });
        } catch (Exception e) {
            Toast.makeText(this, L.s(R.string.send_failed, e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    /** TV'deki ses dili (dublaj) ya da altyazı seçeneklerini gösterir. */
    private void pickTrack(String which) {
        tv.get("/tracks", (res, err) -> {
            if (res == null) { Toast.makeText(this, L.s(R.string.tv_unreachable_short), Toast.LENGTH_SHORT).show(); return; }
            org.json.JSONArray arr = res.optJSONArray(which);
            List<String> labels = new ArrayList<>();
            List<Integer> values = new ArrayList<>();
            int checked = -1;
            if (which.equals("text")) {
                labels.add(L.s(R.string.tag_off));
                values.add(-1);
                if (res.optBoolean("textOff", true)) checked = 0;
            }
            if (which.equals("video") && "tracks".equals(res.optString("videoMode")) && arr != null && arr.length() > 1) {
                labels.add(L.s(R.string.auto_quality));
                values.add(-1);
                if (res.optBoolean("videoAuto", true)) checked = 0;
            }
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                JSONObject t = arr.optJSONObject(i);
                if (t.optBoolean("selected")) checked = labels.size();
                labels.add(t.optString("label"));
                values.add(i);
            }
            String now = res.optString("quality", "");
            if (which.equals("video") && (arr == null || arr.length() < 2)) {
                Toast.makeText(this, now.isEmpty() ? L.s(R.string.single_quality) : L.s(R.string.single_quality_named, now), Toast.LENGTH_LONG).show();
                return;
            }
            if (labels.isEmpty() || (which.equals("audio") && labels.size() < 2)) {
                Toast.makeText(this, which.equals("audio") ? L.s(R.string.single_audio) : L.s(R.string.no_subs), Toast.LENGTH_LONG).show();
                if (labels.isEmpty() || which.equals("audio")) return;
            }
            List<Sheet.Row> rows = new ArrayList<>();
            for (int i = 0; i < labels.size(); i++) {
                final int v = values.get(i);
                final String lbl = labels.get(i);
                rows.add(new Sheet.Row(lbl, null, () -> {
                    control(which, v);
                    if (which.equals("audio")) audioVal.setText(lbl);
                    else if (which.equals("text")) subVal.setText(lbl);
                }).selected(i == checked).tag(i == checked ? L.s(R.string.selected) : null));
            }
            Sheet.list(this, which.equals("audio") ? L.s(R.string.t_audio) : which.equals("video") ? L.s(R.string.t_quality) : L.s(R.string.t_subs),
                    which.equals("video") && !now.isEmpty() ? L.s(R.string.now_playing_q, now) : null, rows);
        });
    }

    /** Oynatma ayarları: hız, uyku zamanlayıcı, altyazı boyutu/konumu/gecikmesi. */
    private void settingsMenu() {
        tv.get("/status", (st, err) -> {
            double speed = st == null ? 1 : st.optDouble("speed", 1);
            long sleep = st == null ? 0 : st.optLong("sleepMin", 0);
            double delay = st == null ? 0 : st.optDouble("subDelay", 0);
            final int look = st == null ? 1 : st.optInt("subLook", 1);
            final double aDelay = st == null ? 0 : st.optDouble("audioDelay", 0);
            final boolean fps = st != null && st.optBoolean("frameRate", false);
            final boolean guide = st != null && st.optBoolean("guide", false);
            final boolean voice = st != null && st.optBoolean("clearVoice", false);
            final boolean spoken = st != null && st.optBoolean("spokenSubs", false);
            final boolean mono = st != null && st.optBoolean("mono", false);
            String[][] items = {
                    {L.s(R.string.set_speed), num(speed) + "×"},
                    {L.s(R.string.set_sleep), sleep > 0 ? L.s(R.string.min_left, (int) sleep) : L.s(R.string.tag_off)},
                    {L.s(R.string.set_sub_size), null},
                    {L.s(R.string.set_sub_pos), null},
                    {L.s(R.string.set_sub_delay), L.s(R.string.sec_fmt, (delay > 0 ? "+" : "") + num(delay))},
                    {L.s(R.string.set_aspect), null},
                    {L.s(R.string.set_sub_look), null},
                    {L.s(R.string.set_audio_delay), aDelay == 0 ? L.s(R.string.tag_off) : L.s(R.string.sec_fmt, (aDelay > 0 ? "+" : "") + num(aDelay))},
                    {L.s(R.string.set_frame_rate), fps ? L.s(R.string.tag_on) : L.s(R.string.tag_off)},
                    {L.s(R.string.set_guide), guide ? L.s(R.string.tag_on) : L.s(R.string.tag_off)},
                    {L.s(R.string.set_clear_voice), voice ? L.s(R.string.tag_on) : L.s(R.string.tag_off)},
                    {L.s(R.string.set_spoken_subs), spoken ? L.s(R.string.tag_on) : L.s(R.string.tag_off)},
                    {L.s(R.string.set_mono), mono ? L.s(R.string.tag_on) : L.s(R.string.tag_off)}};
            final int aspect = st == null ? 0 : st.optInt("aspect", 0);
            List<Sheet.Row> rows = new ArrayList<>();
            for (int i = 0; i < items.length; i++) {
                final int w = i;
                rows.add(new Sheet.Row(items[i][0], null, () -> { if (w == 7) audioDelayPick(aDelay); else if (w == 8) choose(L.s(R.string.frame_rate_title), new String[]{L.s(R.string.tag_off), L.s(R.string.tag_on)}, new double[]{0, 1}, fps ? 1 : 0, "framerate"); else if (w == 9) choose(L.s(R.string.guide_title), new String[]{L.s(R.string.tag_off), L.s(R.string.tag_on)}, new double[]{0, 1}, guide ? 1 : 0, "guide"); else if (w == 10) choose(L.s(R.string.clear_voice_title), new String[]{L.s(R.string.tag_off), L.s(R.string.tag_on)}, new double[]{0, 1}, voice ? 1 : 0, "clearvoice"); else if (w == 11) choose(L.s(R.string.spoken_subs_title), new String[]{L.s(R.string.tag_off), L.s(R.string.tag_on)}, new double[]{0, 1}, spoken ? 1 : 0, "spokensubs"); else if (w == 12) choose(L.s(R.string.mono_title), new String[]{L.s(R.string.tag_off), L.s(R.string.tag_on)}, new double[]{0, 1}, mono ? 1 : 0, "mono"); else settingsPick(w, speed, aspect, delay, look); }).tag(items[i][1]));
            }
            Sheet.list(this, L.s(R.string.settings_title), null, rows);
        });
    }

    private void settingsPick(int w, double speed, int aspect, double delay, int look) {
                        if (w == 0) choose(L.s(R.string.set_speed), new String[]{num(0.75) + "×", L.s(R.string.speed_normal), num(1.25) + "×", num(1.5) + "×", "2×"},
                                new double[]{0.75, 1, 1.25, 1.5, 2}, speed, "speed");
                        else if (w == 1) choose(L.s(R.string.set_sleep), new String[]{L.s(R.string.tag_off), L.s(R.string.minutes, 15), L.s(R.string.minutes, 30), L.s(R.string.minutes, 45), L.s(R.string.minutes, 60), L.s(R.string.minutes, 90)},
                                new double[]{0, 15, 30, 45, 60, 90}, -1, "sleep");
                        else if (w == 2) choose(L.s(R.string.set_sub_size), new String[]{L.s(R.string.size_small), L.s(R.string.size_medium), L.s(R.string.size_large), L.s(R.string.size_xlarge)},
                                new double[]{0.045, 0.058, 0.072, 0.088}, -1, "subSize");
                        else if (w == 3) choose(L.s(R.string.set_sub_pos), new String[]{L.s(R.string.pos_bottom), L.s(R.string.pos_raised), L.s(R.string.pos_high)},
                                new double[]{0.04, 0.10, 0.18}, -1, "subPos");
                        else if (w == 5) choose(L.s(R.string.set_aspect), new String[]{L.s(R.string.aspect_fit), L.s(R.string.aspect_zoom), L.s(R.string.aspect_stretch)},
                                new double[]{0, 1, 2}, aspect, "aspect");
                        else if (w == 6) choose(L.s(R.string.set_sub_look), new String[]{L.s(R.string.look_outline), L.s(R.string.look_box), L.s(R.string.look_yellow)},
                                new double[]{1, 0, 2}, look, "subLook");
                        else choose(L.s(R.string.delay_title),
                                new String[]{"−2 sn", "−1 sn", "−0,5 sn", "0 (normal)", "+0,5 sn", "+1 sn", "+2 sn"},
                                new double[]{-2, -1, -0.5, 0, 0.5, 1, 2}, delay, "subDelay");
    }

    /** Bluetooth headphones, hearing aids and soundbars play the sound late: bring it earlier (−). */
    private void audioDelayPick(double now) {
        choose(L.s(R.string.audio_delay_title),
                new String[]{"−1 sn", "−0,5 sn", "−0,3 sn", "−0,2 sn", "−0,1 sn", "0 (normal)", "+0,2 sn", "+0,5 sn"},
                new double[]{-1, -0.5, -0.3, -0.2, -0.1, 0, 0.2, 0.5}, now, "audioDelay");
    }

    private void choose(String title, String[] labels, double[] values, double current, String action) {
        List<Sheet.Row> rows = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            final double v = values[i];
            boolean on = Math.abs(v - current) < 0.001;
            rows.add(new Sheet.Row(labels[i], null, () -> control(action, v)).selected(on).tag(on ? L.s(R.string.selected) : null));
        }
        Sheet.list(this, title, null, rows);
    }

    /** 0.75 / 0,75 depending on the UI language. */
    private static String num(double v) {
        java.text.NumberFormat f = java.text.NumberFormat.getNumberInstance(Locale.getDefault());
        f.setMaximumFractionDigits(2);
        return f.format(v);
    }

    private void control(String action, double value) {
        try {
            tv.post("/control", new JSONObject().put("action", action).put("value", value), null);
        } catch (Exception ignored) { }
    }

    private Boolean notifPlaying;

    /** Kumanda açıkken telefonun ses tuşları TV'nin sesini değiştirir. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (remoteBox.getVisibility() == View.VISIBLE && tv.connected()) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) { control("volUp", 0); return true; }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) { control("volDown", 0); return true; }
        }
        return super.onKeyDown(keyCode, event);
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (remoteBox.getVisibility() == View.VISIBLE) {
                tv.status((res, err) -> {
                    if (res == null) return;
                    String errNow = res.optString("error", ""), whyNow = res.optString("why", "");
                    if (!res.optBoolean("active") && !errNow.isEmpty()) {   // the TV refused before playing: say why, not "ended"
                        String adv = res.optString("whyAdvice", "");
                        remoteTime.setText(whyNow.isEmpty() ? L.s(R.string.tv_failed) : whyNow + (adv.isEmpty() ? "" : "\n" + adv));
                        remoteTag.setText(L.s(R.string.ended_tag));
                        remoteTag.setBackground(round(Look.OFF, 7));
                        castingActive = false;
                        return;
                    }
                    if (!res.optBoolean("active")) {
                        remoteTime.setText(L.s(R.string.playback_ended));
                        remoteTag.setText(L.s(R.string.ended_tag));
                        remoteTag.setBackground(round(Look.OFF, 7));
                        castingActive = false;
                        RemoteNotification.hide(MainActivity.this);
                        notifPlaying = null;
                        return;
                    }
                    remoteTag.setBackground(round(ACCENT, 7));
                    remoteTag.setText(L.s(R.string.on_air_tag, (tv.name == null ? "TV" : tv.name).toUpperCase(Locale.getDefault())));
                    double pos = res.optDouble("position", 0), dur = res.optDouble("duration", 0);
                    seek.setTag(dur);
                    if (!userSeeking && dur > 0) { seek.setProgress((int) (pos / dur * 1000)); posText.setText(time(pos)); }
                    durText.setText(dur > 0 ? time(dur) : "");
                    String q = res.optString("quality"), au = res.optString("audio");
                    if (!q.isEmpty()) qualVal.setText(q);
                    if (!au.isEmpty() && !"yok".equals(au)) audioVal.setText(au);
                    double sp = res.optDouble("speed", 1);
                    long sl = res.optLong("sleepMin", 0);
                    setVal.setText(num(sp) + "×" + (sl > 0 ? L.s(R.string.sleep_status, (int) sl) : L.s(R.string.sleep_off)));
                    String err2 = res.optString("error", "");
                    String why = res.optString("why", ""), whyAdv = res.optString("whyAdvice", "");
                    remoteTime.setText(!err2.isEmpty() ? (why.isEmpty() ? L.s(R.string.tv_failed) : why + (whyAdv.isEmpty() ? "" : "\n" + whyAdv))
                            : (q.isEmpty() ? "" : q)
                              + (res.optBoolean("buffering") ? (q.isEmpty() ? "" : "  ·  ") + L.s(R.string.loading) : "")
                              + ("yok".equals(au) ? L.s(R.string.no_audio_hint) : ""));
                    boolean pl = res.optBoolean("playing");
                    playPause.setText(pl ? "❚❚" : "▶");
                    if (notifPlaying == null || notifPlaying != pl) {   // bildirimdeki oynat/duraklat simgesini güncelle
                        notifPlaying = pl;
                        RemoteNotification.show(MainActivity.this, remoteTitle.getText().toString(), pl);
                    }
                });
            }
            ui.postDelayed(this, 1000);
        }
    };

    private static String time(double s) {
        int t = (int) s, h = t / 3600, m = (t % 3600) / 60, sec = t % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%d:%02d", m, sec);
    }
}
