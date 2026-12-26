package com.zapla.tv;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The player's own settings, on the TV: subtitles, audio track, subtitle size, speed, clear dialogue, audio delay,
 * sleep timer and picture shape. Before, these came only from the phone, so someone with just the remote could not
 * reach them. Up/Down: row · Left/Right (or OK): change · Back or Menu: close. It never closes by itself (no time
 * limit), each row says its name and value, and each change is shown and spoken by the player's own notice.
 */
final class PlayerMenu {
    static final double[] SPEEDS = {0.5, 0.75, 1, 1.25, 1.5, 2};
    static final float[] SUB_SIZES = {0.045f, 0.058f, 0.075f, 0.095f};
    static final int[] SLEEP_MIN = {0, 15, 30, 45, 60, 90, 120};
    static final double[] SUB_DELAYS = {-5, -3, -2, -1, -0.5, 0, 0.5, 1, 2, 3, 5};
    static final double[] DELAYS = {-1, -0.8, -0.6, -0.4, -0.3, -0.2, -0.1, 0, 0.1, 0.2, 0.3, 0.4, 0.6, 0.8, 1};

    /** One row: its name, its choices and which is current. */
    private static final class Row {
        final String id, name;
        final List<String> choices;
        int at;
        TextView view;
        Row(String id, String name, List<String> choices, int at) { this.id = id; this.name = name; this.choices = choices; this.at = Math.max(0, Math.min(choices.size() - 1, at)); }
        String said() { return name + ": " + choices.get(at); }
    }

    /** What the menu needs from a player: ExoPlayer's (PlayerActivity) or VLC's (VlcActivity). */
    interface Host {
        android.app.Activity activity();
        /** Names of the audio or subtitle tracks; {@code at[0]}: the one playing (−1 none). */
        List<String> trackNames(String which, int[] at);
        float speed();
        int sleepMinutesLeft();
        void notice(String s);
        boolean hasTextTrack();
        int subLookNow();
        double subDelaySec();
        long audioDelayMs();
        /** Whether this player has the row (VLC has no clear dialogue, subtitle look or size, picture shape). */
        boolean can(String row);
        /** One change, as the phone's /control would send it ("text" −1: off). */
        void apply(String action, double value);
        /** The menu went away (Back, either way it came). */
        default void menuClosed() { }
    }

    private final Host a;
    private final android.app.Activity c;
    private final LinearLayout panel;
    private final List<Row> rows = new ArrayList<>();
    /** Android 13+: the system's Back runs even when the key was used, and would close the player; while the menu is open
     *  this callback takes it instead and closes only the menu. */
    private Object backCallback;
    private long closedAt;
    /** Values of the sleep row as built for this opening (−1: the timer already running, left as it is). */
    private int[] sleepValues = SLEEP_MIN;

