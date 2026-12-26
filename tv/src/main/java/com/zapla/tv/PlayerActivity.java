package com.zapla.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Telefondan gönderilen video akışını tam ekran oynatır. */
@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends Activity implements PlayerMenu.Host {
    private static PlayerActivity current;
    private static volatile String lastError = "";

    /**
     * What the phone shows as playing. Not an ended video, and not one stopped on an error screen (the player is idle
     * there but still "wants" to play): the phone showed Pause over an error. While reconnecting it still counts.
     */
    static boolean playingNow(boolean playWhenReady, int state, boolean reconnecting) {
        return playWhenReady && state != Player.STATE_ENDED && (state != Player.STATE_IDLE || reconnecting);
    }
    /** The plain-words reason shown on the TV, for the phone's remote too (empty while nothing failed). */
    private static volatile String whyTitle = "", whyAdvice = "";

    private ExoPlayer player;
    private PlayerView view;
    private TextView title, message, notice, qualityBadge, brand;
    private static volatile String qualityNow = "";

    // Ayrı kalite listeleri (ana liste olmayan siteler): kaldığı yerden geçiş için son yükleme bilgileri
    private final java.util.List<String> videoAlts = new java.util.ArrayList<>();
    private final Map<String, String> altLabels = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> measured = new java.util.concurrent.ConcurrentHashMap<>();
    private String currentUrl, lastHint, lastUa;
    private DefaultHttpDataSource.Factory lastHttp;
    private Map<String, String> lastProps;
    private java.util.List<MediaItem.SubtitleConfiguration> lastSubs;
    private java.util.List<String[]> lastAudios;
    private long pendingSeekMs = -1;
    private Probe lastProbe;

    /** Genişliğe göre ad: 1920x800 gibi sinema oranlı videolar da 1080p sayılır. */
    static String qualityName(int w, int h) {
        if (w <= 0 && h <= 0) return "";
        int x = Math.max(w, h * 16 / 9);
        return x >= 3200 ? "4K" : x >= 2400 ? "1440p" : x >= 1800 ? "1080p" : x >= 1200 ? "720p" : x >= 800 ? "480p" : Math.max(h, 1) + "p";
    }

    private void updateQualityBadge(int w, int h) {
        String q = qualityName(w, h);
        qualityNow = q;
        if (currentUrl != null && !q.isEmpty()) measured.put(currentUrl, q);
        qualityBadge.setText(q);
        qualityBadge.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
    }
    private static volatile String audioInfo = "";

    private PlayerMenu menu;

    /** Names of the supported audio or subtitle tracks, in the order "audio"/"text" control uses; {@code at[0]}: the one playing (−1 none). */
    @Override public java.util.List<String> trackNames(String which, int[] at) {
        java.util.List<String> out = new java.util.ArrayList<>();
        at[0] = -1;
        if (player == null) return out;
        int want = which.equals("audio") ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT;
        for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != want) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                androidx.media3.common.Format f = g.getTrackFormat(i);
                if (want == C.TRACK_TYPE_TEXT && MimeTypes.APPLICATION_CEA608.equals(f.sampleMimeType) && f.language == null) continue;
                if (g.isTrackSelected(i)) at[0] = out.size();
                out.add(trackLabel(f, want, out.size() + 1));
            }
        }
        return out;
    }

    @Override public float speed() { return player == null ? 1f : player.getPlaybackParameters().speed; }

    @Override public int sleepMinutesLeft() { return sleepAt > 0 ? (int) Math.max(1, (sleepAt - System.currentTimeMillis() + 59_999) / 60000) : 0; }

    @Override public void notice(String s) { showNotice(s); }
    @Override public android.app.Activity activity() { return this; }
    @Override public double subDelaySec() { return subDelaySec; }
    @Override public boolean can(String row) { return true; }
    @Override public void apply(String action, double value) {
        if (action.equals("subdelay")) subDelay(value);   // this player, even if another became current meanwhile
        else if (action.equals("autosync")) autoSync();
        else control(this, action, value);
    }

    private void showNotice(String s) {
        notice.setText(s);
        // the settings panel sits top right: with it open the notice goes to the left, where it is not hidden under it
        boolean left = menu != null && menu.shown();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) notice.getLayoutParams();
        int g = Gravity.TOP | (left ? Gravity.START : Gravity.END);
        if (lp.gravity != g) {
            lp.gravity = g;
            lp.setMargins(left ? Ui.px(80) : 0, Ui.px(56), left ? 0 : Ui.px(80), 0);
            notice.setLayoutParams(lp);
        }
        notice.bringToFront();
        if (Guide.on(this)) Guide.say(this, s, true);   // the spoken guide reads what the player says; TalkBack hears the live region
        notice.setVisibility(View.VISIBLE);
        notice.removeCallbacks(hideNotice);
        notice.postDelayed(hideNotice, 10000);
    }

    private final Runnable hideNotice = () -> notice.setVisibility(View.GONE);

    /** Hangi izlerin geldiğini kaydeder; ses yoksa ya da desteklenmiyorsa ekranda söyler. */
    private void checkTracks(androidx.media3.common.Tracks tracks) {
        StringBuilder log = new StringBuilder();
        boolean hasAudio = false, audioOk = false, hasVideo = false, videoOk = false;
        String audioMime = "";
        for (androidx.media3.common.Tracks.Group g : tracks.getGroups()) {
            for (int i = 0; i < g.length; i++) {
                androidx.media3.common.Format f = g.getTrackFormat(i);
                log.append(f.sampleMimeType).append('(').append(f.codecs).append(g.isTrackSupported(i) ? ",ok" : ",DESTEKSİZ").append(") ");
                if (g.getType() == C.TRACK_TYPE_VIDEO && (f.roleFlags & C.ROLE_FLAG_TRICK_PLAY) == 0) {
                    hasVideo = true;
                    if (g.isTrackSupported(i)) videoOk = true;
                }
                if (g.getType() == C.TRACK_TYPE_AUDIO) {
                    hasAudio = true;
                    audioMime = String.valueOf(f.sampleMimeType);
                    if (g.isTrackSupported(i)) audioOk = true;
                }
            }
        }
        android.util.Log.i("Zapla", "izler: " + log);
        audioInfo = !hasAudio ? "yok" : audioOk ? "var" : "desteksiz " + audioMime;
        if (tracks.getGroups().isEmpty()) return;
        // Görüntü ya da ses biçimi bu oynatıcıda çözülemiyor: FFmpeg tabanlı yedek oynatıcıya geç
        if ((hasVideo && !videoOk) || (hasAudio && !audioOk)) { switchToVlc("desteklenmeyen iz: " + log, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED); return; }
        if (!hasAudio) {
            // only an HLS variant list can be a picture-only stream with the sound elsewhere; a plain file simply has none
            boolean hls = MimeTypes.APPLICATION_M3U8.equals(player.getCurrentMediaItem() == null || player.getCurrentMediaItem().localConfiguration == null
                    ? null : player.getCurrentMediaItem().localConfiguration.mimeType)
                    || (currentUrl != null && currentUrl.toLowerCase(java.util.Locale.ROOT).contains("m3u8"));
            showNotice(hls ? L.t("Bu kaynakta ses yok.\nTelefonda “Ana liste” kaynağını seçip tekrar gönderin.", "This source has no sound.\nPick the “Main list” source on your phone and send it again.")
                    : L.t("Bu videoda ses yok.", "This video has no sound."));
        }
        else if (!audioOk) showNotice(L.t("Bu videonun ses biçimi (" + audioMime + ") cihazda desteklenmiyor.", "This device can't play the video's sound format (" + audioMime + ")."));
    }
    private String titleText = "";

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);   // until the player says otherwise (awake())
        if (Ui.serifMedium == null) Ui.init(this, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new PlayerView(this);
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        view.setControllerShowTimeoutMs(HIDE_MS);
        view.setControllerHideOnTouch(true);
        // Duraklatınca kontroller "süresiz" açık kalmasın; gizlemeyi kendi zamanlayıcımız da garanti eder
        view.setControllerAutoShow(false);
        view.setKeepContentOnPlayerReset(false);
        // TV'de uzaktan okunur altyazı: büyük; görünüm (kenarlıklı / kutulu / sarı) ayarlardan, applySubStyle
        if (view.getSubtitleView() != null) {
            view.getSubtitleView().setStyle(subLook(SUB_OUTLINE));
            view.getSubtitleView().setFractionalTextSize(0.058f * SystemA11y.captionScale(this));   // the size set in the TV's caption settings
            view.getSubtitleView().setBottomPaddingFraction(0.07f);
            view.getSubtitleView().setApplyEmbeddedStyles(false);
        }
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        view.post(() -> { applySubStyle(-1, -1); setAspect(-1, false); });   // kayıtlı altyazı boyutu/konumu
        watchCaptions();

        LinearLayout top = new LinearLayout(this);
        infoBar = top;
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(Ui.px(80), Ui.px(56), Ui.px(80), Ui.px(40));
        top.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xE6000000, 0xB3000000, 0x00000000}));   // the title stays readable on a white frame (kontrast.py)
        brand = Ui.text(this, Ui.sans700, 18, 0xFFFFFFFF);
        brand.setText(Ui.BRAND.toUpperCase(java.util.Locale.ROOT));   // "CANLI" only for a real live stream: see markLive
        brand.setLetterSpacing(.12f);
        brand.setShadowLayer(0, 0, 0, 0);
        brand.setPadding(Ui.px(14), Ui.px(7), Ui.px(14), Ui.px(7));
        brand.setBackground(Ui.rounded(10, Ui.RED_BADGE, 0));
        title = Ui.text(this, Ui.sans700, 46, 0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, Ui.px(16), 0, 0);
        View bar = view.findViewById(androidx.media3.ui.R.id.exo_progress);
        if (bar instanceof androidx.media3.ui.DefaultTimeBar) {
            androidx.media3.ui.DefaultTimeBar tb = (androidx.media3.ui.DefaultTimeBar) bar;
            tb.setPlayedColor(Ui.RED);
            tb.setScrubberColor(0xFFFFFFFF);
            tb.setBufferedColor(0x66FFFFFF);
        }
        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        brandRow.addView(brand);
        qualityBadge = Ui.text(this, Ui.sans700, 18, Ui.INK);
        qualityBadge.setShadowLayer(0, 0, 0, 0);
        qualityBadge.setBackground(Ui.rounded(10, 0xCC23272E, 0));
        qualityBadge.setPadding(Ui.px(14), Ui.px(7), Ui.px(14), Ui.px(7));
        qualityBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-2, -2);
        qlp.leftMargin = Ui.px(16);
        brandRow.addView(qualityBadge, qlp);
        top.addView(brandRow);
        top.addView(title);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) v -> {
            top.animate().alpha(v == View.VISIBLE ? 1f : 0f).setDuration(250).start();
            if (v == View.VISIBLE) bumpHide();
        });

        message = Ui.text(this, Ui.sans600, 28, Ui.INK);
        message.setGravity(Gravity.CENTER);
        message.setVisibility(View.GONE);
        // "connection lost", errors and "preparing" can sit over a frozen bright frame: a dark panel behind the words
        // keeps them readable (light text with only a soft shadow measured ~1.1:1 on a white frame)
        message.setBackground(Ui.rounded(24, 0xE6121418, 0));
        message.setPadding(Ui.px(44), Ui.px(26), Ui.px(44), Ui.px(28));
        message.setMaxWidth(Ui.px(1400));
        root.addView(message, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        notice = Ui.text(this, Ui.sans600, 22, Ui.INK);
        notice.setBackground(Ui.rounded(18, 0xF01A1D22, 0));
        notice.setPadding(Ui.px(28), Ui.px(18), Ui.px(28), Ui.px(18));
        notice.setVisibility(View.GONE);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        nlp.setMargins(0, Ui.px(56), Ui.px(80), 0);
        root.addView(notice, nlp);
        menu = new PlayerMenu(this, root);

        buildNextCard(root);
        buildIntroChip(root);
        setContentView(root);
        Guide.attach(this);   // spoken guide (off unless turned on)
        view.postDelayed(nextTick, 1000);
        current = this;
        load(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        load(intent);
    }

    private void load(Intent intent) {
        spoken.hush();
        restorePending = false;   // a new video: nothing of the last one's tracks to put back
        lastFps = -1;   // a new video: its own frame rate, not the last one's
        if (menu != null) { menu.close(); menu.dropPending(); }   // its subtitle and audio rows belong to the old video
        if (subDelaySec != 0) { subDelaySec = 0; Subs.shift(this, 0); }   // a delay belongs to one video, not to the next
        String url = intent.getStringExtra("url");
        if (url == null) { finish(); return; }
        // Önceki videonun konumunu, başlık yeni videoya geçmeden ÖNCE kaydet (yoksa eski kayıt yeni adı alır)
        saveHistory();
        titleText = intent.getStringExtra("title");
        if (titleText == null || titleText.isEmpty()) titleText = Uri.parse(url).getHost();
        title.setText(titleText);
        message.setVisibility(View.GONE);
        lastError = "";
        whyTitle = ""; whyAdvice = "";

        Map<String, String> headers = CastService.asMap(intent.getSerializableExtra("headers"));
        String ua = headers.remove("User-Agent");
        if (ua == null) ua = headers.remove("user-agent");
        if (ua == null) ua = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36";
        Map<String, String> props = new HashMap<>();
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String k = e.getKey();
            if (k.equalsIgnoreCase("range") || k.equalsIgnoreCase("accept-encoding")) continue;
            props.put(k, e.getValue());
        }
        // Java'nın varsayılan "Accept: text/html, ..." başlığını gören bazı video sunucuları (ör. streambox)
        // video yerine "security error" sayfası verir; tarayıcı oynatıcıları gibi her türü kabul et.
        if (props.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("accept"))) props.put("Accept", "*/*");

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000)
                .setDefaultRequestProperties(props);

        final String hint = intent.getStringExtra("type");
        final String fua = ua;
        if (player != null) { player.release(); player = null; view.setPlayer(null); ClearVoice.attach(this, 0); }   // önceki video dursun
        message.setText(L.t("Video hazırlanıyor…", "Preparing the video…"));
        message.setVisibility(View.VISIBLE);
        final int token = ++loadToken;
        // Akışın gerçek türünü ilk baytlarından anla (bazı siteler HLS'i .txt / uzantısız verir)
        final String subsJson = intent.getStringExtra("subtitles");
        // Ayrı ses listeleri (ör. Türkçe dublaj + orijinal): hepsi birleştirilir, Ses/Dublaj'dan seçilir
        final java.util.List<String> audioUrls = new java.util.ArrayList<>();
        try {
            String aj = intent.getStringExtra("audioUrls");
            if (aj != null && !aj.isEmpty()) {
                org.json.JSONArray arr = new org.json.JSONArray(aj);
                for (int i = 0; i < arr.length(); i++) if (!arr.optString(i).isEmpty()) audioUrls.add(arr.optString(i));
            }
        } catch (Exception ignored) { }
        String single = intent.getStringExtra("audioUrl");
        if (single != null && !single.isEmpty() && !audioUrls.contains(single)) audioUrls.add(single);

        // Aynı filmin diğer kalite listeleri (ana liste vermeyen siteler)
        videoAlts.clear();
        altLabels.clear();
        measured.clear();
        videoAlts.add(url);
        try {
            String vj = intent.getStringExtra("videoUrls");
            if (vj != null && !vj.isEmpty()) {
                org.json.JSONArray arr = new org.json.JSONArray(vj);
                for (int i = 0; i < arr.length(); i++) { String v = arr.optString(i); if (!v.isEmpty() && !videoAlts.contains(v)) videoAlts.add(v); }
            }
        } catch (Exception ignored) { }
        historyExtras = History.extrasOf(intent);
        historyKey = History.keyOf(intent.getStringExtra("page"), titleText);
        series = Library.seriesKey(intent.getStringExtra("page"));
        intro = IntroSkip.get(this, series);
        creditsLeft = IntroSkip.credits(this, series);
        introLearn = new IntroSkip();
        if (introChip != null) introChip.setVisibility(View.GONE);
        subsChecked = false;
        noSubsTold = false;
        findNextEpisode(intent.getStringExtra("page"), token);
        Index.add(this, intent, historyKey, titleText);
        // Kaldığı yer video süresi belli olunca (ilk STATE_READY) aranır: aynı sayfadaki farklı bölümler süreyle ayrılır
        pendingSeekMs = -1;
        resumeCheck = !intent.getBooleanExtra("fromStart", false);   // "Baştan başlat"
        startFromBeginning = true;
        lastHttp = http; lastHint = hint; lastUa = fua; lastProps = props;
        final java.util.List<String> alts = new java.util.ArrayList<>(videoAlts);

        new Thread(() -> {
            Probe p = Probe.run(url, fua, props);
            final Probe probe = p;
            if (alts.size() > 1) for (String a : alts) {
                int kbps = Probe.estimateKbps(a, fua, props);
                if (kbps > 0) altLabels.put(a, Probe.qualityFromKbps(kbps));
                android.util.Log.i("Zapla", "kalite seçeneği: " + a + " ≈ " + kbps + " kbps");
            }
            java.util.List<MediaItem.SubtitleConfiguration> subs = Subs.fetch(this, subsJson, fua, props);
            java.util.List<String[]> audios = new java.util.ArrayList<>();
            for (String a : audioUrls) {
                Probe ap = Probe.run(a, fua, props);
                String path = Uri.parse(a).getPath() == null ? "" : Uri.parse(a).getPath().toLowerCase(Locale.ROOT);
                // Türü içerikten; anlaşılamazsa yalnızca adres GERÇEKTEN .m4a/.mp4/.aac ile bitiyorsa dosya say
                String m = ap.mime != null ? ap.mime
                        : (path.endsWith(".m4a") || path.endsWith(".mp4") || path.endsWith(".aac") || path.endsWith(".mp3")) ? "" : MimeTypes.APPLICATION_M3U8;
                android.util.Log.i("Zapla", "ses listesi: " + a + " | " + ap);
                if (!ap.blocked) audios.add(new String[]{a, m});
            }
            runOnUiThread(() -> { if (token == loadToken && !isFinishing()) start(url, http, probe, hint, subs, audios); });
        }).start();
    }

    private int loadToken = 0;

    /** When the phone's /play arrived, and how long until the first picture (scripts/olc.sh; -1 = not yet). */
    static volatile long sentAt = 0, firstFrameMs = -1;

    private void start(String url, DefaultHttpDataSource.Factory http, Probe probe, String hint,
                       java.util.List<MediaItem.SubtitleConfiguration> subs, java.util.List<String[]> audios) {
        android.util.Log.i("Zapla", "oynat: " + url + " | " + probe);
        hadPicture = false;
        failingSince = 0;
        currentUrl = url;
        lastProbe = probe;
        speedNow = 1f;
        lastSubs = subs;
        lastAudios = audios;
        qualityBadge.setVisibility(View.GONE);
        if (probe.blocked) {
            String why = probe.code >= 400 ? "HTTP " + probe.code : probe.note;
            lastError = why;
            String host = null;
            try { host = Uri.parse(url).getHost(); } catch (Exception ignored) { }
            Why.Kind k = probe.code >= 400 ? Why.classify(androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, probe.code, host) : Why.Kind.DENIED;
            message.setText(whyText(k, why));
            message.setVisibility(View.VISIBLE);
            return;
        }
        String probeHost = null;
        try { probeHost = Uri.parse(url).getHost(); } catch (Exception ignored) { }
        if (probe.code == 0 && Why.isLocal(probeHost) && probe.note != null
                && (probe.note.contains("Timeout") || probe.note.contains("ConnectException") || probe.note.contains("NoRouteToHost"))) {
            // a phone or computer at home that didn't answer: the player would only retry for a minute; say why now
            lastError = probe.note;
            message.setText(whyText(Why.Kind.PHONE_UNREACHABLE, probe.note));
            message.setVisibility(View.VISIBLE);
            return;
        }
        String mime = probe.mime;
        if (mime == null && hint != null) {
            if (hint.equals("hls")) mime = MimeTypes.APPLICATION_M3U8;
            else if (hint.equals("dash")) mime = MimeTypes.APPLICATION_MPD;
        }
        if (mime == null) {
            String lower = url.toLowerCase(Locale.ROOT);
            if (lower.contains("m3u8")) mime = MimeTypes.APPLICATION_M3U8;
            else if (lower.contains(".mpd")) mime = MimeTypes.APPLICATION_MPD;
        }
        final String finalMime = mime;

        if (player != null) player.release();
        EmbeddedCues.video(url);   // after the old player is gone: its loader must not write into the new film's lines
        AudioDelay.offsetUs = audioDelayMs() * 1000L;
        MonoMix.load(this);   // mono sound, when it is on
        player = new ExoPlayer.Builder(this, AudioDelay.factory(this))
                .setMediaSourceFactory(sources(http))
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .build();
        view.setPlayer(new NoEmptyTracks(player));   // no empty "Audio" list on a silent video
        ClearVoice.attach(this, player.getAudioSessionId());   // clear dialogue, when it is on
        spoken.hush();   // a new player starts at full sound: nothing read over it from the last one
        if (BuildConfig.DEBUG) {   // measuring the audio delay: how far the picture shown is from the sound
            final int[] n = {0};
            player.setVideoFrameMetadataListener((pts, release, fmt, mf) -> {
                if (++n[0] % 50 == 0 && AudioDelay.soundUs >= 0)
                    android.util.Log.d("ZaplaAudio", "frame " + pts / 1000 + " ms, sound " + AudioDelay.soundUs / 1000 + " ms, picture-sound " + (pts - AudioDelay.soundUs) / 1000 + " ms");
            });
        }
        // Türkçe ses öncelikli; Türkçe altyazı yalnızca ses Türkçe değilse kendiliğinden açılır. Bu dizide başka
        // bir dil seçildiyse o (TrackPrefs).
        // the TV's accessibility settings on top: captions on → subtitles (sound-describing first); audio description
        boolean cap = SystemA11y.captions(this), desc = SystemA11y.describe(this);
        android.util.Log.i("ZaplaTV", "system a11y captions=" + cap + " describe=" + desc);
        player.setTrackSelectionParameters(SystemA11y.apply(TrackPrefs.apply(player.getTrackSelectionParameters().buildUpon(),
                TrackPrefs.audio(this, series), TrackPrefs.text(this, series)), cap, desc).build());
        final boolean[] retried = {false};
        player.addListener(new Player.Listener() {
            @Override public void onAudioSessionIdChanged(int audioSessionId) { ClearVoice.attach(PlayerActivity.this, audioSessionId); }
            @Override public void onCues(androidx.media3.common.text.CueGroup cg) {
                if (!SpokenSubs.on(PlayerActivity.this)) return;
                java.util.List<CharSequence> t = new java.util.ArrayList<>();
                for (androidx.media3.common.text.Cue cue : cg.cues) if (cue.text != null) t.add(cue.text);
                spoken.cues(t, textLanguage());
            }
            @Override public void onIsPlayingChanged(boolean playing) { if (!playing) spoken.hush(); }
            @Override public void onEvents(Player p, Player.Events events) {
                if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYER_ERROR))
                    awake(Watching.keepAwake(p.getPlayWhenReady(), p.getPlayerError() == null
                            && (p.getPlaybackState() == Player.STATE_READY || p.getPlaybackState() == Player.STATE_BUFFERING)));
            }
            @Override public void onPlayerError(PlaybackException error) {
                // Dosya sanıp açamadıysak bir kez de HLS olarak dene
                if (!retried[0] && finalMime == null && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                    retried[0] = true;
                    player.setMediaItem(new MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build());
                    player.prepare();
                    return;
                }
                if (LiveRecover.behind(error.errorCode) && liveRecover.allow(android.os.SystemClock.uptimeMillis())) {
                    android.util.Log.i("ZaplaLive", "behind the live window: back to the live edge");
                    toLiveEdge(L.t("Canlı yayına yetişildi", "Caught up with the live stream"));
                    return;
                }
                if (reconnect(error)) return;
                showError(error);
            }
            @Override public void onPlaybackStateChanged(int s) {
                if (s == Player.STATE_READY) {
                    if (failingSince > 0) { failingSince = 0; showNotice(L.t("Bağlantı geri geldi", "Connection is back")); }
                    markLive();
                    startAmbi();
                    bumpHide();   // yükleme bitti: birkaç sn sonra kontroller ve bilgi şeridi kaybolsun
                    message.setVisibility(View.GONE);
                    if (!resumeFromHistory()) fixStartPosition();
                }
            }
            @Override public void onPositionDiscontinuity(Player.PositionInfo was, Player.PositionInfo now, int reason) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) spoken.hush();   // the old line is not where the picture is
                // only the user's own seeks teach the intro (arrows, the phone); resuming where you left off does not
                if (reason == Player.DISCONTINUITY_REASON_SEEK && series != null && android.os.SystemClock.uptimeMillis() - userSeekAt < 2000)
                    introLearn.seeked(was.positionMs, now.positionMs, android.os.SystemClock.uptimeMillis());
            }
            @Override public void onTrackSelectionParametersChanged(androidx.media3.common.TrackSelectionParameters p) {
                if (!autoTracks) tracksPicked = true;   // the phone or the TV's own track menu changed something
            }
            @Override public void onTracksChanged(androidx.media3.common.Tracks tracks) {
                checkTracks(tracks);
                dropSameLanguageSubtitles(tracks);
                tellNoSubtitles(tracks);
                if (tracksPicked) { tracksPicked = false; rememberTracks(tracks); }
                if (restorePending && !tracks.getGroups().isEmpty()) restoreTracks();
                matchFrameRate(videoFps(tracks));
            }
            @Override public void onVideoSizeChanged(androidx.media3.common.VideoSize vs) {
                updateQualityBadge(vs.width, vs.height);
                androidx.media3.common.Format f = player == null ? null : player.getVideoFormat();
                if (f != null && f.frameRate > 0) matchFrameRate(f.frameRate);   // the first frame: the format is known now
            }
            @Override public void onRenderedFirstFrame() {
                hadPicture = true;
                if (sentAt <= 0 || firstFrameMs >= 0) return;
                firstFrameMs = android.os.SystemClock.elapsedRealtime() - sentAt;
                android.util.Log.i("Zapla", "ilk kare: " + firstFrameMs + " ms (gönderimden)");
            }
        });

        MediaItem.Builder item = new MediaItem.Builder()
                .setUri(url)
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(titleText).build());
        if (finalMime != null) item.setMimeType(finalMime);
        if (!subs.isEmpty()) item.setSubtitleConfigurations(subs);
        if (!audios.isEmpty()) {
            // Görüntü ve ses(ler) ayrı listelerde: hepsini tek yayında birleştir
            android.util.Log.i("Zapla", "birleştiriliyor: görüntü + " + audios.size() + " ses listesi");
            DefaultMediaSourceFactory f = sources(http);
            androidx.media3.exoplayer.source.MediaSource[] parts = new androidx.media3.exoplayer.source.MediaSource[audios.size() + 1];
            parts[0] = f.createMediaSource(item.build());
            for (int i = 0; i < audios.size(); i++) {
                MediaItem.Builder ai = new MediaItem.Builder().setUri(audios.get(i)[0]);
                if (!audios.get(i)[1].isEmpty()) ai.setMimeType(audios.get(i)[1]);
                parts[i + 1] = f.createMediaSource(ai.build());
            }
            player.setMediaSource(new androidx.media3.exoplayer.source.MergingMediaSource(true, true, parts));
        } else {
            player.setMediaItem(item.build());
        }
        if (pendingSeekMs > 0) { player.seekTo(pendingSeekMs); pendingSeekMs = -1; }   // kalite değişti: kaldığı yerden
        player.prepare();
        player.setPlayWhenReady(true);
        showControls();
    }

    private boolean startFromBeginning, resumeCheck;
    private String historyKey;
    /** Library.seriesKey of the page, or null when this is not an episode: track choices are kept per series. */
    private String series;
    private boolean tracksPicked, autoTracks, subsChecked;

    /** The TV's caption settings changed during the video: applied now, not only from the next video. */
    private android.view.accessibility.CaptioningManager.CaptioningChangeListener captionWatch;

    private void watchCaptions() {
        android.view.accessibility.CaptioningManager cm = getSystemService(android.view.accessibility.CaptioningManager.class);
        if (cm == null) return;
        captionWatch = new android.view.accessibility.CaptioningManager.CaptioningChangeListener() {
            @Override public void onEnabledChanged(boolean on) { view.post(() -> captionsChanged(on)); }
            @Override public void onUserStyleChanged(android.view.accessibility.CaptioningManager.CaptionStyle s) { view.post(() -> applySubStyle(-1, -1)); }
            @Override public void onFontScaleChanged(float scale) { view.post(() -> applySubStyle(-1, -1)); }
        };
        cm.addCaptioningChangeListener(captionWatch);
        if (android.os.Build.VERSION.SDK_INT >= 33) {   // audio description, the same way
            android.view.accessibility.AccessibilityManager am = getSystemService(android.view.accessibility.AccessibilityManager.class);
            android.view.accessibility.AccessibilityManager.AudioDescriptionRequestedChangeListener l = on -> describeChanged(on);
            describeWatch = l;
            am.addAudioDescriptionRequestedChangeListener(getMainExecutor(), l);
        }
    }

    private Object describeWatch;   // an AudioDescriptionRequestedChangeListener on API 33+

    private void describeChanged(boolean on) {
        android.util.Log.i("ZaplaTV", "system audio description changed during playback: " + on);
        if (player == null) return;
        autoTracks = true;
        player.setTrackSelectionParameters(SystemA11y.describeChanged(player.getTrackSelectionParameters().buildUpon(), on).build());
        autoTracks = false;
    }

    private void captionsChanged(boolean on) {
        android.util.Log.i("ZaplaTV", "system captions changed during playback: " + on);
        applySubStyle(-1, -1);
        if (player == null) return;
        autoTracks = true;   // the TV's setting, not the viewer's pick for this series
        player.setTrackSelectionParameters(SystemA11y.changed(player.getTrackSelectionParameters().buildUpon(), on,
                TrackPrefs.text(this, series) != null).build());
        autoTracks = false;
        if (!on) { subsChecked = false; dropSameLanguageSubtitles(player.getCurrentTracks()); }   // Zapla's default again
    }

    private boolean noSubsTold;

    /**
     * For a viewer who turned captions on in the TV's settings (deaf, hard of hearing): a video with no subtitles at
     * all is said at once, instead of being found out when the speech starts and nothing appears.
     */
    private void tellNoSubtitles(androidx.media3.common.Tracks tracks) {
        if (noSubsTold || tracks.isEmpty() || !SystemA11y.captions(this)) return;
        if (android.os.SystemClock.uptimeMillis() - subReloadAt < 15_000) return;   // a subtitle being put back
        boolean sound = false;
        for (androidx.media3.common.Tracks.Group g : tracks.getGroups()) {
            if (g.getType() == C.TRACK_TYPE_TEXT && g.length > 0) { noSubsTold = true; return; }
            if (g.getType() == C.TRACK_TYPE_AUDIO) sound = true;
        }
        if (!sound) return;   // not all tracks known yet
        boolean picture = false;
        for (androidx.media3.common.Tracks.Group g : tracks.getGroups()) if (g.getType() == C.TRACK_TYPE_VIDEO) picture = true;
        noSubsTold = true;
        if (!picture) return;   // music or radio: nothing to caption on the screen
        final androidx.media3.exoplayer.ExoPlayer was = player;
        // after the start's own notices ("resuming from…"), which would replace it at once
        view.postDelayed(() -> {
            if (player != was || player == null || player.isCurrentMediaItemLive() || hasTextTrack()) return;   // live channels: not on every zap
            android.util.Log.i("ZaplaTV", "captions wanted, none in this video");
            showNotice(L.t("Bu videoda altyazı yok", "This video has no subtitles"));
        }, 3500);
    }

    /**
     * Turkish audio needs no Turkish subtitles: the player picks the subtitle language it prefers whatever the audio,
     * so on first tracks, with nothing saved for the series, a subtitle in the audio's language is switched off.
     */
    private void dropSameLanguageSubtitles(androidx.media3.common.Tracks tracks) {
        if (subsChecked || player == null || tracks.isEmpty()) return;
        subsChecked = true;
        if (!SystemA11y.dropSameLanguage(SystemA11y.captions(this), TrackPrefs.text(this, series) != null)) return;
        String audio = null, text = null;
        for (androidx.media3.common.Tracks.Group g : tracks.getGroups())
            for (int i = 0; i < g.length; i++) if (g.isTrackSelected(i)) {
                if (g.getType() == C.TRACK_TYPE_AUDIO) audio = g.getTrackFormat(i).language;
                if (g.getType() == C.TRACK_TYPE_TEXT) text = g.getTrackFormat(i).language;
            }
        if (!TrackPrefs.sameLanguage(audio, text)) return;
        autoTracks = true;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
        autoTracks = false;
    }

    /** After a pick, keeps the audio and subtitle languages now playing for this series (TrackPrefs). */
    private void rememberTracks(androidx.media3.common.Tracks tracks) {
        if (series == null || player == null) return;
        if (player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
            TrackPrefs.save(this, series, C.TRACK_TYPE_TEXT, TrackPrefs.OFF);
        for (androidx.media3.common.Tracks.Group g : tracks.getGroups()) {
            if (!g.isSelected() || g.getType() != C.TRACK_TYPE_AUDIO && g.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < g.length; i++)
                if (g.isTrackSelected(i)) TrackPrefs.save(this, series, g.getType(), g.getTrackFormat(i).language);
        }
    }

    /** Daha önce yarım bırakıldıysa kaldığı yerin 10 sn öncesinden devam eder; hiç izlenmediyse baştan. */
    private boolean resumeFromHistory() {
        if (!resumeCheck || player == null) return false;
        resumeCheck = false;
        long d = player.getDuration();
        long saved = History.positionFor(this, historyKey, d == C.TIME_UNSET ? 0 : d);
        if (saved <= 0) return false;
        startFromBeginning = false;
        player.seekTo(Math.max(0, saved - 10_000));
        showNotice(L.t("Kaldığınız yerden devam: ", "Resuming from ") + History.time(saved));
        return true;
    }

    /**
     * Bazı siteler filmi "bitiş işareti" (EXT-X-ENDLIST) olmayan HLS listesiyle verir. Oynatıcı bunu canlı yayın
     * sanıp en sondan başlatıyordu. Liste uzunsa (>10 dk) gerçek canlı yayın değildir: baştan başlat.
     */
    private void fixStartPosition() {
        if (!startFromBeginning || player == null) return;
        startFromBeginning = false;
        if (!player.isCurrentMediaItemLive() && !player.isCurrentMediaItemDynamic()) return;
        long window = player.getDuration();
        if (window != C.TIME_UNSET && window > 10 * 60_000L && player.getCurrentPosition() > 30_000) {
            android.util.Log.i("Zapla", "bitiş işaretsiz liste: baştan başlatılıyor (" + window / 1000 + " sn)");
            player.seekTo(0);
        }
    }

    /** Ayrı kalite listesine geç: ses dilleri ve altyazılar korunur, kaldığı yerden devam eder. */
    private void switchSource(String url) {
        if (url.equals(currentUrl) || player == null) return;
        pendingSeekMs = player.getCurrentPosition();
        final int token = ++loadToken;
        String label = altLabels.containsKey(url) ? altLabels.get(url) : "";
        showNotice(L.t("Kalite değiştiriliyor… ", "Changing quality… ") + label);
        new Thread(() -> {
            Probe p = Probe.run(url, lastUa, lastProps);
            runOnUiThread(() -> { if (token == loadToken && !isFinishing()) start(url, lastHttp, p, lastHint, lastSubs, lastAudios); });
        }).start();
    }

    private boolean vlcTried;

    /** Ağ/erişim hataları dışındaki her hatada (biçim, kodek, ayrıştırma) VLC denenir; site vermiyorsa VLC de açamaz. */
    private static boolean vlcCanHelp(PlaybackException e) {
        int c = e.errorCode;
        if (c >= 6000) return false;   // DRM
        // a live stream that keeps falling behind is the stream, not the format; VLC's own live code aborts on it
        return c != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                && c != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                && c != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                && c != PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                && c != PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                && c != PlaybackException.ERROR_CODE_IO_NO_PERMISSION;
    }

    /** Aynı videoyu (başlık, sayfa, başlıklar, ses/altyazı dosyaları ve konumla) VLC oynatıcıda açar. */
    /** {@code code}: ExoPlayer's error, so VLC can explain it in plain words if it fails too. */
    private void switchToVlc(String why, int code) {
        if (vlcTried || currentUrl == null || isFinishing()) return;
        vlcTried = true;
        android.util.Log.i("Zapla", "VLC'ye geçiliyor: " + why);
        long pos = player != null ? player.getCurrentPosition() : 0;
        Intent i = new Intent(this, VlcActivity.class).putExtras(getIntent()).putExtra("url", currentUrl).putExtra("whyCode", code)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (pos > 5000) i.putExtra("startMs", pos);
        if (player != null) { player.release(); player = null; view.setPlayer(null); ClearVoice.attach(this, 0); }
        startActivity(i);
        finish();
    }

    /** Title large and bold, the advice as it is, the technical code small and dim (for support). */
    static CharSequence whyText(Why.Kind k, String code) {
        String t = Why.title(k), a = Why.advice(k);
        whyTitle = t; whyAdvice = a;
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(t).append("\n\n").append(a);
        b.setSpan(new android.text.style.RelativeSizeSpan(1.45f), 0, t.length(), 0);
        b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, t.length(), 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFFFFF), 0, t.length(), 0);
        if (code != null && !code.isEmpty()) {
            int at = b.length() + 2;
            b.append("\n\n").append(code);
            b.setSpan(new android.text.style.RelativeSizeSpan(0.62f), at, b.length(), 0);
            b.setSpan(new android.text.style.ForegroundColorSpan(0x80FFFFFF), at, b.length(), 0);
        }
        return b;
    }

    private boolean hadPicture;
    private long failingSince;
    private final LiveRecover liveRecover = new LiveRecover();
    private long liveBufferingSince;

    /** Back to the live edge and load again (a stream that fell behind or froze). */
    private void toLiveEdge(String notice) {
        if (player == null) return;
        liveBufferingSince = 0;
        player.seekToDefaultPosition();
        player.prepare();
        player.setPlayWhenReady(true);
        showNotice(notice);
    }

    /** Called every second: a live stream loading for too long with no error is unstuck. */
    private void liveTick() {
        if (player == null) return;
        boolean live = player.isCurrentMediaItemLive(), buffering = player.getPlaybackState() == Player.STATE_BUFFERING;
        long now = android.os.SystemClock.uptimeMillis();
        if (!live || !buffering || player.getPlayerError() != null) { liveBufferingSince = 0; return; }
        if (liveBufferingSince == 0) liveBufferingSince = now;
        if (LiveRecover.stalled(true, player.getPlayWhenReady(), liveBufferingSince, now) && liveRecover.allow(now)) {
            android.util.Log.i("ZaplaLive", "live stream stuck loading " + (now - liveBufferingSince) + " ms: back to the live edge");
            toLiveEdge(L.t("Yayın takıldı · canlıya dönülüyor", "The stream froze · back to live"));
        }
    }

    /** A network drop after the picture started: say so and try again from the same spot (Reconnect). */
    private boolean reconnect(PlaybackException e) {
        long now = System.currentTimeMillis();
        if (!Reconnect.retry(e.errorCode, hadPicture, failingSince == 0 ? 0 : now - failingSince)) return false;
        if (failingSince == 0) failingSince = now;
        message.setText(L.t("Bağlantı koptu · yeniden bağlanılıyor…", "Connection lost · reconnecting…"));
        message.setVisibility(View.VISIBLE);
        final ExoPlayer p = player;
        view.postDelayed(() -> { if (player == p && p != null && p.getPlayerError() != null) p.prepare(); }, Reconnect.EVERY_MS);
        return true;
    }

    private void showError(PlaybackException e) {
        failingSince = 0;
        if (vlcCanHelp(e) && !vlcTried) { switchToVlc(e.getErrorCodeName(), e.errorCode); return; }
        String detail = e.getErrorCodeName();
        Throwable c = e.getCause();
        if (c != null && c.getMessage() != null) detail += "\n" + c.getMessage();
        int http = Why.httpStatus(e);
        String host = null;
        try { host = android.net.Uri.parse(currentUrl).getHost(); } catch (Exception ignored) { }
        Why.Kind k = Why.classify(e.errorCode, http, host);
        lastError = detail;
        // what happened, what to try; the technical code last and small, for support
        message.setText(whyText(k, e.getErrorCodeName() + (http > 0 ? " · HTTP " + http : "")));
        message.setVisibility(View.VISIBLE);
    }

    private static final int HIDE_MS = 3000;

    /** Kontrolleri birkaç saniye hareketsizlikten sonra (oynarken de duraklatılmışken de) gizler. */
    private final Runnable hideControls = new Runnable() {
        @Override public void run() {
            if (view == null) return;
            // Ayarlar/iz seçimi penceresi açıksa pencere odağı onda: kapanana kadar bekle
            if (!hasWindowFocus()) { view.postDelayed(this, HIDE_MS); return; }
            if (player == null || player.getPlaybackState() == Player.STATE_IDLE
                    || player.getPlaybackState() == Player.STATE_ENDED) return;
            if (view.isControllerFullyVisible()) view.hideController();
            // Üst bilgi şeridi (YAYINDA + başlık) görünürlük olayı kaçsa bile mutlaka kaybolsun
            if (infoBar != null && infoBar.getAlpha() > 0f) infoBar.animate().alpha(0f).setDuration(250).start();
        }
    };

    private View infoBar;

    private void bumpHide() {
        view.removeCallbacks(hideControls);
        view.postDelayed(hideControls, HIDE_MS);
    }

    private void showControls() {
        if (menu != null && menu.shown()) return;   // the settings menu keeps the focus (the controller would take it to play/pause)
        view.showController();
        bumpHide();
    }

    /** The focus is on one of the controller's buttons (the user went down to them): arrows move between them. */
    private boolean onControlButton() {
        View f = getCurrentFocus();
        if (f == null || f == view || f instanceof androidx.media3.ui.DefaultTimeBar) return false;
        if (f.getId() == androidx.media3.ui.R.id.exo_play_pause || f.getId() == androidx.media3.ui.R.id.exo_play
                || f.getId() == androidx.media3.ui.R.id.exo_pause) return false;   // where the focus lands when the controls open
        for (android.view.ViewParent p = f.getParent(); p != null; p = p.getParent()) if (p == view) return true;
        return false;
    }

    // ------------------------------------------------------------------ girişi atla
    private long[] intro;   // the series' learned intro {start, end} ms, or null
    private IntroSkip introLearn = new IntroSkip();
    private long creditsLeft = -1;   // learned: the credits begin this long before the end
    private volatile long userSeekAt;
    private TextView introChip;

    private void buildIntroChip(FrameLayout root) {
        introChip = Ui.text(this, Ui.sans700, 24, Ui.DARK);
        introChip.setText(L.t("OK   \u23ED   Girişi atla", "OK   \u23ED   Skip intro"));
        introChip.setContentDescription(L.t("Girişi atla. Tamam'a basın", "Skip intro. Press OK"));
        introChip.setShadowLayer(0, 0, 0, 0);
        introChip.setPadding(Ui.px(30), Ui.px(16), Ui.px(30), Ui.px(17));
        introChip.setBackground(Ui.rounded(32, 0xFFFFFFFF, 0));
        introChip.setElevation(Ui.px(20));
        introChip.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, Ui.px(80), Ui.px(150));
        root.addView(introChip, lp);
    }

    /** Once a second: learn a finished skip, and show the button while the learned intro plays. */
    private void introTick() {
        if (player == null || introChip == null) return;
        long[] skip = introLearn.chain(android.os.SystemClock.uptimeMillis());
        long[] learned = skip != null && IntroSkip.learnable(skip[0], skip[1]) ? skip : null;
        long dur = player.getDuration();
        long cl = skip == null || learned != null || dur == C.TIME_UNSET ? -1 : IntroSkip.creditsFrom(skip[0], skip[1], dur);
        if (cl > 0 && series != null) {
            IntroSkip.saveCredits(this, series, cl);
            creditsLeft = cl;
            android.util.Log.i("ZaplaIntro", "credits " + series + " " + cl + " ms before the end");
        }
        if (learned != null && series != null) {
            IntroSkip.save(this, series, learned);
            intro = learned;
            android.util.Log.i("ZaplaIntro", "learned " + series + " " + learned[0] + "-" + learned[1]);
        }
        boolean show = IntroSkip.offer(intro, player.getCurrentPosition()) && player.isPlaying()
                && (nextCard == null || nextCard.getVisibility() != View.VISIBLE);
        if (show && introChip.getVisibility() != View.VISIBLE) android.util.Log.i("ZaplaIntro", "offer at " + player.getCurrentPosition());
        introChip.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------ sıradaki bölüm
    private LinearLayout nextCard;
    private TextView nextShow, nextEp, nextCount;
    private volatile String nextPage, nextTitle;
    private long endedAt, askingSince;

    /** Screen stays on only while something plays (Watching.keepAwake). */
    private void awake(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void buildNextCard(FrameLayout root) {
        nextCard = new LinearLayout(this);
        nextCard.setOrientation(LinearLayout.VERTICAL);
        nextCard.setPadding(Ui.px(36), Ui.px(30), Ui.px(36), Ui.px(32));
        nextCard.setBackground(Ui.rounded(26, 0xF2121418, 0x26FFFFFF));
        nextCard.setElevation(Ui.px(24));
        TextView eb = Ui.text(this, Ui.sans700, 18, Ui.RED);
        eb.setText(L.t("SIRADAKİ BÖLÜM", "NEXT EPISODE"));
        eb.setLetterSpacing(.22f);
        eb.setShadowLayer(0, 0, 0, 0);
        nextCard.addView(eb);
        nextShow = Ui.text(this, Ui.sans700, 36, 0xFFFFFFFF);
        nextShow.setSingleLine(true);
        nextShow.setEllipsize(TextUtils.TruncateAt.END);
        nextShow.setPadding(0, Ui.px(12), 0, 0);
        nextCard.addView(nextShow);
        nextEp = Ui.text(this, Ui.sans600, 24, Ui.INK);
        nextEp.setPadding(0, Ui.px(6), 0, 0);
        nextCard.addView(nextEp);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView go = Ui.text(this, Ui.sans700, 22, Ui.DARK);
        go.setText(L.t("OK   \u25B6   Oynat", "OK   \u25B6   Play"));
        go.setShadowLayer(0, 0, 0, 0);
        go.setPadding(Ui.px(26), Ui.px(14), Ui.px(26), Ui.px(15));
        go.setBackground(Ui.rounded(30, 0xFFFFFFFF, 0));
        row.addView(go);
        nextCount = Ui.text(this, Ui.sans600, 20, Ui.INK_DIM);
        nextCount.setShadowLayer(0, 0, 0, 0);
        nextCount.setPadding(Ui.px(20), 0, 0, 0);
        row.addView(nextCount);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
        rl.topMargin = Ui.px(22);
        nextCard.addView(row, rl);
        nextCard.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.px(560), -2, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, Ui.px(80), Ui.px(150));
        root.addView(nextCard, lp);
    }

    /** The red badge says CANLI only when the stream really is live; a file or a film shows the brand. */
    private void markLive() {
        if (brand == null || player == null) return;
        brand.setText(player.isCurrentMediaItemLive() ? L.t("●  CANLI", "●  LIVE") : Ui.BRAND.toUpperCase(java.util.Locale.ROOT));
    }

    /** Dizi bölümüyse sıradaki bölüm sitede aranır (adres kalıbından; sayfa gerçekten var mı diye denetlenir). */
    private void findNextEpisode(String page, int token) {
        nextPage = null;
        nextTitle = null;
        endedAt = 0;
        if (nextCard != null) nextCard.setVisibility(View.GONE);
        if (page == null || Library.seriesKey(page) == null) return;
        new Thread(() -> {
            JSONObject n = Library.nextEpisode(this, page);
            if (n == null) return;
            runOnUiThread(() -> {
                if (token != loadToken) return;
                nextPage = n.optString("page");
                nextTitle = n.optString("title");
                Library.Name nm = Library.parse(nextTitle);
                nextShow.setText(nm.show);
                nextEp.setText(nm.episode.isEmpty() ? Library.host(nextPage) : nm.episode);
            });
        }).start();
    }

    /** Jenerikte (son 2,5 dk) kart görünür; bölüm bitince 10 sn sonra sıradaki kendiliğinden başlar. */
    private final Runnable nextTick = new Runnable() {
        @Override public void run() {
            view.postDelayed(this, 1000);
            introTick();
            liveTick();
            if (player == null || nextPage == null || nextPage.isEmpty()) { nextCard.setVisibility(View.GONE); return; }
            long d = player.getDuration(), p = player.getCurrentPosition();
            boolean ended = player.getPlaybackState() == Player.STATE_ENDED;
            boolean credits = d != C.TIME_UNSET && d > 10 * 60_000L && d - p < IntroSkip.cardWindow(creditsLeft);
            if (!ended) endedAt = 0;
            if (ended && endedAt == 0) endedAt = System.currentTimeMillis();
            boolean show = ended || credits;
            if (show && nextCard.getVisibility() != View.VISIBLE) {
                nextCard.setVisibility(View.VISIBLE);
                nextCard.setAlpha(0f);
                nextCard.setTranslationY(Ui.px(30));
                nextCard.animate().alpha(1f).translationY(0).setDuration(300).start();
            } else if (!show) nextCard.setVisibility(View.GONE);
            if (!(ended && Watching.shouldAsk())) askingSince = 0;
            if (ended && Watching.shouldAsk()) {
                // nobody has pressed anything for a long while: wait for an answer, start nothing
                if (askingSince == 0) askingSince = System.currentTimeMillis();
                if (Watching.shouldGiveUp(System.currentTimeMillis() - askingSince)) { saveHistory(); finish(); return; }
                nextCount.setText(L.t("Hâlâ izliyor musunuz?  OK: devam · Geri: çık", "Still watching?  OK: go on · Back: exit"));
            } else if (ended) {
                long left = 10 - (System.currentTimeMillis() - endedAt) / 1000;
                if (left <= 0) { Watching.autoStarted(); goNext(); return; }
                nextCount.setText(L.t(left + " sn içinde başlıyor", "Starts in " + left + " s"));
            } else nextCount.setText(L.t("Geri: çık", "Back: exit"));
        }
    };

    /** Sıradaki bölümü ana ekran açar (sayfa TV'de okunur); bu bölüm izlendi olarak kaydedilir. */
    private void goNext() {
        String page = nextPage, title = nextTitle;
        if (page == null || page.isEmpty()) return;
        view.removeCallbacks(nextTick);
        saveHistory();
        ReadyActivity.allowedNext = page;
        startActivity(new Intent(this, ReadyActivity.class).setAction(ReadyActivity.ACTION_PLAY_NEXT)
                .putExtra("page", page).putExtra("title", title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN) Watching.touch();
        if (sleepWarned && k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN && k != KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (e.getAction() == KeyEvent.ACTION_UP) {   // the key only gives more time; it does not also seek or pause
                setSleep(SLEEP_MORE_MIN);
                android.util.Log.i("ZaplaTV", "sleep timer: " + SLEEP_MORE_MIN + " more minutes");
            }
            return true;
        }
        if (menu != null && menu.shown() && menu.key(e)) return true;   // the settings menu has the remote while open
        // the Back press that just closed the menu (by the system's Back callback, before the key came) closes nothing else
        if (menu != null && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) && menu.justClosed()) return true;
        // Menu (or the remote's settings / captions key), or Up while the controls are hidden: the player's settings menu
        if (menu != null && player != null && (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_SETTINGS || k == KeyEvent.KEYCODE_CAPTIONS
                || (k == KeyEvent.KEYCODE_DPAD_UP && !view.isControllerFullyVisible()))) {
            if (e.getAction() == KeyEvent.ACTION_UP) { view.hideController(); menu.open(); }
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                || k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || k == KeyEvent.KEYCODE_MEDIA_REWIND)) userSeekAt = android.os.SystemClock.uptimeMillis();
        // "Girişi atla" görünürken OK: girişin sonuna
        if (introChip != null && introChip.getVisibility() == View.VISIBLE && !view.isControllerFullyVisible() && intro != null
                && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
            if (e.getAction() == KeyEvent.ACTION_UP && player != null) {
                android.util.Log.i("ZaplaIntro", "skipped to " + intro[1]);
                player.seekTo(intro[1]);
                introChip.setVisibility(View.GONE);
            }
            return true;
        }
        // Sıradaki bölüm kartı görünürken OK: sıradakine geç
        if (nextCard != null && nextCard.getVisibility() == View.VISIBLE && !view.isControllerFullyVisible()
                && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
            if (e.getAction() == KeyEvent.ACTION_UP) goNext();
            return true;
        }
        // Geri: kontroller açık olsa da olmasa da oynatıcıdan tek basışta çık
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) finish();
            return true;
        }
        // Kontroller açıkken de Sağ/Sol sarar, odak bir kontrol düğmesinde değilse: art arda basışların hepsi sayılır
        // (önceden kontroller açıldıktan sonraki basışlar boşa gidiyordu; 600 ms arayla 9 basışın 4'ü sarıyordu)
        if (e.getAction() == KeyEvent.ACTION_DOWN && player != null && view.isControllerFullyVisible()
                && (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_LEFT) && !onControlButton()) {
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) player.seekForward(); else player.seekBack();
            bumpHide();
            return true;
        }
        // Oynatma sırasında OK tuşu: duraklat/devam (kontroller kapalıyken)
        if (e.getAction() == KeyEvent.ACTION_DOWN && player != null && !view.isControllerFullyVisible()) {
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                player.setPlayWhenReady(!player.getPlayWhenReady());
                showControls();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) { player.seekForward(); showControls(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) { player.seekBack(); showControls(); return true; }
        }
        boolean r = super.dispatchKeyEvent(e);
        if (view.isControllerFullyVisible()) bumpHide();   // her tuş basışı süreyi yeniler
        return r;
    }

    // ------------------------------------------------------------------ Ambilight (Sedir akıllı ampulü)
    private final android.graphics.Bitmap ambiBmp = android.graphics.Bitmap.createBitmap(32, 18, android.graphics.Bitmap.Config.ARGB_8888);
    private int ambiFails;
    private boolean ambiOn;

    private void startAmbi() {
        if (ambiOn) return;
        ambiOn = true;
        ambiFails = 0;
        view.removeCallbacks(ambiTick);
        view.postDelayed(ambiTick, 1500);
    }

    private void stopAmbi() {
        if (!ambiOn) return;
        ambiOn = false;
        view.removeCallbacks(ambiTick);
        try { sendBroadcast(new android.content.Intent("app.sedir.home.AMBI").setPackage("app.sedir.home").putExtra("end", true)); } catch (Exception ignored) { }
    }

    /** İki saniyede bir görüntüden küçük bir örnek alır; baskın (doygunluğa göre ağırlıklı) rengi Sedir'e yollar. */
    private final Runnable ambiTick = new Runnable() {
        @Override public void run() {
            if (!ambiOn || player == null) return;
            view.postDelayed(this, 2000);
            if (!player.isPlaying()) return;
            View sv = view.getVideoSurfaceView();
            if (!(sv instanceof android.view.SurfaceView) || android.os.Build.VERSION.SDK_INT < 24) return;
            android.view.SurfaceView surf = (android.view.SurfaceView) sv;
            if (!surf.getHolder().getSurface().isValid()) return;
            try {
                android.view.PixelCopy.request(surf, ambiBmp, r -> {
                    if (r != android.view.PixelCopy.SUCCESS) { if (++ambiFails > 4) { ambiOn = false; view.removeCallbacks(ambiTick); } return; }
                    int c = dominant(ambiBmp);
                    try { sendBroadcast(new android.content.Intent("app.sedir.home.AMBI").setPackage("app.sedir.home").putExtra("rgb", c)); } catch (Exception ignored) { }
                }, new android.os.Handler(android.os.Looper.getMainLooper()));
            } catch (Exception e) { ambiFails++; }
        }
    };

    private static int dominant(android.graphics.Bitmap b) {
        float r = 0, g = 0, bl = 0, w = 0, lum = 0;
        float[] hsv = new float[3];
        int n = 0;
        for (int y = 0; y < b.getHeight(); y++)
            for (int x = 0; x < b.getWidth(); x++) {
                int p = b.getPixel(x, y);
                android.graphics.Color.colorToHSV(p, hsv);
                float k = .05f + hsv[1] * hsv[2];
                r += android.graphics.Color.red(p) * k; g += android.graphics.Color.green(p) * k; bl += android.graphics.Color.blue(p) * k; w += k;
                lum += hsv[2];
                n++;
            }
        if (w <= 0) return 0xFF000000;
        int col = android.graphics.Color.rgb(Math.round(r / w), Math.round(g / w), Math.round(bl / w));
        android.graphics.Color.colorToHSV(col, hsv);
        hsv[2] = Math.max(.08f, Math.min(1f, lum / n * 1.4f));   // sahnenin genel aydınlığı
        return android.graphics.Color.HSVToColor(hsv);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopAmbi();
        saveHistory();   // ana ekran yenilenmeden önce kaydedilsin
    }

    @Override
    protected void onStart() { super.onStart(); CastService.visibleScreens++; }

    @Override
    protected void onStop() {
        super.onStop();
        if (menu != null) menu.dropPending();   // a subtitle delay still waiting is not applied to a closing player
        CastService.visibleScreens = Math.max(0, CastService.visibleScreens - 1);
        // Oynatıcıdan çıkılınca (Geri, Ana ekran, başka uygulama) tamamen kapan: yalnızca konum hatırlanır,
        // bellekte oynatıcı ya da görüntü tutulmaz.
        saveHistory();
        dropDisplayMode();   // the TV goes back to its own mode when the player closes
        if (player != null) { player.release(); player = null; view.setPlayer(null); ClearVoice.attach(this, 0); }
        if (!isFinishing()) finishAndRemoveTask();
        CastService.idle(this);
    }

    private JSONObject historyExtras;

    private void saveHistory() {
        if (player == null || historyExtras == null) return;
        long d = player.getDuration();
        History.save(this, historyKey == null ? titleText : historyKey, titleText, player.getCurrentPosition(),
                d == C.TIME_UNSET ? 0 : d, historyExtras, creditsLeft);
        Index.progress(this, historyKey, player.getCurrentPosition(), d == C.TIME_UNSET ? 0 : d, creditsLeft);
    }

    @Override
    protected void onDestroy() {
        if (captionWatch != null) getSystemService(android.view.accessibility.CaptioningManager.class).removeCaptioningChangeListener(captionWatch);
        if (describeWatch != null && android.os.Build.VERSION.SDK_INT >= 33)
            getSystemService(android.view.accessibility.AccessibilityManager.class).removeAudioDescriptionRequestedChangeListener(
                    (android.view.accessibility.AccessibilityManager.AudioDescriptionRequestedChangeListener) describeWatch);
        view.removeCallbacks(nextTick);
        if (current == this) { current = null; sleepAt = 0; }   // the timer's callbacks were on this view: they are gone
        if (player != null) { player.release(); player = null; ClearVoice.attach(this, 0); }
        spoken.release();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ uzaktan kumanda
    static JSONObject status() {
        if (current == null && VlcActivity.live()) return VlcActivity.status();
        JSONObject o = new JSONObject();
        try {
            PlayerActivity a = current;
            ExoPlayer p = a == null ? null : a.player;
            o.put("active", p != null);
            if (p != null) {
                // ExoPlayer ana iş parçacığından okunmalı; değerleri o an için kopyala
                final long[] v = new long[5];
                final boolean[] playing = new boolean[1];
                final Object lock = new Object();
                final boolean[] done = new boolean[1];
                a.runOnUiThread(() -> {
                    v[0] = p.getCurrentPosition();
                    long d = p.getDuration();
                    v[1] = d == C.TIME_UNSET ? 0 : d;
                    v[2] = p.getPlaybackState();
                    androidx.media3.exoplayer.DecoderCounters dc = p.getVideoDecoderCounters();   // for long-session measurement
                    if (dc != null) { dc.ensureUpdated(); v[3] = dc.renderedOutputBufferCount; v[4] = dc.droppedBufferCount; } else v[3] = v[4] = -1;
                    playing[0] = p.getPlayWhenReady();
                    synchronized (lock) { done[0] = true; lock.notifyAll(); }
                });
                synchronized (lock) { if (!done[0]) lock.wait(1000); }
                o.put("position", v[0] / 1000.0);
                o.put("duration", v[1] / 1000.0);
                o.put("playing", playingNow(playing[0], (int) v[2], a.failingSince > 0));
                o.put("buffering", v[2] == Player.STATE_BUFFERING || a.failingSince > 0);
                if (a.failingSince > 0) o.put("reconnecting", true);
                o.put("title", a.titleText);
                o.put("audio", audioInfo);
                o.put("quality", qualityNow);
                o.put("speed", speedNow);
                o.put("spokenSubs", SpokenSubs.on(a));
                o.put("mono", MonoMix.on(a));
                o.put("sleepMin", sleepAt > 0 ? Math.max(0, (sleepAt - System.currentTimeMillis()) / 60000) : 0);
                o.put("subDelay", a.subDelaySec);
                o.put("audioDelay", a.audioDelayMs() / 1000.0);
                o.put("frameRate", a.frameRateOn());
                o.put("guide", Guide.on(a));
                o.put("clearVoice", ClearVoice.on(a));
                o.put("displayHz", Math.round(a.getWindowManager().getDefaultDisplay().getMode().getRefreshRate() * 1000) / 1000.0);
                o.put("subLook", a.subLookNow());
                if (firstFrameMs >= 0) o.put("firstFrameMs", firstFrameMs);
                o.put("aspect", aspectNow);
                if (v[3] >= 0) o.put("framesShown", v[3]).put("framesDropped", v[4]);
            }
            // only while the player screen is open: a closed one's old error is not today's news
            o.put("error", a != null ? lastError : "");
            if (a != null && !lastError.isEmpty() && !whyTitle.isEmpty()) o.put("why", whyTitle).put("whyAdvice", whyAdvice);
        } catch (Exception ignored) { }
        return o;
    }

    /** Ana iş parçacığında çalıştırıp sonucu bekler (ExoPlayer yalnızca oradan okunabilir). */
    private static <T> T onUi(PlayerActivity a, java.util.concurrent.Callable<T> job) throws Exception {
        java.util.concurrent.FutureTask<T> t = new java.util.concurrent.FutureTask<>(job);
        a.runOnUiThread(t);
        return t.get(2, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static final Locale TR = new Locale("tr");

    static String trackLabel(androidx.media3.common.Format f, int type, int n) {
        boolean hasLang = f.language != null && !f.language.equals("und") && !f.language.isEmpty();
        String lang = hasLang ? new Locale(f.language).getDisplayLanguage(TR) : "";
        String langEn = hasLang ? new Locale(f.language).getDisplayLanguage(Locale.ENGLISH) : "";
        String label = f.label != null ? f.label.trim() : "";
        // Etiket sadece dil adıysa (ör. "English") tekrar etme; Türkçe dil adını göster
        boolean labelIsLang = label.isEmpty() || label.equalsIgnoreCase(langEn) || label.equalsIgnoreCase(lang)
                || label.equalsIgnoreCase(f.language == null ? "" : f.language);
        String name = !lang.isEmpty() && label.toLowerCase(TR).startsWith(lang.toLowerCase(TR)) ? label   // "Türkçe (dosya)"; the notes below still added
                : !lang.isEmpty() ? lang + (labelIsLang ? "" : " · " + label)
                : !label.isEmpty() ? label : (type == C.TRACK_TYPE_AUDIO ? L.t("Ses ", "Audio ") : L.t("Altyazı ", "Subtitles ")) + n;
        // the notes below, each only when the label does not already say it (a file's "Türkçe 5.1", "English SDH")
        String low = " " + label.toLowerCase(Locale.ROOT).replace("\u0307", "").replace('(', ' ').replace(')', ' ') + " ";   // Turkish İ lowercases to i + a dot mark
        if ((f.selectionFlags & C.SELECTION_FLAG_FORCED) != 0 && !hasWord(low, "zorunlu", "forced")) name += L.t(" · zorunlu", " · forced");
        // what the track is for, so a blind or deaf viewer can find theirs by name (the guide reads it)
        if (type == C.TRACK_TYPE_AUDIO && (f.roleFlags & C.ROLE_FLAG_DESCRIBES_VIDEO) != 0 && !hasWord(low, "betim", "descri", " ad "))
            name += L.t(" · sesli betimleme", " · audio description");
        if (type == C.TRACK_TYPE_TEXT && (f.roleFlags & C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0 && !hasWord(low, "sdh", "işitme", "isitme", "hearing", " cc "))
            name += L.t(" · işitme engelliler için (SDH)", " · SDH, sounds described");
        if ((f.roleFlags & C.ROLE_FLAG_COMMENTARY) != 0 && !hasWord(low, "yorum", "comment"))
            name += L.t(" · yorum", " · commentary");
        if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 2) {
            String ch = f.channelCount == 6 ? "5.1" : f.channelCount == 8 ? "7.1" : f.channelCount + L.t(" kanal", " channels");
            if (!hasWord(low, ch.toLowerCase(Locale.ROOT))) name += " · " + ch;
        }
        if (type == C.TRACK_TYPE_AUDIO && f.sampleMimeType != null) {
            if (f.sampleMimeType.equals(MimeTypes.AUDIO_AC3)) { if (!hasWord(low, "dolby", "ac3", "ac-3")) name += " · Dolby Digital"; }
            else if (f.sampleMimeType.equals(MimeTypes.AUDIO_E_AC3) || f.sampleMimeType.equals(MimeTypes.AUDIO_E_AC3_JOC)) { if (!hasWord(low, "dolby", "eac3", "e-ac-3", "atmos")) name += " · Dolby Digital Plus"; }
            else if (f.sampleMimeType.equals(MimeTypes.AUDIO_DTS)) { if (!hasWord(low, "dts")) name += " · DTS"; }
        }
        return name;
    }

    private static boolean hasWord(String low, String... any) {
        for (String w : any) if (low.contains(w)) return true;
        return false;
    }

    /** {audio:[{label,selected}], text:[{label,selected}], textOff:bool} — listedeki sıra seçim için kullanılır. */
    static JSONObject tracks() {
        JSONObject o = new JSONObject();
        PlayerActivity a = current;
        if ((a == null || a.player == null) && VlcActivity.live()) return VlcActivity.tracks();   // a file VLC plays: its tracks
        if (a == null || a.player == null) return o;
        try {
            return onUi(a, () -> {
                JSONObject r = new JSONObject();
                org.json.JSONArray au = new org.json.JSONArray(), tx = new org.json.JSONArray();
                boolean anyText = false;
                for (androidx.media3.common.Tracks.Group g : a.player.getCurrentTracks().getGroups()) {
                    int type = g.getType();
                    if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) continue;
                    for (int i = 0; i < g.length; i++) {
                        if (!g.isTrackSupported(i)) continue;
                        androidx.media3.common.Format f = g.getTrackFormat(i);
                        if (type == C.TRACK_TYPE_TEXT && MimeTypes.APPLICATION_CEA608.equals(f.sampleMimeType) && f.language == null) continue;
                        org.json.JSONArray arr = type == C.TRACK_TYPE_AUDIO ? au : tx;
                        boolean sel = g.isTrackSelected(i);
                        if (type == C.TRACK_TYPE_TEXT && sel) anyText = true;
                        arr.put(new JSONObject().put("label", trackLabel(f, type, arr.length() + 1)).put("selected", sel));
                    }
                }
                r.put("audio", au).put("text", tx).put("textOff", !anyText);

                // Kalite: ana listedeki çözünürlükler ya da ayrı kalite listeleri
                org.json.JSONArray vq = new org.json.JSONArray();
                java.util.List<int[]> vt = a.videoTracks();
                if (vt.size() > 1) {
                    boolean auto = !a.player.getTrackSelectionParameters().overrides.keySet().stream()
                            .anyMatch(tg -> tg.type == C.TRACK_TYPE_VIDEO);
                    for (int[] t : vt) {
                        androidx.media3.common.Tracks.Group g = a.player.getCurrentTracks().getGroups().get(t[0]);
                        androidx.media3.common.Format f = g.getTrackFormat(t[1]);
                        String l = qualityName(f.width, f.height) + (f.bitrate > 0 ? " · " + String.format(Locale.US, "%.1f", f.bitrate / 1e6).replace('.', ',') + " Mbps" : "");
                        if (f.width >= 3200) l += L.t(" (TV'niz 1080p gösterir)", " (your TV shows 1080p)");
                        vq.put(new JSONObject().put("label", l).put("selected", !auto && g.isTrackSelected(t[1])));
                    }
                    r.put("videoAuto", auto).put("videoMode", "tracks");
                } else if (a.videoAlts.size() > 1) {
                    for (int i = 0; i < a.videoAlts.size(); i++) {
                        String u = a.videoAlts.get(i);
                        String l = a.measured.containsKey(u) ? a.measured.get(u) : "";
                        String est = a.altLabels.containsKey(u) ? a.altLabels.get(u) : "";
                        if (l.isEmpty()) l = est.isEmpty() ? L.t("Kalite seçeneği ", "Quality option ") + (i + 1) : est;
                        else if (!est.isEmpty()) l += est.substring(est.indexOf(" · "));
                        vq.put(new JSONObject().put("label", l).put("selected", u.equals(a.currentUrl)));
                    }
                    r.put("videoAuto", false).put("videoMode", "sources");
                }
                r.put("video", vq).put("quality", qualityNow);
                return r;
            });
        } catch (Exception e) {
            return o;
        }
    }

    static String fmt(double v) {
        String s = String.format(Locale.US, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.replace('.', ',');
    }

    // ---------------- uyku zamanlayıcı
    private final Runnable sleepTask = () -> { sleepWarned = false; showNotice(L.t("Uyku zamanlayıcı: kapatılıyor", "Sleep timer: closing")); view.postDelayed(this::finish, 2500); };
    static final int SLEEP_MORE_MIN = 15;
    private boolean sleepWarned;   // the last minute: the next key gives 15 more minutes
    /** A minute before the end: said and shown, so someone who can't see the screen isn't cut off without warning. */
    private final Runnable sleepWarn = () -> {
        sleepWarned = true;
        android.util.Log.i("ZaplaTV", "sleep timer: one minute left");
        showNotice(L.t("Uyku zamanlayıcı: 1 dakika sonra kapanacak. " + SLEEP_MORE_MIN + " dakika uzatmak için bir tuşa basın.",
                "Sleep timer: closing in 1 minute. Press a key for " + SLEEP_MORE_MIN + " more minutes."));
    };
    private static volatile long sleepAt = 0;
    private static volatile float speedNow = 1f;

    private void setSleep(int minutes) { setSleepMs(minutes * 60_000L, minutes); }

    private void setSleepMs(long ms, int minutes) {
        view.removeCallbacks(sleepTask);
        view.removeCallbacks(sleepWarn);
        sleepWarned = false;
        if (ms <= 0) { sleepAt = 0; showNotice(L.t("Uyku zamanlayıcı kapalı", "Sleep timer off")); return; }
        sleepAt = System.currentTimeMillis() + ms;
        view.postDelayed(sleepTask, ms);
        view.postDelayed(sleepWarn, Math.max(0, ms - 60_000L));
        if (minutes > 0) showNotice(L.t("Uyku zamanlayıcı: " + minutes + " dk sonra kapanacak", "Sleep timer: closes in " + minutes + " min"));
        else showNotice(L.t("Uyku zamanlayıcı: " + ms / 1000 + " sn sonra kapanacak", "Sleep timer: closes in " + ms / 1000 + " s"));   // the test path
    }

    // ---------------- ekran oranı (kalıcı): 0 sığdır, 1 yakınlaştır, 2 ekrana yay
    void setAspect(int mode, boolean announce) {
        android.content.SharedPreferences sp = getSharedPreferences("player", MODE_PRIVATE);
        if (mode < 0) mode = sp.getInt("aspect", 0); else sp.edit().putInt("aspect", mode).apply();
        int m = mode == 1 ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                : mode == 2 ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                : androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT;
        view.setResizeMode(m);
        aspectNow = mode;
        if (announce) showNotice(L.t("Ekran oranı: ", "Aspect: ") + (mode == 1 ? L.t("Yakınlaştır", "Zoom") : mode == 2 ? L.t("Ekrana yay", "Stretch") : L.t("Sığdır", "Fit")));
    }

    private static volatile int aspectNow = 0;

    // ---------------- altyazı görünümü (kalıcı)
    static final int SUB_BOX = 0, SUB_OUTLINE = 1, SUB_YELLOW = 2;

    /**
     * Subtitle looks. Default: white with a black outline and no box (Netflix, Infuse), which hides less of the
     * picture; the old semi-transparent box stays for busy scenes; yellow outline for those who read it best.
     */
    static androidx.media3.ui.CaptionStyleCompat subLook(int look) {
        int none = 0x00000000;
        switch (look) {
            case SUB_BOX: return new androidx.media3.ui.CaptionStyleCompat(0xFFFFFFFF, 0x99000000, none,
                    androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, 0xFF000000, Ui.sans600);
            case SUB_YELLOW: return new androidx.media3.ui.CaptionStyleCompat(0xFFFFE15A, none, none,
                    androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, 0xFF000000, Ui.sans600);
            default: return new androidx.media3.ui.CaptionStyleCompat(0xFFFFFFFF, none, none,
                    androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, 0xFF000000, Ui.sans600);
        }
    }

    @Override public int subLookNow() { return getSharedPreferences("player", MODE_PRIVATE).getInt("subLook", SUB_OUTLINE); }

    void setSubLook(int look) {
        if (look < SUB_BOX || look > SUB_YELLOW) return;
        getSharedPreferences("player", MODE_PRIVATE).edit().putInt("subLook", look).apply();
        if (view.getSubtitleView() != null) view.getSubtitleView().setStyle(subLook(look));
        showNotice(look == SUB_BOX ? L.t("Altyazı: kutulu", "Subtitles: boxed")
                : look == SUB_YELLOW ? L.t("Altyazı: sarı kenarlıklı", "Subtitles: yellow outline")
                : L.t("Altyazı: kenarlıklı", "Subtitles: outline"));
    }

    void applySubStyle(float size, float pos) {
        android.content.SharedPreferences sp = getSharedPreferences("player", MODE_PRIVATE);
        if (size > 0) sp.edit().putFloat("subSize", size).apply();
        if (pos >= 0) sp.edit().putFloat("subPos", pos).apply();
        if (view.getSubtitleView() != null) {
            androidx.media3.ui.CaptionStyleCompat system = SystemA11y.style(this, sp.contains("subLook"));
            view.getSubtitleView().setStyle(system != null ? system : subLook(subLookNow()));   // the TV's caption preset, if chosen there
            if (system != null) android.util.Log.i("ZaplaTV", "subtitle style from the TV's caption settings");
            float scale = SystemA11y.captionScale(this);
            view.getSubtitleView().setFractionalTextSize(sp.getFloat("subSize", 0.058f) * scale);
            android.util.Log.i("ZaplaTV", "subtitle size " + sp.getFloat("subSize", 0.058f) + " x caption scale " + scale);
            view.getSubtitleView().setBottomPaddingFraction(sp.getFloat("subPos", 0.07f));
        }
        if (size > 0 || pos >= 0) showNotice(size > 0 ? L.t("Altyazı boyutu değişti", "Subtitle size changed") : L.t("Altyazı konumu değişti", "Subtitle position changed"));
    }

    double subDelaySec = 0;

    // ------------------------------------------------------------------ kare hızı eşleme
    private boolean frameRateOn() { return FrameRate.on(this); }

    private int askedMode;   // the display mode this player asked for, 0 when none

    /** With the setting on, asks the TV for a mode whose refresh rate fits the video's frame rate (FrameRate). */
    /** The selected video track's frame rate from the tracks (the player's own video format is not set yet), or -1. */
    private static double videoFps(androidx.media3.common.Tracks tracks) {
        for (androidx.media3.common.Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < g.length; i++) if (g.isTrackSelected(i) && g.getTrackFormat(i).frameRate > 0) return g.getTrackFormat(i).frameRate;
        }
        return -1;
    }

    private double lastFps = -1;

    private void matchFrameRate() { matchFrameRate(lastFps); }

    private void matchFrameRate(double known) {
        if (player == null) return;
        if (!frameRateOn()) { dropDisplayMode(); return; }
        double fps = known;
        if (fps <= 0) { androidx.media3.common.Format f = player.getVideoFormat(); fps = f == null ? -1 : f.frameRate; }
        if (fps > 0 && Math.abs(fps - lastFps) < 0.001 && askedMode != 0) return;   // already asked for this video
        if (fps > 0) lastFps = fps;
        askedMode = FrameRate.apply(this, fps, askedMode, "exo");
    }

    private void dropDisplayMode() { askedMode = FrameRate.drop(this, askedMode); }

    void frameRate(boolean on) {
        getSharedPreferences("player", MODE_PRIVATE).edit().putBoolean("matchFrameRate", on).apply();
        matchFrameRate();
        showNotice(on ? L.t("Kare hızı eşleme: açık (TV bir an kararabilir)", "Match frame rate: on (the TV may go dark for a moment)")
                : L.t("Kare hızı eşleme: kapalı", "Match frame rate: off"));
    }

    /** Audio delay in ms, kept per device (it belongs to the speakers or headphones, not to a video). */
    @Override public long audioDelayMs() { return getSharedPreferences("player", MODE_PRIVATE).getLong("audioDelayMs", 0); }

    /** Sound later (+) or earlier (−) against the picture; takes effect at once, no reload. */
    void audioDelay(double sec) {
        if (Double.isNaN(sec)) return;
        long ms = AudioDelay.clamp(Math.round(sec * 1000));
        getSharedPreferences("player", MODE_PRIVATE).edit().putLong("audioDelayMs", ms).apply();
        AudioDelay.offsetUs = ms * 1000L;
        android.util.Log.i("ZaplaAudio", "audio delay " + ms + " ms");
        showNotice(ms == 0 ? L.t("Ses gecikmesi: yok", "Audio delay: off")
                : L.t("Ses gecikmesi: ", "Audio delay: ") + (ms > 0 ? "+" : "−") + fmt(Math.abs(ms) / 1000.0) + L.t(" sn", " s"));
    }

    /** Her kaynak aynı fabrikadan: videonun içindeki altyazı izleri subDelaySec kadar kaydırılarak okunur. */
    private DefaultMediaSourceFactory sources(androidx.media3.datasource.DataSource.Factory http) {
        return new DefaultMediaSourceFactory(new androidx.media3.datasource.DefaultDataSource.Factory(this, http),
                new SubShift(new androidx.media3.extractor.DefaultExtractorsFactory(), Math.round(subDelaySec * 1_000_000)));
    }

    /** Altyazıyı kaydır: ayrı dosyalar yeniden yazılır, videonun içindekiler okunurken kaydırılır; yayın aynı yerden yeniden hazırlanır. */
    /** When the last subtitle-delay reload began: its tracks are not known yet for a moment, the subtitles are still there. */
    private long subReloadAt;

    void subDelay(double sec) {
        if (Double.isNaN(sec)) return;
        if (!hasTextTrack() && android.os.SystemClock.uptimeMillis() - subReloadAt > 15_000) { showNotice(L.t("Bu videoda altyazı yok", "This video has no subtitles")); return; }
        subDelaySec = sec;
        Subs.shift(this, sec);
        // the reload builds a new player that picks tracks by the saved language: a track picked by hand (an SDH
        // subtitle next to a plain one of the same language, a second audio) is put back once the tracks are known
        if (!restorePending) {   // a second change during the reload keeps the choice from before the first one
            int[] at = new int[1];
            trackNames("audio", at); restoreAudio = at[0];
            boolean textOff = player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT);
            trackNames("text", at); restoreText = textOff ? -2 : at[0];   // −2: turned off
            restorePending = true;
        }
        pendingSeekMs = player.getCurrentPosition();
        float speed = player.getPlaybackParameters().speed;   // start() builds a new player at 1x: the chosen speed stays
        subReloadAt = android.os.SystemClock.uptimeMillis();
        start(currentUrl, lastHttp, lastProbe, lastHint, lastSubs, lastAudios);
        if (speed != 1f && player != null) { player.setPlaybackSpeed(speed); speedNow = speed; }
        showNotice(L.t("Altyazı gecikmesi: ", "Subtitle delay: ") + (sec > 0 ? "+" : "") + fmt(sec) + L.t(" sn", " s"));
    }

    private volatile boolean syncing;
    /** Each sync gets a number: a late answer from one that timed out is dropped. */
    private int syncToken;

    /** The subtitle file that is on, put on the speech (AutoSync): the sound is read apart, the video keeps playing. */
    void autoSync() {
        if (syncing) { showNotice(L.t("Eşitleme sürüyor…", "Already syncing…")); return; }
        if (player == null) return;
        String id = null;
        for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups())
            if (g.getType() == C.TRACK_TYPE_TEXT) for (int i = 0; i < g.length; i++) if (g.isTrackSelected(i)) id = g.getTrackFormat(i).id;
        if (id == null) { showNotice(L.t("Önce bir altyazı seçin", "Choose a subtitle first")); return; }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("ext(\\d+)").matcher(id);
        final boolean file = m.find();
        final String url = currentUrl;
        String low = url == null ? "" : url.toLowerCase(java.util.Locale.ROOT);
        if (player.isCurrentMediaItemLive() || low.contains(".m3u8") || low.contains(".mpd")) {
            showNotice(L.t("Otomatik eşitleme yayın akışlarında çalışmıyor; gecikmeyi elle ayarlayın", "Auto sync does not work on streams; set the delay by hand"));
            return;
        }
        final long pos = player.getCurrentPosition();
        final java.util.List<long[]> cues;
        long winFrom = Math.max(0, pos - 120_000), winLen = 240_000;   // 4 minutes around the viewer
        if (file) {
            cues = AutoSync.cues(Subs.original(this, Integer.parseInt(m.group(1))));
            if (cues.size() < AutoSync.MIN_CUES) { showNotice(L.t("Bu altyazıda yeterli satır yok", "Too few lines in this subtitle")); return; }
        } else {
            // a track inside the video: the lines the player has read around the viewer (from the last seek to a little ahead)
            cues = EmbeddedCues.between(id, pos - 120_000, pos + 120_000);
            android.util.Log.i("ZaplaSync", "embedded track " + id + ": " + cues.size() + " lines near " + pos / 1000 + " s, read " + java.util.Arrays.toString(EmbeddedCues.span(id)));
            if (cues.size() < AutoSync.MIN_CUES) {
                // nothing ever noted (a stream that does not go through our reader, a picture subtitle): waiting will not help
                showNotice(EmbeddedCues.span(id) == null && pos > 30_000
                        ? L.t("Bu altyazı izinde otomatik eşitleme yapılamıyor; gecikmeyi elle ayarlayın", "Auto sync is not available for this subtitle track; set the delay by hand")
                        : L.t("Altyazının yeterince satırı henüz okunmadı; biraz izleyip yeniden deneyin", "Not enough subtitle lines read yet; watch a little and try again"));
                return;
            }
            // the sound from half a minute before the first line to half a minute after the last (the widest shift tried)
            winFrom = Math.max(0, cues.get(0)[0] - 30_000);
            winLen = Math.min(240_000, cues.get(cues.size() - 1)[1] + 30_000 - winFrom);
        }
        // the sound track that is playing, so the same one is read
        String mime = null, lang = null;
        for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups())
            if (g.getType() == C.TRACK_TYPE_AUDIO) for (int i = 0; i < g.length; i++) if (g.isTrackSelected(i)) { mime = g.getTrackFormat(i).sampleMimeType; lang = g.getTrackFormat(i).language; }
        final String wantMime = mime, wantLang = lang;
        final Map<String, String> h = new HashMap<>(lastProps == null ? new HashMap<>() : lastProps);
        if (lastUa != null) h.put("User-Agent", lastUa);
        final long from = winFrom, len = winLen;
        final PlayerActivity self = this;
        final int token = ++syncToken;
        syncing = true;
        showNotice(L.t("Altyazı sese eşitleniyor…", "Syncing subtitles to the speech…"));
        Runnable giveUp = () -> { if (token == syncToken && syncing) { syncing = false; syncToken++; if (!isDestroyed()) showNotice(L.t("Ses okunamadı, eşitlenemedi", "Could not read the sound")); } };
        notice.postDelayed(giveUp, 60_000);   // a stalled server must not leave the row dead
        new Thread(() -> {
            AutoSync.Result r = null;
            try {
                float[] e = AutoSync.loudness(url, h, from, len, 45_000, wantMime, wantLang, part -> AutoSync.earlyEnough(AutoSync.best(part, cues)));
                r = e == null ? null : AutoSync.best(e, cues);
                android.util.Log.i("ZaplaSync", "from " + from + " ms: " + r);
            } catch (RuntimeException ex) {
                android.util.Log.w("ZaplaSync", "sync failed", ex);
            } finally {
                final AutoSync.Result res = r;
                runOnUiThread(() -> {
                    if (token != syncToken) return;   // timed out meanwhile
                    syncing = false;
                    notice.removeCallbacks(giveUp);
                    if (isFinishing() || isDestroyed() || player == null || !url.equals(currentUrl)) return;
                    if (res == null) { showNotice(L.t("Ses okunamadı, eşitlenemedi", "Could not read the sound")); return; }
                    if (!res.sure()) { showNotice(L.t("Konuşma ile altyazı eşleşmedi; gecikmeyi elle ayarlayın", "Speech and subtitles did not match; set the delay by hand")); return; }
                    if (Math.abs(res.delaySec - subDelaySec) < 0.15) { showNotice(L.t("Altyazı zaten sesle uyumlu", "Subtitles already match the speech")); return; }
                    self.subDelay(res.delaySec);
                    if (menu != null) menu.delayFound(res.delaySec);
                });
            }
        }, "zapla-sync").start();
    }

    /** Spoken subtitles: reads the lines aloud and lowers this player's sound meanwhile. */
    final SpokenSubs spoken = new SpokenSubs(this, v -> { if (player != null) player.setVolume(v); });

    /** The language of the subtitle track that is on ("" none). */
    private String textLanguage() {
        if (player == null) return "";
        for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups())
            if (g.getType() == C.TRACK_TYPE_TEXT) for (int i = 0; i < g.length; i++)
                if (g.isTrackSelected(i)) { String l = g.getTrackFormat(i).language; return l == null ? "" : l; }
        return "";
    }

    boolean textOn() {
        if (player == null) return false;
        for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups())
            if (g.getType() == C.TRACK_TYPE_TEXT && g.isSelected()) return true;
        return false;
    }

    private boolean restorePending;
    private int restoreAudio = -1, restoreText = -1;

    /** After a subtitle-delay reload: the audio and subtitle tracks that were playing before it, without a notice. */
    private void restoreTracks() {
        restorePending = false;
        if (player == null) return;
        int[] at = new int[1];
        autoTracks = true;   // putting back what was playing is not a new pick to remember for the series
        if (restoreAudio >= 0) { trackNames("audio", at); if (at[0] != restoreAudio) select(this, "audio", restoreAudio, false); }
        java.util.List<String> t = trackNames("text", at);
        if (restoreText == -2) select(this, "text", -1, false);
        else if (restoreText >= 0 && restoreText < t.size() && at[0] != restoreText) select(this, "text", restoreText, false);
        autoTracks = false;
        android.util.Log.i("ZaplaTV", "tracks after subtitle reload: audio " + restoreAudio + ", text " + restoreText);
    }

    @Override public boolean hasTextTrack() {
        if (player == null) return false;
        for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups())
            if (g.getType() == C.TRACK_TYPE_TEXT && g.length > 0) return true;
        return false;
    }

    /** Desteklenen görüntü izleri (grup, iz), çözünürlüğe göre yüksekten düşüğe. */
    private java.util.List<int[]> videoTracks() {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        java.util.List<androidx.media3.common.Tracks.Group> gs = player.getCurrentTracks().getGroups();
        for (int gi = 0; gi < gs.size(); gi++) {
            androidx.media3.common.Tracks.Group g = gs.get(gi);
            if (g.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < g.length; i++) {
                androidx.media3.common.Format f = g.getTrackFormat(i);
                // ileri sarma önizlemesi (I-frame) izleri gerçek kalite seçeneği değil
                if (g.isTrackSupported(i) && f.height > 0 && (f.roleFlags & C.ROLE_FLAG_TRICK_PLAY) == 0) out.add(new int[]{gi, i});
            }
        }
        out.sort((x, y) -> {
            androidx.media3.common.Format fx = gs.get(x[0]).getTrackFormat(x[1]), fy = gs.get(y[0]).getTrackFormat(y[1]);
            return fy.height != fx.height ? fy.height - fx.height : fy.bitrate - fx.bitrate;
        });
        return out;
    }

    /** Kalite seç: index -1 = otomatik (yalnızca ana liste). */
    private void selectVideo(int index) {
        java.util.List<int[]> vt = videoTracks();
        if (vt.size() > 1) {
            if (index < 0) {
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO).build());
                showNotice(L.t("Kalite: Otomatik", "Quality: Auto"));
                return;
            }
            if (index >= vt.size()) return;
            androidx.media3.common.Tracks.Group g = player.getCurrentTracks().getGroups().get(vt.get(index)[0]);
            int t = vt.get(index)[1];
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setOverrideForType(new androidx.media3.common.TrackSelectionOverride(g.getMediaTrackGroup(), t))
                    .build());
            showNotice(L.t("Kalite: ", "Quality: ") + qualityName(g.getTrackFormat(t).width, g.getTrackFormat(t).height));
        } else if (index >= 0 && index < videoAlts.size()) {
            switchSource(videoAlts.get(index));
        }
    }

    /** type: "audio" | "text"; index: tracks() listesindeki sıra; text için -1 = kapat */
    private static void select(PlayerActivity a, String which, int index) { select(a, which, index, true); }

    private static void select(PlayerActivity a, String which, int index, boolean say) {
        ExoPlayer p = a.player;
        int want = which.equals("audio") ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT;
        if (want == C.TRACK_TYPE_TEXT && index < 0) {
            p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
            if (say) a.showNotice(L.t("Altyazı kapalı", "Subtitles off"));
            return;
        }
        int n = 0;
        for (androidx.media3.common.Tracks.Group g : p.getCurrentTracks().getGroups()) {
            if (g.getType() != want) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                androidx.media3.common.Format f = g.getTrackFormat(i);
                if (want == C.TRACK_TYPE_TEXT && MimeTypes.APPLICATION_CEA608.equals(f.sampleMimeType) && f.language == null) continue;
                if (n++ == index) {
                    p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(want, false)
                            .setOverrideForType(new androidx.media3.common.TrackSelectionOverride(g.getMediaTrackGroup(), i))
                            .build());
                    if (say) a.showNotice((want == C.TRACK_TYPE_AUDIO ? L.t("Ses: ", "Audio: ") : L.t("Altyazı: ", "Subtitles: ")) + trackLabel(f, want, index + 1));
                    return;
                }
            }
        }
    }

    static void control(Context ctx, String action, double value) {
        if (action.equals("volup") || action.equals("voldown")) {
            AudioManager am = ctx.getSystemService(AudioManager.class);
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    action.equals("volup") ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
            return;
        }
        if (action.equals("guide")) { Guide.set(ctx, value >= 0.5); return; }   // the spoken guide: a setting of the TV, no player needed
        if (action.equals("mono")) {   // mono sound: a setting of the TV, changes the sound at once while playing
            MonoMix.set(ctx, value >= 0.5);
            if (current != null) {
                androidx.media3.common.Format af = current.player == null ? null : current.player.getAudioFormat();
                boolean direct = value >= 0.5 && af != null && MonoMix.passedThrough(ctx, af.sampleMimeType);
                // Dolby or DTS sent to the TV or receiver as it is: the setting is kept, but this sound does not change
                current.showNotice(direct ? L.t("Mono ses açık, ama bu ses TV'ye ya da alıcıya Dolby olarak gidiyor; mono olmaz. Başka bir ses dizisi seçin",
                                "Mono sound is on, but this sound goes to the TV or receiver as Dolby; it can't be made mono. Pick another audio track")
                        : value >= 0.5 ? L.t("Mono ses: açık", "Mono sound: on") : L.t("Mono ses: kapalı", "Mono sound: off"));
            }
            return;
        }
        if (action.equals("spokensubs")) {   // read the subtitles aloud: a setting of the TV, like clear dialogue
            boolean on = value >= 0.5;
            SpokenSubs.set(ctx, on);
            PlayerActivity p = current;
            if (p != null) {
                if (!on) p.spoken.hush();
                p.showNotice(!on ? L.t("Altyazıyı seslendirme: kapalı", "Read subtitles aloud: off")
                        : p.textOn() ? L.t("Altyazıyı seslendirme: açık", "Read subtitles aloud: on")
                        : L.t("Altyazıyı seslendirme açık; okunacak altyazı için önce bir altyazı seçin", "Read subtitles aloud is on; pick a subtitle track for it to read"));
            }
            return;
        }
        if (action.equals("clearvoice")) {   // clear dialogue: a setting of the TV, changes the sound at once while playing
            ClearVoice.set(ctx, value >= 0.5);
            if (current != null) current.showNotice(value >= 0.5 ? L.t("Net diyalog: açık", "Clear dialogue: on") : L.t("Net diyalog: kapalı", "Clear dialogue: off"));
            return;
        }
        if (action.equals("framerate"))   // a setting of the TV, not of one video: kept whichever player (or none) is open
            ctx.getSharedPreferences("player", Context.MODE_PRIVATE).edit().putBoolean("matchFrameRate", value >= 0.5).apply();
        PlayerActivity a = current;
        if (a == null) { VlcActivity.control(action, value); return; }   // the video moved to VLC
        if (action.equals("stop")) { a.finish(); return; }   // video yüklenmemiş olsa da (hata ekranı) kapat
        if (a.player == null) return;
        ExoPlayer p = a.player;
        switch (action) {
            case "toggle": p.setPlayWhenReady(!p.getPlayWhenReady()); break;
            case "play": p.play(); break;
            case "pause": p.pause(); break;
            case "seek": if (Double.isNaN(value)) return; a.userSeekAt = android.os.SystemClock.uptimeMillis(); p.seekTo((long) (value * 1000)); break;
            case "seekby": a.userSeekAt = android.os.SystemClock.uptimeMillis(); p.seekTo(Math.max(0, p.getCurrentPosition() + (long) (value * 1000))); break;
            case "audio": select(a, "audio", (int) value); return;
            case "text": select(a, "text", (int) value); return;
            case "video": a.selectVideo((int) value); return;
            case "speed": if (!(value > 0) || value > 4) return;   // 0, eksi, NaN: ExoPlayer IllegalArgumentException
                speedNow = (float) value; p.setPlaybackSpeed((float) value); a.showNotice(L.t("Hız: ", "Speed: ") + fmt(value) + "x"); return;
            case "sleep": if (Double.isNaN(value)) return; a.setSleep((int) value); return;
            case "sleepsec": if (BuildConfig.DEBUG) a.setSleepMs((long) (value * 1000), 0); return;   // tests: seconds
            case "subsize": a.applySubStyle((float) value, -1); return;
            case "subpos": a.applySubStyle(-1, (float) value); return;
            case "subdelay": a.subDelay(value); return;
            case "autosync": a.autoSync(); return;
            case "audiodelay": a.audioDelay(value); return;
            case "framerate": a.frameRate(value >= 0.5); return;
            case "sublook": a.setSubLook((int) value); return;
            case "aspect": a.setAspect((int) value, true); return;
            case "stop": a.finish(); return;
        }
        a.showControls();
    }
}
