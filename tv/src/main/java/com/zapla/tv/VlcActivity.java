package com.zapla.tv;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.util.ArrayList;
import java.util.Map;

/**
 * Yedek oynatıcı (VLC / FFmpeg): ExoPlayer'ın açamadığı biçim ve kodekler (AVI, WMV, FLV, eski MPEG-4,
 * desteklenmeyen ses biçimleri vb.) burada oynar. Görünüm ve kumanda davranışı ana oynatıcıyla aynıdır:
 * kontroller 3 sn sonra kaybolur, OK duraklat/devam, sol/sağ 10 sn, Geri tek basışta çıkar.
 */
public class VlcActivity extends Activity implements PlayerMenu.Host {
    private static final int HIDE_MS = 3000;

    private LibVLC vlc;
    private MediaPlayer mp;
    private LinearLayout top, bottom;
    private TextView title, time, message, state;
    private View fill, rest;
    private ProgressBar spinner;
    private String titleText, historyKey;
    private JSONObject historyExtras;
    private long startMs, resumeMs = -1;
    private boolean resumeChecked, ended;
    private int whyCode;
    private String host;

    /** The open VLC screen, for the phone's remote (status and controls), like PlayerActivity.current. */
    private static volatile VlcActivity current;
    private static volatile String vlcError = "", whyTitle = "", whyAdvice = "";

    static boolean live() { return current != null; }

    /** The same fields as PlayerActivity.status(), so the phone needs no change. */
    static JSONObject status() {
        JSONObject o = new JSONObject();
        try {
            VlcActivity a = current;
            MediaPlayer p = a == null ? null : a.mp;
            o.put("active", p != null && vlcError.isEmpty());
            o.put("frameRate", a != null && FrameRate.on(a));
            if (a != null) o.put("guide", Guide.on(a));
            if (p != null && vlcError.isEmpty()) {
                o.put("position", Math.max(0, p.getTime()) / 1000.0);
                o.put("duration", Math.max(0, p.getLength()) / 1000.0);
                o.put("playing", p.isPlaying());
                o.put("buffering", a.spinner != null && a.spinner.getVisibility() == View.VISIBLE);
                o.put("title", a.titleText);
                o.put("quality", "VLC");
                o.put("speed", p.getRate());
                o.put("subDelay", p.getSpuDelay() / 1_000_000.0);
                o.put("audioDelay", a.audioDelayMs() / 1000.0);
                o.put("sleepMin", a.sleepMinutesLeft());
            }
            o.put("error", a != null ? vlcError : "");
            if (a != null && !vlcError.isEmpty()) o.put("why", whyTitle).put("whyAdvice", whyAdvice);
        } catch (Exception ignored) { }
        return o;
    }

    /** The phone's track lists (same fields as PlayerActivity.tracks()), read on the main thread. */
    static JSONObject tracks() {
        VlcActivity a = current;
        if (a == null) return new JSONObject();
        java.util.concurrent.FutureTask<JSONObject> t = new java.util.concurrent.FutureTask<>(() -> {
            JSONObject r = new JSONObject();
            org.json.JSONArray au = new org.json.JSONArray(), tx = new org.json.JSONArray();
            if (a.mp != null && vlcError.isEmpty()) {
                int[] at = new int[1];
                java.util.List<String> n = a.trackNames("audio", at);
                for (int i = 0; i < n.size(); i++) au.put(new JSONObject().put("label", n.get(i)).put("selected", i == at[0]));
                n = a.trackNames("text", at);
                for (int i = 0; i < n.size(); i++) tx.put(new JSONObject().put("label", n.get(i)).put("selected", i == at[0]));
                r.put("textOff", at[0] < 0);
            }
            return r.put("audio", au).put("text", tx);
        });
        a.runOnUiThread(t);
        try { return t.get(2, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { return new JSONObject(); }
    }

    /** Remote actions; runs on the main thread (CastService posts it there). */
    static void control(String action, double value) {
        VlcActivity a = current;
        if (a == null) return;
        if (action.equals("stop")) { a.finish(); return; }
        MediaPlayer p = a.mp;
        if (p == null) return;
        switch (action) {
            case "toggle": if (p.isPlaying()) p.pause(); else p.play(); break;
            case "play": p.play(); break;
            case "pause": p.pause(); break;
            case "seek": if (!Double.isNaN(value) && value >= 0) p.setTime((long) (value * 1000)); break;
            case "seekby": p.setTime(Math.max(0, p.getTime() + (long) (value * 1000))); break;
            case "framerate":   // the setting itself is saved by PlayerActivity.control
                a.fpsTries = 0;
                a.matchFrameRate();
                break;
            case "speed": case "text": case "audio": case "subdelay": case "audiodelay": case "sleep":
                a.apply(action, value);   // the phone's player settings, as on the ExoPlayer screen
                return;
            default: return;
        }
        a.showControls();
    }

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Ui.sans700 == null) Ui.init(this, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));
        Intent in = getIntent();
        String url = in.getStringExtra("url");
        if (url == null) { finish(); return; }
        current = this;
        vlcError = ""; whyTitle = ""; whyAdvice = "";
        whyCode = in.getIntExtra("whyCode", 0);
        host = Uri.parse(url).getHost();
        titleText = in.getStringExtra("title");
        if (titleText == null || titleText.isEmpty()) titleText = Uri.parse(url).getHost();
        startMs = in.getLongExtra("startMs", 0);
        historyExtras = History.extrasOf(in);
        historyKey = History.keyOf(in.getStringExtra("page"), titleText);
        resumeChecked = startMs > 0 || in.getBooleanExtra("fromStart", false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        VLCVideoLayout video = new VLCVideoLayout(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));

        spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.RED));
        root.addView(spinner, new FrameLayout.LayoutParams(Ui.px(80), Ui.px(80), Gravity.CENTER));

        message = Ui.text(this, Ui.sans600, 28, Ui.INK);
        message.setGravity(Gravity.CENTER);
        message.setBackground(Ui.rounded(24, 0xE6121418, 0));   // as PlayerActivity: readable over a bright frame
        message.setPadding(Ui.px(44), Ui.px(26), Ui.px(44), Ui.px(28));
        message.setMaxWidth(Ui.px(1400));
        message.setVisibility(View.GONE);
        root.addView(message, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        notice = Ui.text(this, Ui.sans600, 22, Ui.INK);   // as PlayerActivity's: short messages, top right, read aloud
        notice.setBackground(Ui.rounded(18, 0xF01A1D22, 0));
        notice.setPadding(Ui.px(28), Ui.px(18), Ui.px(28), Ui.px(18));
        notice.setVisibility(View.GONE);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        nlp.setMargins(0, Ui.px(56), Ui.px(80), 0);
        root.addView(notice, nlp);

        // üst şerit
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(Ui.px(80), Ui.px(56), Ui.px(80), Ui.px(60));
        top.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xE6000000, 0xB3000000, 0x00000000}));   // as PlayerActivity: readable on a white frame
        TextView brand = Ui.text(this, Ui.sans700, 18, 0xFFFFFFFF);
        // not "LIVE": this player opens files too, and the ExoPlayer screen says "CANLI" only for a real live stream
        brand.setText(Ui.BRAND.toUpperCase(java.util.Locale.ROOT) + L.t("  ·  GENİŞ BİÇİM DESTEĞİ", "  ·  WIDE FORMAT SUPPORT"));
        brand.setLetterSpacing(.12f);
        brand.setShadowLayer(0, 0, 0, 0);
        brand.setPadding(Ui.px(14), Ui.px(7), Ui.px(14), Ui.px(7));
        brand.setBackground(Ui.rounded(10, Ui.RED_BADGE, 0));
        LinearLayout br = new LinearLayout(this);
        br.addView(brand);
        top.addView(br);
        title = Ui.text(this, Ui.sans700, 46, 0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, Ui.px(16), 0, 0);
        title.setText(titleText);
        top.addView(title);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // alt şerit: durum, ilerleme, süre
        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(Ui.px(80), Ui.px(60), Ui.px(80), Ui.px(56));
        bottom.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF0000000, 0xD0000000, 0x00000000}));   // the time read 1.8:1 on a white frame (kontrast.py)
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        state = Ui.text(this, Ui.sans700, 26, 0xFFFFFFFF);
        row.addView(state);
        View sp = new View(this);
        row.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        time = Ui.text(this, Ui.sans600, 24, Ui.INK);
        row.addView(time);
        bottom.addView(row);
        LinearLayout track = new LinearLayout(this);
        track.setBackground(Ui.rounded(3, 0x40FFFFFF, 0));
        fill = new View(this);
        fill.setBackground(Ui.rounded(3, Ui.RED, 0));
        rest = new View(this);
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, 0f));
        track.addView(rest, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, Ui.px(6));
        tl.topMargin = Ui.px(18);
        bottom.addView(track, tl);
        root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        menu = new PlayerMenu(this, root);   // added last: drawn over the controls
        setContentView(root);
        Guide.attach(this);   // spoken guide (off unless turned on)

        ArrayList<String> opts = new ArrayList<>();
        opts.add("--network-caching=4000");
        opts.add("--http-reconnect");
        opts.add("--audio-time-stretch");
        opts.add("--sub-text-scale=130");
        vlc = new LibVLC(this, opts);
        mp = new MediaPlayer(vlc);
        mp.attachViews(video, null, true, false);
        mp.setEventListener(this::onEvent);

        Media m = new Media(vlc, Uri.parse(url));
        m.setHWDecoderEnabled(true, false);   // donanım çözücü varsa o, yoksa FFmpeg yazılım çözücü
        Map<String, String> headers = CastService.asMap(in.getSerializableExtra("headers"));
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String k = e.getKey().toLowerCase(java.util.Locale.ROOT);
            if (k.equals("user-agent")) m.addOption(":http-user-agent=" + e.getValue());
            else if (k.equals("referer")) m.addOption(":http-referrer=" + e.getValue());
        }
        if (startMs > 0) m.addOption(":start-time=" + (startMs / 1000.0));
        addSlaves(m, in);
        mp.setMedia(m);
        m.release();
        mp.play();
        showControls();
        view().postDelayed(tick, 500);
    }

    private View view() { return getWindow().getDecorView(); }

    // ------------------------------------------------------------------ player settings (menu and phone)
    private PlayerMenu menu;
    private TextView notice;
    private boolean delayApplied, sleepWarned;
    private long sleepAt;

    private final Runnable hideNotice = () -> notice.setVisibility(View.GONE);

    @Override public void notice(String s) {
        notice.setText(s);
        if (Guide.on(this)) Guide.say(this, s, true);
        notice.setVisibility(View.VISIBLE);
        notice.removeCallbacks(hideNotice);
        notice.postDelayed(hideNotice, 10000);
    }

    @Override public Activity activity() { return this; }
    @Override public void menuClosed() { if (!isFinishing()) showControls(); }   // the bars back (they stay while paused)

    @Override public boolean can(String row) {
        switch (row) {
            case "text": case "audio": case "subdelay": case "speed": case "audiodelay": case "sleep": return true;
            default: return false;   // clear dialogue, subtitle look and size, picture shape: ExoPlayer only
        }
    }

    /** The tracks VLC lists, without its "Disable" entry (id −1). */
    private MediaPlayer.TrackDescription[] tracks(String which) {
        MediaPlayer.TrackDescription[] all = mp == null ? null : which.equals("audio") ? mp.getAudioTracks() : mp.getSpuTracks();
        if (all == null) return new MediaPlayer.TrackDescription[0];
        ArrayList<MediaPlayer.TrackDescription> out = new ArrayList<>();
        for (MediaPlayer.TrackDescription t : all) if (t.id != -1) out.add(t);
        return out.toArray(new MediaPlayer.TrackDescription[0]);
    }

    @Override public java.util.List<String> trackNames(String which, int[] at) {
        at[0] = -1;
        java.util.List<String> names = new ArrayList<>();
        if (mp == null) return names;
        int cur = which.equals("audio") ? mp.getAudioTrack() : mp.getSpuTrack();
        MediaPlayer.TrackDescription[] t = tracks(which);
        for (int i = 0; i < t.length; i++) {
            if (t[i].id == cur) at[0] = i;
            String n = t[i].name == null ? "" : t[i].name.trim();
            names.add(n.isEmpty() ? (which.equals("audio") ? L.t("Ses ", "Audio ") : L.t("Altyazı ", "Subtitles ")) + (i + 1) : n);
        }
        return names;
    }

    @Override public float speed() { return mp == null ? 1f : mp.getRate(); }
    @Override public boolean hasTextTrack() { return tracks("text").length > 0; }
    @Override public int subLookNow() { return PlayerActivity.SUB_OUTLINE; }
    @Override public double subDelaySec() { return mp == null ? 0 : mp.getSpuDelay() / 1_000_000.0; }
    @Override public long audioDelayMs() { return getSharedPreferences("player", MODE_PRIVATE).getLong("audioDelayMs", 0); }
    @Override public int sleepMinutesLeft() { return sleepAt > 0 ? (int) Math.max(1, (sleepAt - System.currentTimeMillis() + 59_999) / 60000) : 0; }

    @Override public void apply(String action, double v) {
        if (mp == null || Double.isNaN(v)) return;
        switch (action) {
            case "speed":
                if (!(v > 0) || v > 4) return;
                mp.setRate((float) v);
                notice(L.t("Hız: ", "Speed: ") + PlayerActivity.fmt(v) + "x");
                break;
            case "text": case "audio": {
                MediaPlayer.TrackDescription[] t = tracks(action);
                int i = (int) v;
                if (action.equals("text") && i < 0) { mp.setSpuTrack(-1); notice(L.t("Altyazı kapalı", "Subtitles off")); break; }
                if (i < 0 || i >= t.length) return;
                if (action.equals("text")) mp.setSpuTrack(t[i].id); else mp.setAudioTrack(t[i].id);
                java.util.List<String> names = trackNames(action, new int[1]);
                notice((action.equals("text") ? L.t("Altyazı: ", "Subtitles: ") : L.t("Ses: ", "Audio: ")) + names.get(i));
                break;
            }
            case "subdelay":
                mp.setSpuDelay(Math.round(v * 1_000_000));   // VLC shifts subtitles live, no reload
                notice(L.t("Altyazı gecikmesi: ", "Subtitle delay: ") + (v > 0 ? "+" : "") + PlayerActivity.fmt(v) + L.t(" sn", " s"));
                break;
            case "audiodelay": {
                long ms = Math.max(-3000, Math.min(3000, Math.round(v * 1000)));   // the same ±3 s as AudioDelay.MAX_MS
                getSharedPreferences("player", MODE_PRIVATE).edit().putLong("audioDelayMs", ms).apply();   // shared with the ExoPlayer screen
                mp.setAudioDelay(ms * 1000L);
                notice(ms == 0 ? L.t("Ses gecikmesi: yok", "Audio delay: off")
                        : L.t("Ses gecikmesi: ", "Audio delay: ") + (ms > 0 ? "+" : "−") + PlayerActivity.fmt(Math.abs(ms) / 1000.0) + L.t(" sn", " s"));
                break;
            }
            case "sleep": setSleep((int) v); break;
        }
    }

    private final Runnable sleepTask = () -> { sleepWarned = false; sleepAt = 0; notice(L.t("Uyku zamanlayıcı: kapatılıyor", "Sleep timer: closing")); view().postDelayed(this::finish, 2500); };
    /** A minute before the end: said and shown; the next key gives more time. */
    private final Runnable sleepWarn = () -> {
        sleepWarned = true;
        notice(L.t("Uyku zamanlayıcı: 1 dakika sonra kapanacak. Süre eklemek için bir tuşa basın", "Sleep timer: closing in 1 minute. Press any key for more time"));
    };

    private void setSleep(int minutes) {
        view().removeCallbacks(sleepTask);
        view().removeCallbacks(sleepWarn);
        sleepWarned = false;
        if (minutes <= 0) { sleepAt = 0; notice(L.t("Uyku zamanlayıcı kapalı", "Sleep timer off")); return; }
        long ms = minutes * 60_000L;
        sleepAt = System.currentTimeMillis() + ms;
        view().postDelayed(sleepTask, ms);
        view().postDelayed(sleepWarn, Math.max(0, ms - 60_000L));
        notice(L.t("Uyku zamanlayıcı: " + minutes + " dk sonra kapanacak", "Sleep timer: closes in " + minutes + " min"));
    }

    /** Ayrı ses ve altyazı dosyaları (sitenin ayrı verdiği). */
    private void addSlaves(Media m, Intent in) {
        try {
            String aj = in.getStringExtra("audioUrls");
            if (aj != null && !aj.isEmpty()) {
                JSONArray a = new JSONArray(aj);
                for (int i = 0; i < a.length(); i++)
                    if (!a.optString(i).isEmpty()) m.addSlave(new IMedia.Slave(IMedia.Slave.Type.Audio, i == 0 ? 4 : 2, a.optString(i)));
            }
            String sj = in.getStringExtra("subtitles");
            if (sj != null && !sj.isEmpty()) {
                JSONArray a = new JSONArray(sj);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null && o.optString("url").startsWith("http"))
                        m.addSlave(new IMedia.Slave(IMedia.Slave.Type.Subtitle, "tr".equals(o.optString("lang")) ? 4 : 1, o.optString("url")));
                }
            }
        } catch (Exception ignored) { }
    }

    private int askedMode;   // the display mode this player asked for, 0 when none

    /** Frame-rate matching, as the first player (FrameRate): the rate of the track VLC is showing. */
    private void matchFrameRate() {
        if (mp == null) return;
        double fps = -1;
        org.videolan.libvlc.interfaces.IMedia.VideoTrack t = mp.getCurrentVideoTrack();
        if (t != null && t.frameRateDen > 0 && t.frameRateNum > 0) fps = (double) t.frameRateNum / t.frameRateDen;
        org.videolan.libvlc.interfaces.IMedia m = fps > 0 ? null : mp.getMedia();
        if (m != null) {   // the player's track often leaves the rate empty; the media's own track list has it
            try {
                for (int i = 0; i < m.getTrackCount() && fps <= 0; i++) {
                    org.videolan.libvlc.interfaces.IMedia.Track tr = m.getTrack(i);
                    if (tr instanceof org.videolan.libvlc.interfaces.IMedia.VideoTrack) {
                        org.videolan.libvlc.interfaces.IMedia.VideoTrack v = (org.videolan.libvlc.interfaces.IMedia.VideoTrack) tr;
                        if (v.frameRateDen > 0 && v.frameRateNum > 0) fps = (double) v.frameRateNum / v.frameRateDen;
                    }
                }
            } finally { m.release(); }
        }
        if (fps <= 0 && fpsTries++ < 5) {   // VLC fills the rate in a moment after the picture is up
            spinner.postDelayed(this::matchFrameRate, 800);
            return;
        }
        if (t != null) android.util.Log.i("ZaplaFps", "vlc track " + t.width + "x" + t.height + " rate " + t.frameRateNum + "/" + t.frameRateDen);
        askedMode = FrameRate.apply(this, fps, askedMode, "vlc");
    }

    private int fpsTries;

    private void onEvent(MediaPlayer.Event e) {
        switch (e.type) {
            case MediaPlayer.Event.Paused:
            case MediaPlayer.Event.Stopped:
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);   // paused: the TV may sleep
                break;
            case MediaPlayer.Event.Vout:   // the picture is up: the video track and its frame rate are known
                fpsTries = 0;
                matchFrameRate();
                break;
            case MediaPlayer.Event.Playing:
                if (!delayApplied && mp != null) { delayApplied = true; long ms = audioDelayMs(); if (ms != 0) mp.setAudioDelay(ms * 1000L); }   // the device's lip-sync setting
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                spinner.setVisibility(View.GONE);
                message.setVisibility(View.GONE);
                break;
            case MediaPlayer.Event.Buffering:
                spinner.setVisibility(e.getBuffering() < 100f ? View.VISIBLE : View.GONE);
                break;
            case MediaPlayer.Event.LengthChanged:
                maybeResume();
                break;
            case MediaPlayer.Event.EndReached:
                // VLC "ends" a file it could not read at all; that is a failure, not the end of a film
                if (mp != null && mp.getLength() <= 0 && mp.getTime() <= 0) { failed(); break; }
                ended = true;
                saveHistory();
                finish();
                break;
            case MediaPlayer.Event.EncounteredError:
                failed();
                break;
        }
    }

    /** VLC gives no reason; the first player's does. Both failed, so a format problem stays one. */
    private void failed() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        spinner.setVisibility(View.GONE);
        Why.Kind k = whyCode > 0 ? Why.classify(whyCode, 0, host) : Why.Kind.BROKEN;
        if (k == Why.Kind.OTHER) k = Why.Kind.BROKEN;
        whyTitle = Why.title(k); whyAdvice = Why.advice(k);
        vlcError = "VLC · " + (whyCode > 0 ? androidx.media3.common.PlaybackException.getErrorCodeName(whyCode) : "EncounteredError");
        message.setText(PlayerActivity.whyText(k, vlcError));
        message.setVisibility(View.VISIBLE);
        showControls();
    }

    /** Daha önce yarım bırakıldıysa kaldığı yerin 10 sn öncesinden devam (süre bilinince). */
    private void maybeResume() {
        if (resumeChecked || mp == null) return;
        long len = mp.getLength();
        if (len <= 0) return;
        resumeChecked = true;
        long saved = History.positionFor(this, historyKey, len);
        if (saved > 0) mp.setTime(Math.max(0, saved - 10_000));
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (mp == null) return;
            long t = mp.getTime(), len = mp.getLength();
            float frac = len > 0 ? Math.max(0f, Math.min(1f, t / (float) len)) : 0f;
            ((LinearLayout.LayoutParams) fill.getLayoutParams()).weight = frac;
            ((LinearLayout.LayoutParams) rest.getLayoutParams()).weight = 1f - frac;
            fill.requestLayout();
            time.setText(clock(t) + (len > 0 ? "  /  " + clock(len) : ""));
            state.setText(mp.isPlaying() ? L.t("▶  Oynatılıyor", "▶  Playing") : L.t("❚❚  Duraklatıldı", "❚❚  Paused"));
            view().postDelayed(this, 500);
        }
    };

    private static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private final Runnable hide = () -> {
        if (mp != null && mp.isPlaying()) {
            top.animate().alpha(0f).setDuration(250).start();
            bottom.animate().alpha(0f).setDuration(250).start();
        }
    };

    private void showControls() {
        if (menu != null && menu.shown()) return;
        top.animate().alpha(1f).setDuration(200).start();
        bottom.animate().alpha(1f).setDuration(200).start();
        view().removeCallbacks(hide);
        view().postDelayed(hide, HIDE_MS);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (sleepWarned && k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN && k != KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (e.getAction() == KeyEvent.ACTION_UP) setSleep(PlayerActivity.SLEEP_MORE_MIN);   // the key only gives more time
            return true;
        }
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(e);
        if (menu != null && menu.shown() && menu.key(e)) return true;   // the settings menu has the remote while open
        if (menu != null && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) && menu.justClosed()) return true;
        // Menu (or settings / captions key), or Up: the player's settings menu, as on the ExoPlayer screen
        if (menu != null && mp != null && vlcError.isEmpty() && (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_SETTINGS || k == KeyEvent.KEYCODE_CAPTIONS || k == KeyEvent.KEYCODE_DPAD_UP)) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                view().removeCallbacks(hide);
                top.animate().alpha(0f).setDuration(150).start();   // the menu alone, as on the ExoPlayer screen
                bottom.animate().alpha(0f).setDuration(150).start();
                menu.open();
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) finish();
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN || mp == null) return true;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_SPACE:
                if (mp.isPlaying()) mp.pause(); else mp.play();
                break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: mp.play(); break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: mp.pause(); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                mp.setTime(Math.min(Math.max(0, mp.getLength() - 1000), mp.getTime() + 10_000)); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MEDIA_REWIND:
                mp.setTime(Math.max(0, mp.getTime() - 10_000)); break;
            default: break;
        }
        showControls();
        return true;
    }

    private void saveHistory() {
        if (mp == null || historyExtras == null) return;
        long len = mp.getLength(), t = ended ? len : mp.getTime();
        if (t > 0) History.save(this, historyKey, titleText, t, Math.max(0, len), historyExtras);
    }

    @Override protected void onStart() { super.onStart(); CastService.visibleScreens++; }

    @Override
    protected void onStop() {
        super.onStop();
        if (menu != null) menu.dropPending();
        view().removeCallbacks(sleepTask);
        view().removeCallbacks(sleepWarn);
        CastService.visibleScreens = Math.max(0, CastService.visibleScreens - 1);
        saveHistory();
        askedMode = FrameRate.drop(this, askedMode);   // the TV goes back to its own mode
        release();
        if (!isFinishing()) finishAndRemoveTask();
        CastService.idle(this);
    }

    @Override
    protected void onDestroy() {
        if (current == this) current = null;
        release();
        super.onDestroy();
    }

    private void release() {
        view().removeCallbacks(tick);
        view().removeCallbacks(hide);
        if (mp != null) {
            try { mp.stop(); mp.detachViews(); mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
        if (vlc != null) {
            try { vlc.release(); } catch (Exception ignored) { }
            vlc = null;
        }
    }
}