    PlayerMenu(Host a, FrameLayout root) {
        this.a = a;
        this.c = a.activity();
        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.rounded(22, 0xF2121519, 0x33FFFFFF));
        panel.setPadding(Ui.px(16), Ui.px(22), Ui.px(16), Ui.px(18));
        panel.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.px(620), -2, Gravity.END | Gravity.CENTER_VERTICAL);
        lp.setMargins(0, 0, Ui.px(64), 0);
        root.addView(panel, lp);
    }

    boolean shown() { return panel.getVisibility() == View.VISIBLE; }

    /** The delay auto sync found: the delay row shows it as it is (+3,4 s), not the nearest step. */
    void delayFound(double sec) {
        for (Row r : rows) if (r.id.equals("subdelay") && r.view != null) {
            r.at = nearest(SUB_DELAYS, sec);
            String v = (sec > 0 ? "+" : sec < 0 ? "−" : "") + PlayerActivity.fmt(Math.abs(sec)) + L.t(" sn", " s");
            r.view.setText(r.name + "   ‹ " + v + " ›");
            r.view.setContentDescription(r.name + ": " + v);
        }
    }

    /** Nearest index of {@code v} in {@code list} (the menu opens on the value in use). */
    static int nearest(double[] list, double v) {
        int best = 0;
        for (int i = 1; i < list.length; i++) if (Math.abs(list[i] - v) < Math.abs(list[best] - v)) best = i;
        return best;
    }

    /** Next index, wrapping, for a step of +1 or −1. */
    static int step(int at, int size, int dir) { return ((at + dir) % size + size) % size; }

    void open() {
        rows.clear();
        panel.removeAllViews();
        SharedPreferences sp = c.getSharedPreferences("player", android.content.Context.MODE_PRIVATE);
        TextView title = Ui.text(c, Ui.sans700, 26, Ui.INK);
        title.setText(L.t("Oynatıcı ayarları", "Player settings"));
        title.setPadding(Ui.px(20), 0, Ui.px(20), Ui.px(6));
        panel.addView(title);
        TextView hint = Ui.text(c, Ui.sans500, 17, Ui.INK_DIM);
        hint.setText(L.t("Yukarı/Aşağı: seç · Sol/Sağ: değiştir · Geri: kapat", "Up/Down: choose · Left/Right: change · Back: close"));
        hint.setPadding(Ui.px(20), 0, Ui.px(20), Ui.px(14));
        panel.addView(hint);

        List<String> subs = new ArrayList<>();
        subs.add(L.t("Kapalı", "Off"));
        int[] subAt = {0};
        subs.addAll(a.trackNames("text", subAt));
        if (subs.size() > 1) add(new Row("text", L.t("Altyazı", "Subtitles"), subs, subAt[0] + 1));
        int[] audAt = {0};
        List<String> auds = a.trackNames("audio", audAt);
        if (auds.size() > 1) add(new Row("audio", L.t("Ses dili", "Audio"), auds, audAt[0]));
        if (a.hasTextTrack()) {
            // looks in the order of PlayerActivity.SUB_BOX, SUB_OUTLINE, SUB_YELLOW; yellow helps low vision most
            add(new Row("sublook", L.t("Altyazı görünümü", "Subtitle look"),
                    list(L.t("Koyu kutulu", "Dark box"), L.t("Beyaz kenarlıklı", "White outline"), L.t("Sarı kenarlıklı", "Yellow outline")), a.subLookNow()));
            List<String> sd = new ArrayList<>();
            for (double d : SUB_DELAYS) sd.add(d == 0 ? L.t("Yok", "None") : (d > 0 ? "+" : "−") + PlayerActivity.fmt(Math.abs(d)) + L.t(" sn", " s"));
            add(new Row("subdelay", L.t("Altyazı gecikmesi", "Subtitle delay"), sd, nearest(SUB_DELAYS, a.subDelaySec())));
            // the delay found from the sound: for a deaf viewer who would otherwise guess it step by step
            if (a.can("autosync")) add(new Row("autosync", L.t("Altyazıyı sese eşitle", "Sync subtitles to speech"), list(L.t("OK: başlat", "OK: start")), 0));
            // read the subtitles aloud: for a viewer who cannot see or read them (a foreign film for a blind viewer)
            add(new Row("spokensubs", L.t("Altyazıyı seslendir", "Read subtitles aloud"), list(L.t("Kapalı", "Off"), L.t("Açık", "On")), SpokenSubs.on(c) ? 1 : 0));
        }
        add(new Row("subsize", L.t("Altyazı boyutu", "Subtitle size"),
                list(L.t("Küçük", "Small"), L.t("Normal", "Normal"), L.t("Büyük", "Large"), L.t("Çok büyük", "Very large")),
                nearestF(SUB_SIZES, sp.getFloat("subSize", 0.058f))));
        List<String> sp2 = new ArrayList<>();
        for (double s : SPEEDS) sp2.add(PlayerActivity.fmt(s) + "x");
        add(new Row("speed", L.t("Hız", "Speed"), sp2, nearest(SPEEDS, a.speed())));
        add(new Row("clearvoice", L.t("Net diyalog", "Clear dialogue"), list(L.t("Kapalı", "Off"), L.t("Açık", "On")), ClearVoice.on(c) ? 1 : 0));
        // mono: the whole sound in each ear, for a viewer who hears with one ear
        add(new Row("mono", L.t("Mono ses", "Mono sound"), list(L.t("Kapalı", "Off"), L.t("Açık", "On")), MonoMix.on(c) ? 1 : 0));
        List<String> dl = new ArrayList<>();
        for (double d : DELAYS) dl.add(d == 0 ? L.t("Yok", "None") : (d > 0 ? "+" : "−") + PlayerActivity.fmt(Math.abs(d)) + L.t(" sn", " s"));
        add(new Row("audiodelay", L.t("Ses gecikmesi", "Audio delay"), dl, nearest(DELAYS, a.audioDelayMs() / 1000.0)));
        int left = a.sleepMinutesLeft();
        sleepValues = sleepChoices(left);
        List<String> sl = new ArrayList<>();
        for (int m : sleepValues) sl.add(m == 0 ? L.t("Kapalı", "Off") : m < 0 ? L.t(left + " dk kaldı", left + " min left") : m + L.t(" dk", " min"));
        add(new Row("sleep", L.t("Uyku zamanlayıcı", "Sleep timer"), sl, left > 0 ? 1 : 0));
        add(new Row("aspect", L.t("Görüntü", "Picture"), list(L.t("Sığdır", "Fit"), L.t("Yakınlaştır", "Zoom"), L.t("Ekrana yay", "Stretch")), sp.getInt("aspect", 0)));

        panel.setVisibility(View.VISIBLE);
        if (android.os.Build.VERSION.SDK_INT >= 33 && backCallback == null) {
            // the key and this callback can both come for one Back press, in either order: the first closes, the other
            // finds the menu closed and does nothing. Without android:enableOnBackInvokedCallback (API 33–35) only the key comes
            android.window.OnBackInvokedCallback cb = () -> { if (shown()) close(); };
            c.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb);
            backCallback = cb;
        }
        rows.get(0).view.requestFocus();
        android.util.Log.i("ZaplaMenu", "open: " + rows.size() + " rows");
        if (Guide.on(c)) Guide.say(c, L.t("Oynatıcı ayarları. ", "Player settings. ") + rows.get(0).said(), true);
    }

    /** True for a moment after the menu closed: the rest of the same Back press is not the player's. */
    boolean justClosed() { return android.os.SystemClock.uptimeMillis() - closedAt < 600; }

    void close() {
        if (!shown()) return;
        closedAt = android.os.SystemClock.uptimeMillis();
        // the callback stays a moment longer, so a Back callback that comes after the key still lands here, not on the player
        panel.postDelayed(() -> {
            // not if the menu was opened (and maybe closed) again meanwhile: that closing has its own delay
            if (shown() || android.os.SystemClock.uptimeMillis() - closedAt < 650 || android.os.Build.VERSION.SDK_INT < 33 || backCallback == null) return;
            c.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
        }, 700);
        panel.setVisibility(View.GONE);
        panel.removeAllViews();
        rows.clear();
        a.menuClosed();
        android.util.Log.i("ZaplaMenu", "closed");
    }

    /** The sleep row's values: Off, then (when a timer runs) "N min left" as −1, then the fixed lengths. */
    static int[] sleepChoices(int minutesLeft) {
        if (minutesLeft <= 0) return SLEEP_MIN;
        int[] v = new int[SLEEP_MIN.length + 1];
        v[0] = 0;
        v[1] = -1;
        System.arraycopy(SLEEP_MIN, 1, v, 2, SLEEP_MIN.length - 1);
        return v;
    }

    private static List<String> list(String... s) { List<String> l = new ArrayList<>(); for (String x : s) l.add(x); return l; }

    private static int nearestF(float[] list, float v) {
        double[] d = new double[list.length];
        for (int i = 0; i < d.length; i++) d[i] = list[i];
        return nearest(d, v);
    }

    private void add(Row r) {
        if (!a.can(r.id)) return;
        TextView t = Ui.text(c, Ui.sans600, 22, Ui.INK);
        t.setFocusable(true);
        t.setPadding(Ui.px(20), Ui.px(14), Ui.px(20), Ui.px(14));
        t.setBackground(null);
        // the spoken guide reads the focused row by itself (its content description), so nothing is said here
        t.setOnFocusChangeListener((v, f) -> v.setBackground(f ? Ui.rounded(14, 0x33FFFFFF, 0xCCFFFFFF) : null));
        r.view = t;
        show(r);
        rows.add(r);
        panel.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void show(Row r) {
        r.view.setText(r.name + "   ‹ " + r.choices.get(r.at) + " ›");
        r.view.setContentDescription(r.id.equals("autosync") ? r.name + L.t(". Başlatmak için OK", ". OK to start")
                : r.said() + L.t(". Sol ve sağ ile değiştir", ". Left and right to change"));
    }

    /** The remote while the menu is open; true when the key was used. Volume keys pass through. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) return false;
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE || k == KeyEvent.KEYCODE_MENU
                || k == KeyEvent.KEYCODE_SETTINGS || k == KeyEvent.KEYCODE_CAPTIONS) {
            if (e.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
            int i = focused();
            int n = i < 0 ? 0 : Math.max(0, Math.min(rows.size() - 1, i + (k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1)));
            rows.get(n).view.requestFocus();
            return true;
        }
        int dir = k == KeyEvent.KEYCODE_DPAD_LEFT ? -1
                : (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) ? 1 : 0;
        if (dir != 0) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) change(focused(), dir);
            return true;
        }
        return true;   // nothing else reaches the video while the menu is open
    }

    private int focused() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).view.isFocused()) return i;
        return -1;
    }

    /** A subtitle delay reloads the stream, so it is applied once the user stops pressing, not on every step. */
    private double pendingSubDelay;
    private final Runnable applySubDelay = () -> { if (!PlayerMenu.this.c.isFinishing()) PlayerMenu.this.a.apply("subdelay", pendingSubDelay); };   // this menu's own player

    /** A new video: a delay chosen for the old one is not applied to it. */
    void dropPending() { panel.removeCallbacks(applySubDelay); }

    private void change(int i, int dir) {
        if (i < 0) return;
        Row r = rows.get(i);
        r.at = step(r.at, r.choices.size(), dir);
        show(r);
        android.util.Log.i("ZaplaMenu", r.id + " -> " + r.choices.get(r.at));
        switch (r.id) {
            case "text": a.apply("text", r.at - 1); break;   // 0 is Off
            case "audio": a.apply("audio", r.at); break;
            case "sublook": a.apply("sublook", r.at); break;
            case "subdelay":
                pendingSubDelay = SUB_DELAYS[r.at];
                panel.removeCallbacks(applySubDelay);
                panel.postDelayed(applySubDelay, 1200);
                a.notice(r.said());
                break;
            case "subsize": a.apply("subsize", SUB_SIZES[r.at]); a.notice(r.said()); break;   // said with its value
            case "speed": a.apply("speed", SPEEDS[r.at]); break;
            case "clearvoice": a.apply("clearvoice", r.at); break;
            case "spokensubs": a.apply("spokensubs", r.at); break;
            case "mono": a.apply("mono", r.at); break;
            case "autosync": if (dir > 0) a.apply("autosync", 1); break;   // OK or Right starts it, Left does nothing
            case "audiodelay": a.apply("audiodelay", DELAYS[r.at]); break;
            case "sleep":
                if (sleepValues[r.at] < 0) a.notice(r.said());   // the running timer, left as it is
                else a.apply("sleep", sleepValues[r.at]);
                break;
            case "aspect": a.apply("aspect", r.at); break;
        }
    }
}
