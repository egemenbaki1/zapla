package com.zapla.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.zapla.app.Hifi.*;

/**
 * Zapla's home: the remote for the TV and the player. Three tabs: Remote, Play, Settings.
 * The now-playing strip sits in the same place on every tab.
 */
public class HubActivity extends Activity implements Tv.Listener {
    private static final int REQ_APKS = 42, REQ_THEME = 43;
    private static final int TABS = 3;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Tv tv;
    private boolean resumed;
    private int tab;

    private LinearLayout root;
    private FrameLayout body;
    private final View[] pages = new View[TABS];
    private final LinearLayout[] navCells = new LinearLayout[TABS];
    private TextView deviceName, deviceSub;
    private View deviceLamp;

    // now playing
    private LinearLayout nowStrip;
    private TextView nowTitle, nowTime;
    private ImageView nowIcon;
    private Scale nowSeek;
    private boolean nowPlaying;

    @Override
    protected void attachBaseContext(Context base) {
        Context c = Lang.wrap(base);
        L.ctx = c;
        super.attachBaseContext(c);
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Hifi.init(this);
        // the hub follows the device language and offers the choice in Settings, so the browser's
        // first-launch language sheet must not pop up later
        if (!Lang.chosen(this)) Lang.markChosen(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(NAV);
        tv = new Tv(this, this);
        tab = saved != null ? saved.getInt("tab", 0) : Math.max(0, Math.min(TABS - 1, getIntent().getIntExtra("tab", 0)));
        handleLink(getIntent());

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int top = in.getSystemWindowInsetTop(), bottom = in.getSystemWindowInsetBottom();
            v.setPadding(0, top, 0, 0);
            navBar.setPadding(0, 0, 0, bottom);
            return in.consumeSystemWindowInsets();
        });

