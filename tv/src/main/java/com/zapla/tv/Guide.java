package com.zapla.tv;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.TextView;

/**
 * Spoken guide: says what the remote's focus is on (the same words a screen reader would read, Spoken), without
 * TalkBack, which is hard to use on a TV. For a blind viewer coming from Sedir's own spoken guide, Zapla was silent.
 * Turned on from the Connect page or the phone (/control guide); quiet while TalkBack runs, so nothing is said twice.
 */
final class Guide {
    private static final String TAG = "ZaplaGuide", PREF = "guide";
    private static TextToSpeech tts;
    private static boolean ready, hooked;
    private static String last = "";

    private Guide() { }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("player", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return prefs(c).getBoolean(PREF, false); }

    static void set(Context c, boolean on) {
        prefs(c).edit().putBoolean(PREF, on).apply();
        Log.i(TAG, "guide " + (on ? "on" : "off"));
        if (on) say(c, L.t("Sesli rehber açık", "Spoken guide on"), true);
        else if (tts != null) tts.speak(L.t("Sesli rehber kapalı", "Spoken guide off"), TextToSpeech.QUEUE_FLUSH, null, "off");
    }

    /** Hooks the screens of the app up, once; {@code a} is the screen already open. */
    static void attach(Activity a) {
        watch(a);
        if (hooked) return;
        hooked = true;
        a.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity x, Bundle b) { }
            @Override public void onActivityStarted(Activity x) { }
            @Override public void onActivityResumed(Activity x) { watch(x); }
            @Override public void onActivityPaused(Activity x) { }
            @Override public void onActivityStopped(Activity x) { }
            @Override public void onActivitySaveInstanceState(Activity x, Bundle b) { }
            @Override public void onActivityDestroyed(Activity x) { }
        });
    }

    private static void watch(Activity a) {
        View decor = a.getWindow().getDecorView();
        if (decor.getTag(R.id.zapla_guide) != null) return;
        decor.setTag(R.id.zapla_guide, Boolean.TRUE);
        decor.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            if (now == null || !on(a) || talkBack(a)) return;
            String s = label(now);
            if (!s.isEmpty()) say(a, s, true);
        });
    }

    private static boolean talkBack(Context c) {
        AccessibilityManager m = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return m != null && m.isTouchExplorationEnabled();
    }

    /** What a screen reader would read for {@code v}: its description, else its text, else the texts inside it. */
    static String label(View v) {
        CharSequence d = null;
        try {   // the node a screen reader gets: a setting's state is filled in at this moment (Spoken.live)
            android.view.accessibility.AccessibilityNodeInfo info = v.createAccessibilityNodeInfo();
            d = info.getContentDescription();
            info.recycle();
        } catch (RuntimeException ignored) { }
        if (TextUtils.isEmpty(d)) d = v.getContentDescription();
        if (!TextUtils.isEmpty(d)) return d.toString().trim();
        StringBuilder sb = new StringBuilder();
        collect(v, sb, 0);
        return sb.toString().trim();
    }

    private static void collect(View v, StringBuilder sb, int depth) {
        if (sb.length() > 160 || depth > 6 || v.getVisibility() != View.VISIBLE) return;
        if (depth > 0 && !TextUtils.isEmpty(v.getContentDescription())) { add(sb, v.getContentDescription()); return; }
        if (v instanceof TextView) add(sb, ((TextView) v).getText());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), sb, depth + 1);
    }

    private static void add(StringBuilder sb, CharSequence s) {
        if (TextUtils.isEmpty(s)) return;
        if (sb.length() > 0) sb.append(", ");
        sb.append(s.toString().trim());
    }

    /**
     * A short message on the screen, also read by the spoken guide: Android's toast is silent to it, so "Phone paired",
     * the pairing code or "Added to favourites" were never heard. TalkBack reads the toast by itself.
     */
    static void toast(Context c, CharSequence text, int length) {
        android.widget.Toast.makeText(c, text, length).show();
        announce(c, String.valueOf(text));
    }

    /** Read aloud when the guide is on and TalkBack is not (TalkBack has its own way to hear it). */
    static void announce(Context c, String text) {
        if (on(c) && !talkBack(c) && !TextUtils.isEmpty(text)) say(c, text, false);
    }

    static void say(Context c, String s, boolean flush) {
        last = s;
        Log.i(TAG, "say: " + s);
        if (tts == null) {
            Context app = c.getApplicationContext();
            tts = new TextToSpeech(app, st -> {
                ready = st == TextToSpeech.SUCCESS;
                if (ready) {
                    tts.setLanguage(L.t("tr", "en").equals("tr") ? new java.util.Locale("tr", "TR") : java.util.Locale.ENGLISH);
                    tts.speak(last, TextToSpeech.QUEUE_FLUSH, null, "first");
                }
            });
            return;
        }
        if (ready) tts.speak(s, flush ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, "g");
    }
}
