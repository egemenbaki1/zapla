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
public class VlcActivity extends Activity {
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
            }
            o.put("error", a != null ? vlcError : "");
            if (a != null && !vlcError.isEmpty()) o.put("why", whyTitle).put("whyAdvice", whyAdvice);
        } catch (Exception ignored) { }
        return o;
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
        top.animate().alpha(1f).setDuration(200).start();
        bottom.animate().alpha(1f).setDuration(200).start();
        view().removeCallbacks(hide);
        view().postDelayed(hide, HIDE_MS);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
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