        root.addView(header());
        root.addView(nowStrip());
        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(nav());
        setContentView(root);
        show(tab);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (handleLink(i)) { refreshHeader(); reloadTab(); }
    }

    /** Another screen (the notification, the browser) asked for a tab. */
    private boolean handleLink(Intent i) {
        if (i == null || !i.hasExtra("tab") || body == null) return false;
        show(Math.max(0, Math.min(TABS - 1, i.getIntExtra("tab", 0))));
        return true;
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("tab", tab); }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        tv.start();
        refreshHeader();
        pollNow.run();
        reloadTab();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        tv.stop();
        ui.removeCallbacksAndMessages(null);
    }

    // ================================================================== frame
    private View header() {
        // device name on the left, the connection lamp on the right
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(20), dp(18), dp(20), dp(16));
        deviceName = text(this, "Zapla", 22, INK, 600);
        deviceName.setSingleLine(true);
        deviceName.setEllipsize(TextUtils.TruncateAt.END);
        h.addView(deviceName, new LinearLayout.LayoutParams(0, -2, 1f));
        deviceLamp = lamp(this, TICK);
        h.addView(deviceLamp);
        deviceSub = text(this, "", 13, INK2, 500);
        deviceSub.setPadding(dp(8), 0, 0, 0);
        h.addView(deviceSub);
        return h;
    }

    private void refreshHeader() {
        String name = tv.name != null ? tv.name : t("Televizyon", "Television");
        deviceName.setText(name);
        if (!tv.connected()) { setLampRing(deviceLamp); deviceSub.setText(t("Aranıyor", "Looking")); return; }
        if (!paired) { setLamp(deviceLamp, ORANGE); deviceSub.setText(t("Eşleştirin", "Pair")); return; }
        setLamp(deviceLamp, GREEN);
        deviceSub.setText(t("Bağlı", "Connected"));
    }

    private View nowStrip() {
        nowStrip = new LinearLayout(this);
        nowStrip.setOrientation(LinearLayout.VERTICAL);
        nowStrip.setBackground(round(PANEL, 14));
        nowStrip.setPadding(dp(16), dp(12), dp(10), dp(6));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        nowTitle = text(this, "", 15, INK, 600);
        nowTitle.setSingleLine(true);
        nowTitle.setEllipsize(TextUtils.TruncateAt.END);
        nowTime = text(this, "", 12, INK2, 400);
        nowTime.setPadding(0, dp(5), 0, 0);
        words.addView(nowTitle);
        words.addView(nowTime);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        FrameLayout play = new FrameLayout(this);
        nowPlay = play;
        play.setBackground(round(ORANGE, 24));
        nowIcon = icon(this, R.drawable.i_pause, ON_ORANGE, 22);
        play.addView(nowIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        play.setContentDescription(t("Oynat / duraklat", "Play / pause"));
        play.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); control("toggle", 0); });
        top.addView(play, new LinearLayout.LayoutParams(dp(48), dp(48)));
        nowStrip.addView(top);
        nowSeek = new Scale(this, 0, 100, 0);
        nowSeek.setContentDescription(t("Konum", "Position"));
        nowSeek.spoken = v -> time(v) + " / " + time(nowSeek.max);
        nowSeek.onChange((v, released) -> {
            nowTime.setText(time(v) + " / " + time(nowSeek.max));
            if (released) control("seek", v);
        });
        nowStrip.addView(nowSeek, new LinearLayout.LayoutParams(-1, dp(40)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), 0, dp(16), dp(8));
        nowStrip.setLayoutParams(lp);
        idleNow();
        return nowStrip;
    }

    private FrameLayout nowPlay;
    private int lookTicks;

    /** Players send the page title, or the bare address for a direct file: "flower.mp4" reads as "flower". */
    private static String cleanTitle(String s) {
        if (s == null || s.trim().isEmpty()) return t("Video", "Video");
        s = s.trim();
        if (!s.contains(" ") && (s.startsWith("http") || s.contains("/"))) {
            String last = s.replaceAll("[?#].*$", "").replaceAll("/+$", "");
            last = last.substring(last.lastIndexOf('/') + 1);
            try { last = java.net.URLDecoder.decode(last, "UTF-8"); } catch (Exception ignored) { }
            last = last.replaceAll("\\.(mp4|m4v|mkv|webm|mov|m3u8|mpd|ts)$", "").replace('_', ' ').replace('-', ' ').trim();
            if (!last.isEmpty()) return last;
        }
        return s;
    }

    /** Nothing playing: the strip stays in place, quiet, with bare ticks and no needle. */
    private void idleNow() {
        nowTitle.setText(t("TV'de bir şey oynamıyor", "Nothing playing on the TV"));
        nowTitle.setTextColor(INK2);
        nowTime.setText(tv.connected() ? t("Oynat sekmesinden bir bağlantı gönderin", "Send a link from the Play tab") : t("Oynatıcı bulunamadı", "Player not found"));
        nowPlay.setBackground(round(PANEL_DOWN, 24));
        nowIcon.setImageResource(R.drawable.i_play);
        tintIcon(nowIcon, INK2);
        nowPlay.setEnabled(false);
        nowSeek.setIdle(true);
        nowSeek.setInput(false);
    }

    private final Runnable pollNow = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (!resumed) return;
            if (!tv.connected()) {
                idleNow();
                // the player may come back (restarted service): look again every ~15 s, quietly
                if (tv.lastHost() != null && ++lookTicks % 10 == 0) tv.setManual(tv.lastHost(), true);
            }
            else tv.status((s, e) -> {
                if (e == null && !paired) { paired = true; refreshHeader(); }
                boolean active = e == null && s != null && s.optBoolean("active");
                if (!active) idleNow();
                if (active) {
                    nowTitle.setText(cleanTitle(s.optString("title", "")));
                    nowTitle.setTextColor(INK);
                    nowPlay.setBackground(round(ORANGE, 24));
                    nowPlay.setEnabled(true);
                    nowSeek.setIdle(false);
                    nowSeek.setInput(true);
                    double dur = s.optDouble("duration", 0), pos = s.optDouble("position", 0);
                    // a finished video still reports playing (play-when-ready): show it as stopped
                    nowPlaying = s.optBoolean("playing") && !(dur > 0 && pos >= dur - 0.5);
                    nowIcon.setImageResource(nowPlaying ? R.drawable.i_pause : R.drawable.i_play);
                    tintIcon(nowIcon, ON_ORANGE);
                    if (!nowSeek.dragging()) {
                        nowSeek.setRange(0, (int) Math.max(1, dur));
                        nowSeek.set((int) pos);
                        String state = s.optBoolean("buffering") ? t("yükleniyor", "loading") : nowPlaying ? "" : t("duraklatıldı", "paused");
                        nowTime.setText(time(pos) + " / " + time(dur) + (state.isEmpty() ? "" : "   " + state));
                    }
                }
            });
            ui.postDelayed(this, 1500);
        }
    };

    private View nav() {
        navBar = new LinearLayout(this);
        navBar.setBackgroundColor(NAV);
        String[] labels = {t("Kumanda", "Remote"), t("Oynat", "Play"), t("Ayarlar", "Settings")};
        int[] icons = {R.drawable.i_remote, R.drawable.i_cast, R.drawable.i_settings};
        for (int i = 0; i < TABS; i++) {
            final int k = i;
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER);
            c.setPadding(0, dp(10), 0, dp(10));
            c.addView(icon(this, icons[i], INK2, 24));
            TextView l = text(this, labels[i], 12, INK2, 500);
            l.setPadding(0, dp(5), 0, 0);
            l.setGravity(Gravity.CENTER);
            l.setSingleLine(true);
            c.addView(l, new LinearLayout.LayoutParams(-1, -2));
            c.setContentDescription(labels[i]);
            c.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); show(k); });
            navCells[i] = c;
            navBar.addView(c, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(rule(this));
        wrap.addView(navBar);
        return wrap;
    }

    private LinearLayout navBar;

    private void show(int k) {
        tab = k;
        for (int i = 0; i < TABS; i++) {
            int c = i == k ? ORANGE : INK2;
            tintIcon((ImageView) navCells[i].getChildAt(0), c);
            ((TextView) navCells[i].getChildAt(1)).setTextColor(i == k ? INK : INK2);
            tintIcon((ImageView) navCells[i].getChildAt(0), c);
        }
        if (pages[k] == null) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(20), 0, dp(20), dp(32));
            switch (k) {
                case 0: buildRemote(col); break;
                case 1: buildPlay(col); break;
                default: buildSettings(col); break;
            }
            ScrollView sv = new ScrollView(this);
            sv.setFillViewport(true);
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(col);
            pages[k] = sv;
            body.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        }
        for (int i = 0; i < TABS; i++) if (pages[i] != null) pages[i].setVisibility(i == k ? View.VISIBLE : View.GONE);
        reloadTab();
    }

    private void reloadTab() {
        if (body == null) return;
        if (tab == 1) loadTracks();
        else if (tab == 2) loadSettings();
    }

    // ================================================================== helpers
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void fail(Exception e) {
        toast(e instanceof Tv.PairingRequired ? t("Önce TV'yi eşleştirin (Ayarlar)", "Pair the TV first (Settings)") : t("TV'ye ulaşılamadı", "Could not reach the TV"));
    }

    private long lastKeyWarning;

    /** One remote key; Zapla TV turns it into a key press on the TV. */
    private void key(String name) {
        RemoteLink link = RemoteLink.get(this);
        if (link.paired() && RemoteLink.code(name) >= 0) {   // straight to the TV's own remote service
            link.key(name, (ok, err) -> {
                if (!ok && System.currentTimeMillis() - lastKeyWarning > 4000) {
                    lastKeyWarning = System.currentTimeMillis();
                    ui.post(() -> toast(t("TV'nin kumanda servisine ulaşılamadı", "Could not reach the TV's remote service")));
                }
            });
            return;
        }
        if (!tv.connected()) {
            if (System.currentTimeMillis() - lastKeyWarning > 3000) { lastKeyWarning = System.currentTimeMillis(); toast(t("Zapla TV bulunamadı", "Zapla TV not found")); }
            return;
        }
        try {
            tv.post("/key", new JSONObject().put("key", name), (r, e) -> {
                if (e != null && System.currentTimeMillis() - lastKeyWarning > 3000) { lastKeyWarning = System.currentTimeMillis(); fail(e); }
                else if (r != null && "noadb".equals(r.optString("error")) && System.currentTimeMillis() - lastKeyWarning > 5000) {
                    lastKeyWarning = System.currentTimeMillis();   // a Play build of Zapla TV: keys go through the TV's own remote service
                    toast(t("Ayarlar › Kumanda'dan kumandayı eşleştirin", "Pair the remote in Settings › Remote"));
                }
                else if (r != null && !r.optString("error").isEmpty() && System.currentTimeMillis() - lastKeyWarning > 5000) {
                    lastKeyWarning = System.currentTimeMillis();
                    toast(t("TV'de hata ayıklama iznini onaylayın", "Accept the debugging prompt on the TV"));
                }
            });
        } catch (Exception ignored) { }
    }

    private void confirm(String q, Runnable yes) {
        new AlertDialog.Builder(this, R.style.ZaplaDialog)
                .setMessage(q).setPositiveButton(t("Evet", "Yes"), (d, w) -> yes.run()).setNegativeButton(t("Vazgeç", "Cancel"), null).show();
    }

    private static LinearLayout.LayoutParams fill() { return new LinearLayout.LayoutParams(-1, -2); }

    private View gap(int h) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h))); return v; }

    /** Label on the left, a tabular value on the right. */
    private LinearLayout valueRow(String label, TextView value) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(12), 0, 0);
        r.addView(text(this, label, 15, INK, 500), new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(value);
        return r;
    }

    /**
     * A key sent on touch-down and repeated while held, which a screen reader can press too: TalkBack's double tap is
     * a click, not a touch, and these keys had no click, so with TalkBack the arrows, OK and volume did nothing.
     */
    private void holdKey(View k, String key) {
        k.setOnTouchListener(repeat(key));
        k.setClickable(true);
        k.setFocusable(true);
        k.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View host, int action, android.os.Bundle args) {
                if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) { key(key); return true; }
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    /** Key that repeats while held (arrows, volume, delete). */
    private View.OnTouchListener repeat(String key) {
        return new View.OnTouchListener() {
            final Runnable again = new Runnable() {
                @Override public void run() { key(key); ui.postDelayed(this, 110); }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        key(key);
                        ui.postDelayed(again, 420);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        ui.removeCallbacks(again);
                        if (e.getActionMasked() == MotionEvent.ACTION_UP) v.performClick();
                        return true;
                }
                return false;
            }
        };
    }

    private LinearLayout held(int icon, String label, String key) {
        LinearLayout k = Hifi.key(this, icon, label, false, null);
        k.setContentDescription(label != null ? label : key);
        holdKey(k, key);
        return k;
    }

    private LinearLayout tvKey(int icon, String label, String key) {
        LinearLayout k = Hifi.key(this, icon, null, false, v -> key(key));
        k.setContentDescription(label);
        return k;
    }

    // ================================================================== 0) REMOTE
    private LinearLayout kbPanel;

    private void buildRemote(LinearLayout col) {
        col.addView(new Dial(this), new LinearLayout.LayoutParams(-1, -2));

        LinearLayout keys = row(this,
                tvKey(R.drawable.i_back, t("Geri", "Back"), "back"),
                tvKey(R.drawable.i_home, t("Ana ekran", "Home"), "home"),
                tvKey(R.drawable.i_menu, t("Menü", "Menu"), "menu"),
                Hifi.key(this, R.drawable.i_keyboard, null, false, v -> {
                    kbPanel.setVisibility(kbPanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }));
        keys.getChildAt(3).setContentDescription(t("Klavye", "Keyboard"));
        ((LinearLayout.LayoutParams) keys.getLayoutParams()).topMargin = dp(20);
        col.addView(keys);

        kbPanel = new LinearLayout(this);
        kbPanel.setOrientation(LinearLayout.VERTICAL);
        kbPanel.setPadding(0, dp(12), 0, 0);
        EditText tx = input(this, t("TV'deki yazı kutusuna yaz", "Type into the box on the TV"));
        tx.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        Runnable send = () -> {
            String s = tx.getText().toString();
            if (s.isEmpty()) return;
            if (!tv.connected()) {   // without Zapla TV: the TV's own remote service, once paired
                if (RemoteLink.get(this).paired()) {
                    RemoteLink.get(this).text(s, (ok, err) -> runOnUiThread(() -> {
                        if (ok) tx.setText(""); else toast(t("TV'ye yazılamadı", "Couldn't type on the TV"));
                    }));
                } else toast(t("Zapla TV bulunamadı", "Zapla TV not found"));
                return;
            }
            try {
                tv.post("/text", new JSONObject().put("text", s), (r, e) -> {
                    if (e != null) { fail(e); return; }
                    if ("unavailable".equals(r.optString("mode"))) {
                        toast(t("TV’de düzenlenebilir bir alan seçin", "Select an editable field on TV"));
                        return;
                    }
                    if ("helper".equals(r.optString("mode"))) {   // a Play build of Zapla TV types only through its helper
                        toast(t("Zapla TV’de Bağlantı › Telefon klavyesi bölümünü açın", "Open Connect › Phone keyboard in Zapla TV"));
                        return;
                    }
                    tx.setText("");
                    if ("ascii".equals(r.optString("mode"))) toast(t("Zapla TV’de Bağlantı › Telefon klavyesi bölümünü açın", "Open Connect › Phone keyboard in Zapla TV"));
                });
            } catch (Exception ignored) { }
        };
        tx.setOnEditorActionListener((v, a, ev) -> { send.run(); return true; });
        kbPanel.addView(tx);
        kbPanel.addView(row(this, Hifi.key(this, 0, t("Gönder", "Send"), true, v -> send.run()),
                held(0, t("Sil", "Delete"), "del"),
                Hifi.key(this, R.drawable.i_search, t("Ara", "Search"), false, v -> key("enter"))));
        kbPanel.setVisibility(View.GONE);
        col.addView(kbPanel);

        col.addView(heading(this, t("Oynatma", "Playback")));
        col.addView(spans(this, new int[]{1, 2, 1}, held(R.drawable.i_rew, null, "rew"),
                Hifi.key(this, R.drawable.i_playpause, null, false, v -> key("play")),
                held(R.drawable.i_ff, null, "ff")));
        col.addView(spans(this, new int[]{1, 2, 1}, held(R.drawable.i_vol_down, null, "voldown"),
                Hifi.key(this, R.drawable.i_mute, null, false, v -> key("mute")),
                held(R.drawable.i_vol_up, null, "volup")));
        col.addView(row(this,
                Hifi.key(this, R.drawable.i_settings, t("TV ayarları", "TV settings"), false, v -> key("settings")),
                Hifi.key(this, R.drawable.i_power, t("Ekranı kapat", "Screen off"), false, v -> key("sleep"))));
        TextView n = note(this, t("Telefonun ses tuşları da TV'nin sesini değiştirir.", "Your phone's volume buttons change the TV volume too."));
        n.setPadding(0, dp(14), 0, 0);
        col.addView(n);
    }

    /**
     * The D-pad as a calibrated dial: a ring of ticks round the edge (major at the four directions),
     * arrow keys on the axes, an off-white OK in the centre.
     */
    private final class Dial extends FrameLayout {
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int size;

        Dial(Context c) {
            super(c);
            setWillNotDraw(false);
            tick.setColor(TICK);
            tick.setStrokeCap(Paint.Cap.ROUND);
            ring.setColor(PANEL);
            String[][] a = {{"up", t("Yukarı", "Up")}, {"right", t("Sağ", "Right")}, {"down", t("Aşağı", "Down")}, {"left", t("Sol", "Left")}};
            int[] icons = {R.drawable.i_up, R.drawable.i_right, R.drawable.i_down, R.drawable.i_left};
            for (int i = 0; i < 4; i++) {
                FrameLayout k = new FrameLayout(c);
                GradientDrawable press = new GradientDrawable();
                press.setShape(GradientDrawable.OVAL);
                press.setColor(PANEL_DOWN);
                StateListDrawable sl = new StateListDrawable();
                sl.addState(new int[]{android.R.attr.state_pressed}, press);
                k.setBackground(sl);
                k.addView(icon(c, icons[i], INK, 28), new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
                k.setContentDescription(a[i][1]);
                holdKey(k, a[i][0]);
                k.setTag(i);
                addView(k);
            }
            TextView ok = text(c, "OK", 18, BG, 700);
            ok.setGravity(Gravity.CENTER);
            GradientDrawable up = new GradientDrawable(), down = new GradientDrawable();
            up.setShape(GradientDrawable.OVAL);
            up.setColor(INK);
            down.setShape(GradientDrawable.OVAL);
            down.setColor(0xFFFFFFFF);
            StateListDrawable os = new StateListDrawable();
            os.addState(new int[]{android.R.attr.state_pressed}, down);
            os.addState(new int[]{}, up);
            ok.setBackground(os);
            holdKey(ok, "ok");
            ok.setTag(4);
            addView(ok);
        }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            size = Math.min(width, dp(300));
            int cell = size * 26 / 100, okSize = size * 36 / 100;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                int s = (int) v.getTag() == 4 ? okSize : cell;
                v.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY));
            }
            setMeasuredDimension(width, size + dp(16));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            float cx = (r - l) / 2f, cy = dp(8) + size / 2f, reach = size * 0.33f;
            float[][] dir = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                int k = (int) v.getTag();
                float x = k == 4 ? cx : cx + dir[k][0] * reach, y = k == 4 ? cy : cy + dir[k][1] * reach;
                int hw = v.getMeasuredWidth() / 2;
                v.layout((int) (x - hw), (int) (y - hw), (int) (x + hw), (int) (y + hw));
            }
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = dp(8) + size / 2f, rad = size / 2f;
            c.drawCircle(cx, cy, rad, ring);
            for (int i = 0; i < 72; i++) {
                boolean major = i % 18 == 0;
                double a = Math.toRadians(i * 5);
                float in = rad - (major ? dp(12) : dp(7)), out = rad - dp(3);
                tick.setStrokeWidth(major ? dp(2) : dp(1));
                c.drawLine(cx + (float) Math.sin(a) * in, cy - (float) Math.cos(a) * in, cx + (float) Math.sin(a) * out, cy - (float) Math.cos(a) * out, tick);
            }
        }
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (tab == 0 && tv.connected()) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) { key("volup"); return true; }
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { key("voldown"); return true; }
        }
        return super.onKeyDown(code, e);
    }

    // ================================================================== 1) PLAY
    private LinearLayout trackBox, playerBox;
    private TextView playerNote;

    private void buildPlay(LinearLayout col) {
        col.addView(heading(this, t("TV'de aç", "Open on the TV")));
        EditText link = input(this, t("Video, dizi ya da YouTube bağlantısı", "Video, series or YouTube link"));
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        col.addView(link);
        col.addView(row(this,
                Hifi.key(this, R.drawable.i_cast, t("TV'de oynat", "Play on TV"), true, v -> {
                    String s = link.getText().toString().trim();
                    int at = s.indexOf("http");
                    if (at < 0) { toast(t("Bağlantı http ile başlamalı", "The link must start with http")); return; }
                    browser(s.substring(at).split("\\s")[0]);
                }),
                Hifi.key(this, R.drawable.i_link, t("Yapıştır", "Paste"), false, v -> {
                    android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                    if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                        CharSequence s = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                        link.setText(s);
                    }
                })));
        col.addView(row(this, Hifi.key(this, R.drawable.i_globe, t("Tarayıcıda video bul", "Find a video in the browser"), false, v -> browser(null))));
        TextView n = note(this, t("Sitedeki videoyu Zapla bulur ve TV'ye gönderir; reklamlar engellenir. Gönderilen her video TV'deki kataloğa girer.",
                "Zapla finds the video on the page and sends it to the TV, with ads blocked. Every video you send goes into the catalog on the TV."));
        n.setPadding(0, dp(12), 0, 0);
        col.addView(n);

        col.addView(heading(this, t("Oynatıcı", "Player")));
        playerNote = note(this, "");
        col.addView(playerNote);
        playerBox = new LinearLayout(this);
        playerBox.setOrientation(LinearLayout.VERTICAL);
        playerBox.addView(spans(this, new int[]{1, 2, 1}, 
                Hifi.key(this, R.drawable.i_rew, "10", false, v -> control("seekby", -10)),
                Hifi.key(this, R.drawable.i_stop, null, false, v -> control("stop", 0)),
                Hifi.key(this, R.drawable.i_ff, "30", false, v -> control("seekby", 30))));
        TextView sp = text(this, t("Hız", "Speed"), 15, INK, 500);
        sp.setPadding(0, dp(18), 0, 0);
        playerBox.addView(sp);
        List<TextView> speeds = new ArrayList<>();
        double[] sv = {0.75, 1, 1.25, 1.5, 2};
        for (double s : sv) {
            TextView c = chip(this, (s == 1 ? "1" : String.valueOf(s).replace(".", t(",", "."))) + "×", null);
            c.setOnClickListener(v -> {
                for (TextView o : speeds) select(o, o == v);
                control("speed", s);
            });
            speeds.add(c);
        }
        playerBox.addView(grid(this, 5, speeds));
        trackBox = new LinearLayout(this);
        trackBox.setOrientation(LinearLayout.VERTICAL);
        playerBox.addView(trackBox);
        col.addView(playerBox);
    }

    private void browser(String url) {
        Intent i = new Intent(this, MainActivity.class);
        if (url != null) i.setAction(Intent.ACTION_VIEW).setData(Uri.parse(url));
        startActivity(i);
    }

    private void control(String action, double value) {
        if (!tv.connected()) { toast(t("Oynatıcı bulunamadı", "Player not found")); return; }
        try {
            tv.post("/control", new JSONObject().put("action", action).put("value", value), (r, e) -> ui.postDelayed(pollNow, 350));
        } catch (Exception ignored) { }
    }

    private void loadTracks() {
        if (playerNote == null) return;
        if (!tv.connected()) {
            playerNote.setText(t("Zapla TV ağda bulunamadı. TV'de Zapla TV açık mı?", "Zapla TV not found on this network. Is Zapla TV open on the TV?"));
            playerBox.setVisibility(View.GONE);
            return;
        }
        tv.get("/tracks", (r, e) -> {
            boolean active = e == null && r != null && nowStrip.getVisibility() == View.VISIBLE;
            playerNote.setVisibility(View.GONE);
            playerBox.setVisibility(active ? View.VISIBLE : View.GONE);
            trackBox.removeAllViews();
            if (!active) return;
            JSONArray au = r.optJSONArray("audio"), tx = r.optJSONArray("text");
            if (au != null && au.length() > 1) {
                trackBox.addView(heading(this, t("Ses", "Audio")));
                List<TextView> l = new ArrayList<>();
                for (int i = 0; i < au.length(); i++) {
                    final int k = i;
                    TextView c = chip(this, au.optJSONObject(i).optString("label"), v -> { control("audio", k); ui.postDelayed(this::loadTracks, 700); });
                    select(c, au.optJSONObject(i).optBoolean("selected"));
                    l.add(c);
                }
                trackBox.addView(grid(this, 2, l));
            }
            trackBox.addView(heading(this, t("Altyazı", "Subtitles")));
            List<TextView> l = new ArrayList<>();
            TextView off = chip(this, t("Kapalı", "Off"), v -> { control("text", -1); ui.postDelayed(this::loadTracks, 700); });
            select(off, r.optBoolean("textOff"));
            l.add(off);
            if (tx != null) for (int i = 0; i < tx.length(); i++) {
                final int k = i;
                TextView c = chip(this, tx.optJSONObject(i).optString("label"), v -> { control("text", k); ui.postDelayed(this::loadTracks, 700); });
                select(c, tx.optJSONObject(i).optBoolean("selected") && !r.optBoolean("textOff"));
                l.add(c);
            }
            trackBox.addView(grid(this, 2, l));
        });
    }

    // ================================================================== 4) SETTINGS
    private TextView playerPairText, installMsg, themeMsg;
    private boolean installing, themeSending;
    private View playerLamp;
    /** False once the player answers 401; true again after a good answer. */
    private boolean paired = true;

    private void buildSettings(LinearLayout col) {
        col.addView(heading(this, t("Bağlantı", "Connection")));
        playerLamp = lamp(this, TICK);
        playerPairText = text(this, "", 15, INK, 500);
        col.addView(statusLine(playerLamp, playerPairText));
        col.addView(row(this,
                pairKey = Hifi.key(this, 0, t("PIN ile eşleştir", "Pair with a PIN"), true, v -> pairPlayer()),
                Hifi.key(this, R.drawable.i_link, t("IP ile bul", "Find by IP"), false, v -> askTvIp(ip -> { tv.setManual(ip); toast(t("Aranıyor…", "Looking…")); }))));
        TextView pn = note(this, t("Zapla TV açıkken telefon TV'yi kendiliğinden bulur. Eşleştirince TV'de 4 haneli bir kod görünür.",
                "With Zapla TV open, the phone finds the TV by itself. When you pair, a 4-digit code shows on the TV."));
        pn.setPadding(0, dp(10), 0, 0);
        col.addView(pn);

        col.addView(heading(this, t("Kumanda", "Remote")));
        remoteNote = note(this, "");
        col.addView(remoteNote);
        remoteKey = Hifi.key(this, R.drawable.i_link, t("Kumandayı eşleştir", "Pair the remote"), false, v -> { if (RemoteLink.get(this).paired()) forgetRemote(); else pairRemote(); });
        col.addView(row(this, remoteKey));
        fillRemote();
        TextView kn = note(this, t("Türkçe harfler için Zapla TV’de Bağlantı › Telefon klavyesi bölümünü açın.",
                "For accented letters, open Connect › Phone keyboard in Zapla TV."));
        kn.setPadding(0, dp(10), 0, 0);
        col.addView(kn);

        col.addView(heading(this, t("Katalog", "Catalog")));
        col.addView(note(this, t("Gönderdiğiniz videolar TV'de dizi, film ve diğer olarak ayrılır. Afiş, tür ve özetler themoviedb.org'dan kendiliğinden gelir; TMDB'ye yalnızca dizi ya da film adı gider.",
                "Videos you send are sorted on the TV into series, films and other. Posters, genres and summaries come from themoviedb.org by themselves; only the series or film name is sent to TMDB.")));
        col.addView(row(this,
                Hifi.key(this, R.drawable.i_check, t("Afişleri aç", "Turn posters on"), false, v -> tmdbPost("off", false, null)),
                Hifi.key(this, 0, t("Afişleri kapat", "Turn posters off"), false, v -> tmdbPost("off", true, null))));
        TextView own = note(this, t("İsterseniz kendi TMDB anahtarınızı (v3) kullanın; gerekmez. Boş kaydederseniz Zapla'nın anahtarına dönülür.",
                "You may use your own TMDB key (v3); it is not needed. Saving it empty goes back to Zapla's key."));
        own.setPadding(0, dp(14), 0, 0);
        col.addView(own);
        EditText tmdb = input(this, t("Kendi TMDB anahtarınız (gerekmez)", "Your own TMDB key (not needed)"));
        tmdb.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams tl = fill();
        tl.topMargin = dp(12);
        col.addView(tmdb, tl);
        col.addView(row(this, Hifi.key(this, R.drawable.i_check, t("Anahtarı TV'ye kaydet", "Save the key on the TV"), false,
                v -> tmdbPost("key", tmdb.getText().toString().trim(), tmdb))));

        col.addView(heading(this, t("Sedir alarmı", "Sedir alarm")));
        col.addView(note(this, t("Bir şarkı söyle veya YouTube’da Paylaş → Zapla’yı seç. TV’de Alarm → Telefondan seç ile devam et.", "Say a song name or share from YouTube to Zapla. On TV use Alarm → From phone.")));
        col.addView(row(this, Hifi.key(this, R.drawable.i_plus, t("Sesli şarkı ara", "Voice search for a song"), false, v -> {
            if (!tv.connected()) { toast(t("Önce TV’ye bağlan", "Connect to the TV first")); return; }
            try {
                startActivityForResult(new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, t("Şarkı veya sanatçı", "Song or artist")), 7821);
            } catch (android.content.ActivityNotFoundException ex) { toast(t("Ses tanıma kullanılamıyor", "Speech recognition unavailable")); }
        })));
        col.addView(heading(this, t("Sedir teması", "Sedir theme")));
        themeMsg = note(this, t(".sedirtema dosyasını TV'deki Sedir Launcher'a gönderir (en çok 30 MB, video en çok 20 MB).",
                "Sends a .sedirtema file to Sedir Launcher on the TV (max 30 MB, video max 20 MB)."));
        col.addView(themeMsg);
        col.addView(row(this, Hifi.key(this, R.drawable.i_plus, t("Sedir'e tema gönder", "Send theme to Sedir"), false, v -> pickTheme())));

        col.addView(heading(this, t("Dil", "Language")));
        TextView tr = chip(this, "Türkçe", v -> Lang.set(this, "tr")), en = chip(this, "English", v -> Lang.set(this, "en"));
        boolean isTr = Lang.current(this).startsWith("tr");
        select(tr, isTr);
        select(en, !isTr);
        col.addView(row(this, tr, en));

        if (BuildConfig.ADB_TOOLS) {   // over network ADB: left out of the Play build, where Zapla TV comes from Play
            // "İleri": USB debugging is not for everyday users, so it stays folded until asked for
            col.addView(heading(this, t("İleri", "Advanced")));
            LinearLayout adv = new LinearLayout(this);
            adv.setOrientation(LinearLayout.VERTICAL);
            adv.setVisibility(View.GONE);
            LinearLayout[] advKey = new LinearLayout[1];
            advKey[0] = Hifi.key(this, 0, t("Geliştirici seçeneklerini göster", "Show developer options"), false, v -> {
                boolean show = adv.getVisibility() != View.VISIBLE;
                adv.setVisibility(show ? View.VISIBLE : View.GONE);
                View lab = advKey[0].getChildAt(advKey[0].getChildCount() - 1);
                advKey[0].setContentDescription(show ? t("Geliştirici seçeneklerini gizle", "Hide developer options") : t("Geliştirici seçeneklerini göster", "Show developer options"));
                if (lab instanceof TextView) ((TextView) lab).setText(show ? t("Geliştirici seçeneklerini gizle", "Hide developer options") : t("Geliştirici seçeneklerini göster", "Show developer options"));
            });
            col.addView(note(this, t("Çoğu kişiye gerekmez: Zapla TV Play'den kurulur, kumanda kodla eşleşir. Bunlar TV'de USB hata ayıklama ister.",
                    "Most people don't need these: Zapla TV installs from Play and the remote pairs with a code. These need USB debugging on the TV.")));
            col.addView(row(this, advKey[0]));
            adv.addView(heading(this, t("TV'ye kur", "Install on TV")));
            installMsg = note(this, t("Zapla TV'yi bu telefondan TV'ye kurar. TV'de Ayarlar › Cihaz Tercihleri › Geliştirici seçenekleri › USB hata ayıklama açık olmalı.",
                    "Installs Zapla TV on the TV from this phone. On the TV, turn on Settings › Device Preferences › Developer options › USB debugging."));
            adv.addView(installMsg);
            adv.addView(row(this,
                    Hifi.key(this, R.drawable.i_down, t("İndir ve kur", "Download and install"), false, v -> askTvIp(null)),
                    Hifi.key(this, R.drawable.i_plus, t("APK seç", "Choose APK"), false, v -> pickApks())));
            col.addView(adv);
        }

        col.addView(heading(this, t("Hakkında", "About")));
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        col.addView(note(this, "Zapla " + ver + " · GPL-3.0 · github.com/egemenbaki1/zapla\n" + t("Hesap yok, reklam yok, veri toplama yok.", "No account, no ads, no data collection.")));
        col.addView(row(this, Hifi.key(this, 0, t("Lisanslar ve gizlilik", "Licences and privacy"), false, v -> startActivity(new Intent(this, LegalActivity.class)))));
    }

    private LinearLayout statusLine(View lampView, TextView label) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(lampView);
        label.setPadding(dp(10), 0, 0, 0);
        r.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    private LinearLayout pairKey;

    private void loadSettings() {
        if (playerPairText == null) return;
        boolean on = tv.connected();
        setLamp(playerLamp, on ? (paired ? GREEN : ORANGE) : TICK);
        playerPairText.setText(on ? (paired ? t("Zapla TV · ", "Zapla TV · ") : t("Eşleştirme gerekli · ", "Pairing needed · ")) + tv.host
                : t("Zapla TV bulunamadı", "Zapla TV not found"));
        primary(pairKey, on && !paired);
    }

    // ---- install on TV (network ADB)
    interface IpChosen { void run(String ip); }

    private List<Uri> pickedApks;

    /** Asks for the TV's IP address; with picked == null the default action is "download and install". */
    private void askTvIp(IpChosen then) {
        if (installing) { toast(t("Kurulum sürüyor", "Installation in progress")); return; }
        String guess = tv.host;
        EditText in = input(this, "192.168.1.20");
        in.setInputType(InputType.TYPE_CLASS_PHONE);
        if (guess != null) in.setText(guess.replaceAll(":.*$", ""));
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(in);
        new AlertDialog.Builder(this, R.style.ZaplaDialog)
                .setTitle(t("TV'nin IP adresi", "The TV's IP address"))
                .setMessage(t("TV'de Ayarlar › Ağ ve İnternet bölümünde görünür.", "Shown on the TV under Settings › Network & Internet."))
                .setView(box)
                .setPositiveButton(t("Devam", "Continue"), (d, w) -> {
                    String ip = in.getText().toString().trim();
                    if (!ip.matches("[0-9A-Za-z.:-]+")) { toast(t("Geçersiz adres", "Invalid address")); return; }
                    if (then != null) { if (installMsg != null) installMsg.setText(t("TV'ye bağlanılıyor…", "Connecting to the TV…")); then.run(ip); return; }
                    if (!BuildConfig.ADB_TOOLS) return;   // Play build: no code is fetched from outside the store, and this lets R8 drop the installer entirely
                    installing = true;
                    List<Uri> p = pickedApks;
                    pickedApks = null;
                    if (installMsg != null) installMsg.setText(t("Başlıyor…", "Starting…"));
                    TvInstaller.run(this, ip, p, installListener());
                })
                .setNegativeButton(t("Vazgeç", "Cancel"), (d, w) -> pickedApks = null).show();
    }

    // ------------------------------------------------------------------ the TV's own remote service
    private TextView remoteNote;
    private LinearLayout remoteKey;

    private void fillRemote() {
        if (remoteNote == null) return;
        RemoteLink link = RemoteLink.get(this);
        boolean on = link.paired();
        remoteNote.setText(on
                ? t("Tuşlar doğrudan TV'nin kendi kumanda servisine gidiyor (" + link.host() + "). USB hata ayıklama gerekmez.",
                    "Keys go straight to the TV's own remote service (" + link.host() + "). No USB debugging needed.")
                : t("Google TV ve Android TV'nin kendi kumandasına bir kez kodla eşleşin: USB hata ayıklama gerekmez. Eşleşmezseniz tuşlar Zapla TV üzerinden, ağ hata ayıklamasıyla gider.",
                    "Pair once with a code to the built-in remote of Google TV and Android TV: no USB debugging. Without it, keys go through Zapla TV using network debugging."));
        View label = remoteKey.getChildAt(remoteKey.getChildCount() - 1);
        if (label instanceof TextView) ((TextView) label).setText(on ? t("Kumanda eşleşmesini kaldır", "Unpair the remote") : t("Kumandayı eşleştir", "Pair the remote"));
    }

    private void pairRemote() {
        String h = tv.host == null ? null : tv.host.replaceAll(":.*$", "");
        if (h == null) { askTvIp(this::pairRemoteAt); return; }
        pairRemoteAt(h);
    }

    private void pairRemoteAt(String host) {
        RemoteLink link = RemoteLink.get(this);
        toast(t("TV'ye bağlanılıyor…", "Connecting to the TV…"));
        link.startPairing(host, (ok, err) -> ui.post(() -> {
            if (isFinishing()) { link.cancelPairing(); return; }
            if (!ok) {
                toast("noservice".equals(err)
                        ? t("TV'nin kumanda servisi yanıt vermedi. Yalnızca Google TV ve Android TV'de bulunur.", "The TV's remote service didn't answer. Only Google TV and Android TV have it.")
                        : t("TV'ye ulaşılamadı", "Could not reach the TV"));
                return;
            }
            EditText in = input(this, "A1B2C3");
            in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            in.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6), new android.text.InputFilter.AllCaps()});
            FrameLayout box = new FrameLayout(this);
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(in);
            new AlertDialog.Builder(this, R.style.ZaplaDialog)
                    .setTitle(t("TV'deki kodu yazın", "Type the code on the TV"))
                    .setMessage(t("TV ekranında 6 karakterlik bir kod göründü.", "A 6-character code is showing on the TV."))
                    .setView(box)
                    .setPositiveButton(t("Eşleştir", "Pair"), (d, w) -> link.finishPairing(host, in.getText().toString(), (ok2, err2) -> ui.post(() -> {
                        toast(ok2 ? t("Kumanda eşleşti", "Remote paired")
                                : "code".equals(err2) ? t("Kod tutmadı, yeniden deneyin", "The code didn't match, try again")
                                : t("Eşleşme tamamlanamadı", "Pairing didn't finish"));
                        fillRemote();
                    })))
                    .setNegativeButton(t("Vazgeç", "Cancel"), (d, w) -> link.cancelPairing())
                    .setOnCancelListener(d -> link.cancelPairing())
                    .show();
        }));
    }

    private void forgetRemote() {
        confirm(t("Kumanda eşleşmesi kaldırılsın mı? Tuşlar yeniden Zapla TV üzerinden gider.", "Unpair the remote? Keys go through Zapla TV again."), () -> {
            RemoteLink.get(this).forget();
            fillRemote();
        });
    }

    private TvInstaller.Listener installListener() {
        return new TvInstaller.Listener() {
            @Override public void status(String text) { ui.post(() -> { if (installMsg != null) installMsg.setText(text); }); }
            @Override public void done(boolean ok, String text) {
                ui.post(() -> {
                    installing = false;
                    if (installMsg != null) installMsg.setText(text);
                    toast(ok ? t("Tamam", "Done") : t("Olmadı", "Didn't work"));
                });
            }
        };
    }

    private void showThemeAlternative() {
        String msg = t("Zapla TV bağlı değil. QR destekli Sedir sürümünde TV’den Ayarlar → Telefondan tema yükle seçeneğini açıp telefon kamerasıyla kodu tara.",
                "Zapla TV is disconnected. On Sedir versions with QR support, open Settings → Import theme from phone on TV and scan the code with your camera.");
        if (themeMsg != null) themeMsg.setText(msg);
        new android.app.AlertDialog.Builder(this).setTitle(t("Sedir teması", "Sedir theme"))
                .setMessage(msg).setPositiveButton(android.R.string.ok, null).show();
    }

    private void pickTheme() {
        if (themeSending) { toast(t("Tema gönderiliyor", "Sending theme")); return; }
        if (!tv.connected()) { showThemeAlternative(); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { startActivityForResult(i, REQ_THEME); } catch (Exception e) { toast(t("Dosya seçici açılamadı", "Could not open the file picker")); }
    }

    private void sendTheme(Uri uri) {
        if (!tv.connected()) { showThemeAlternative(); return; }
        themeSending = true;
        final boolean tr = Lang.current(this).startsWith("tr");
        if (themeMsg != null) themeMsg.setText(t("Tema dosyası kontrol ediliyor…", "Checking the theme file…"));
        new Thread(() -> {
            java.io.File tmp = new java.io.File(getCacheDir(), "send-theme.sedirtema");
            try {
                long copied = 0;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                     java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                    if (in == null) throw new ThemeCheck.Invalid(tr ? "Dosya açılamadı" : "Could not open the file");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        copied += n;
                        if (copied > ThemeCheck.MAX_TOTAL) {
                            throw new ThemeCheck.Invalid(tr ? "Tema 30 MB sınırını aşıyor" : "Theme exceeds the 30 MB limit");
                        }
                        out.write(buf, 0, n);
                    }
                }
                try (java.io.FileInputStream checkIn = new java.io.FileInputStream(tmp)) {
                    ThemeCheck.check(checkIn, copied, tr);
                }
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (themeMsg != null) themeMsg.setText(t("TV'ye gönderiliyor…", "Sending to TV…"));
                });
                tv.postFile("/theme", tmp, "application/octet-stream", (r, e) -> {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    if (isFinishing() || isDestroyed()) return;
                    themeSending = false;
                    if (e != null) {
                        String msg = e instanceof Tv.PairingRequired ? t("Önce TV'yi eşleştirin (Ayarlar)", "Pair the TV first (Settings)")
                                : e instanceof Tv.ServerError ? e.getMessage()
                                : t("TV'ye ulaşılamadı", "Could not reach the TV");
                        if (themeMsg != null) themeMsg.setText(msg);
                        toast(msg);
                        return;
                    }
                    String name = r != null ? r.optString("name", r.optString("id", "")) : "";
                    String okMsg = name.isEmpty() ? t("Tema TV'ye kuruldu", "Theme installed on TV") : t("Kuruldu: ", "Installed: ") + name;
                    if (themeMsg != null) themeMsg.setText(okMsg);
                    toast(okMsg);
                });
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                String msg = e instanceof ThemeCheck.Invalid ? e.getMessage() : t("Dosya okunamadı", "Could not read the file");
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    themeSending = false;
                    if (themeMsg != null) themeMsg.setText(msg);
                    toast(msg);
                });
            }
        }, "theme-send").start();
    }

    private void pickApks() {
        if (installing) { toast(t("Kurulum sürüyor", "Installation in progress")); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/vnd.android.package-archive").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_APKS); } catch (Exception e) { toast(t("Dosya seçici açılamadı", "Could not open the file picker")); }
    }

    // ---- player pairing (PIN shown on the TV)
    /** Posters on/off or the user's own TMDB key, saved on the TV. */
    private void tmdbPost(String field, Object value, EditText clear) {
        if (!tv.connected()) { toast(t("Zapla TV bulunamadı", "Zapla TV not found")); return; }
        try {
            tv.post("/tmdb", new JSONObject().put(field, value), (r, e) -> {
                if (e != null) { fail(e); return; }
                if (!r.optBoolean("ok")) { toast(t("Anahtar çalışmadı", "That key did not work")); return; }
                if (clear != null) clear.setText("");
                if (r.optBoolean("enabled")) toast(t("Afiş ve özetler açık", "Posters and summaries are on"));
                else if (!r.optBoolean("builtin", true) && !r.optBoolean("own")) toast(t("Bu sürümde TMDB anahtarı yok; kendi anahtarınızı girin", "This build has no TMDB key; enter your own"));
                else toast(t("Afişler kapatıldı", "Posters are off"));
            });
        } catch (Exception ignored) { }
    }

    private void pairPlayer() {
        if (!tv.connected()) { toast(t("Oynatıcı bulunamadı", "Player not found")); return; }
        tv.pairStart((r, e) -> {
            if (e != null) { toast(t("TV'ye ulaşılamadı", "Could not reach the TV")); return; }
            if (Sheet.gone(this)) return;   // yanıt gelene kadar ekran kapandıysa pencere açılmaz (BadTokenException)
            EditText pin = input(this, "0000");
            pin.setInputType(InputType.TYPE_CLASS_NUMBER);
            FrameLayout box = new FrameLayout(this);
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(pin);
            new AlertDialog.Builder(this, R.style.ZaplaDialog)
                    .setTitle(t("TV'deki kodu girin", "Enter the code shown on the TV"))
                    .setView(box)
                    .setPositiveButton(t("Eşleştir", "Pair"), (d, w) -> tv.pairConfirm(pin.getText().toString().trim(), (rr, ee) -> {
                        boolean ok = ee == null && rr != null && rr.optBoolean("ok", false);
                        toast(ok ? t("Eşleşti", "Paired") : t("Kod yanlış", "Wrong code"));
                        if (ok) paired = true;
                        refreshHeader();
                        loadSettings();
                    }))
                    .setNegativeButton(t("Vazgeç", "Cancel"), null).show();
        });
    }

    @Override public void onTvChanged(String name, String host) { refreshHeader(); if (tab == 2) loadSettings(); if (tab == 1) loadTracks(); }

    /** Never starts pairing on its own (that would put a code on the TV); it only shows the state. */
    @Override public void onPairingRequired() {
        paired = false;
        refreshHeader();
        loadSettings();
    }

    // ---- picker results
    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == 7821) {
            java.util.ArrayList<String> words = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if (words == null || words.isEmpty() || words.get(0).trim().isEmpty()) return;
            String query = words.get(0).trim();
            new android.app.AlertDialog.Builder(this).setTitle(t("TV’ye arama gönder", "Send search to TV")).setMessage(query)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, (d,w) -> {
                    try {
                        tv.post("/alarm-song", new org.json.JSONObject().put("query", query), (r,e) -> {
                            if (e != null) { fail(e); return; }
                            toast(r != null && r.optBoolean("ok") ? t("TV’de Alarm → Telefondan seç", "On TV use Alarm → From phone") : t("Gönderilemedi", "Could not send"));
                        });
                    } catch (org.json.JSONException ignored) { }
                }).show();
            return;
        }
        if (req == REQ_THEME) {
            if (data.getData() != null) sendTheme(data.getData());
            return;
        }
        if (req != REQ_APKS || !BuildConfig.ADB_TOOLS) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        pickedApks = uris;
        askTvIp(null);
    }
}
