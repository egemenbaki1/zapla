package com.zapla.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.util.List;
import java.util.Locale;

/**
 * Spoken subtitles ("audio subtitles"): each new subtitle line is read aloud in the subtitle's language, and the
 * film's sound is lowered while it is read. For a viewer who cannot see or read the subtitles fast enough: a blind
 * viewer watching a foreign film with Turkish subtitles, low vision, dyslexia. A setting of the TV (off by default),
 * like clear dialogue; it works for the subtitle track that is on.
 */
final class SpokenSubs {
    static final String PREF = "spokenSubs";
    private static final String TAG = "ZaplaSpokenSubs";
    /** The film's sound while a line is read: low enough to hear the voice, still there for the mood. */
    static final float DUCK = 0.3f;

    interface Volume { void set(float v); }

    private final Context owner;   // the player screen; its application context is taken when first needed
    private final Volume volume;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ready;
    private String lang = "", pending;
    private int talking;

    SpokenSubs(Context c, Volume volume) {
        this.owner = c;   // made with the activity's fields: it has no context yet
        this.volume = volume;
    }

    static boolean on(Context c) {
        return c.getSharedPreferences("player", Context.MODE_PRIVATE).getBoolean(PREF, false);
    }

    static void set(Context c, boolean on) {
        c.getSharedPreferences("player", Context.MODE_PRIVATE).edit().putBoolean(PREF, on).apply();
    }

    /** One cue's text cleaned for reading: tags and music marks dropped, speaker dashes gone. Empty: nothing. */
    static String clean(CharSequence t) {
        if (t == null) return "";
        return t.toString()
                .replaceAll("<[^>]*>", " ")          // stray markup
                .replaceAll("\\{[^}]*\\}", " ")      // SSA override tags
                .replaceAll("[♪♫♬]+", " ")           // music marks: the music itself is heard
                .replaceAll("^\\s*-\\s*", "")         // a dash that starts a speaker's line
                .replaceAll("\\n\\s*-\\s*", " ")
                .replaceAll("\\s+", " ").trim();
    }

    /** The text to read for the cues on the screen now: lines joined, cleaned. Empty: nothing. */
    static String line(List<CharSequence> texts) {
        StringBuilder b = new StringBuilder();
        for (CharSequence t : texts) {
            String s = clean(t);
            if (s.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(s);
        }
        return b.toString();
    }

    /**
     * What is new on the screen since the last cues: a line still showing is not read again (overlapping lines,
     * a sign that stays), and a line that grew (roll-up captions add words) is read only for its new words.
     */
    static String fresh(List<String> before, List<String> now) {
        StringBuilder b = new StringBuilder();
        for (String c : now) {
            if (c.isEmpty() || before.contains(c)) continue;
            String add = c;
            for (String p : before) if (!p.isEmpty() && c.startsWith(p)) { add = c.substring(p.length()).trim(); break; }
            if (add.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(add);
        }
        return b.toString();
    }

    private List<String> shown = new java.util.ArrayList<>();

    /** New cues from the player (main thread): reads only what is new on the screen. */
    void cues(List<CharSequence> texts, String language) {
        if (!on(owner) || failed) return;
        List<String> now = new java.util.ArrayList<>();
        for (CharSequence t : texts) { String c = clean(t); if (!c.isEmpty()) now.add(c); }
        String s = fresh(shown, now);
        // a line added while others stay on the screen is read after the current one; a new screen replaces it
        boolean adding = false;
        for (String c : now) for (String p : shown) if (c.equals(p) || (!p.isEmpty() && c.startsWith(p))) adding = true;
        shown = now;
        if (!s.isEmpty()) speak(s, language, !adding);
    }

    private boolean failed;

    private void speak(String s, String language, boolean flush) {
        if (failed) return;
        if (tts == null) {
            pending = s;
            final TextToSpeech[] mine = new TextToSpeech[1];
            mine[0] = tts = new TextToSpeech(owner.getApplicationContext(), st -> ui.post(() -> {
                if (tts != mine[0]) return;   // released (the screen closed) before the engine answered
                ready = st == TextToSpeech.SUCCESS;
                if (!ready) {   // no engine: not tried again for every line
                    Log.w(TAG, "no speech engine (" + st + ")");
                    failed = true;
                    tts.shutdown(); tts = null;
                    return;
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { ui.post(() -> { talking++; ui.removeCallbacks(restore); vol(DUCK); }); }
                    @Override public void onDone(String id) { ui.post(SpokenSubs.this::doneOne); }
                    @Override public void onError(String id) { ui.post(SpokenSubs.this::doneOne); }
                    @Override public void onStop(String id, boolean interrupted) { ui.post(SpokenSubs.this::doneOne); }
                });
                if (pending != null) { String p = pending; pending = null; speak(p, language, true); }
            }));
            return;
        }
        if (!ready) { pending = s; return; }
        String want = language == null || language.isEmpty() || language.equals("und") ? L.t("tr", "en") : language;
        if (!want.equals(lang)) {
            int r = tts.setLanguage(Locale.forLanguageTag(want));
            if (r < 0) { tts.setLanguage(new Locale(L.t("tr", "en"))); Log.w(TAG, "no voice for " + want); }
            lang = want;
        }
        Log.i(TAG, "say: " + s);
        // a new screen of subtitles replaces a line still being read: the voice stays with the picture
        tts.speak(s, flush ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, "s" + System.nanoTime());
        // an engine that never reports the end must not leave the film quiet: back after about the reading time
        ui.removeCallbacks(watchdog);
        ui.postDelayed(watchdog, 3000 + s.length() * 120L);
    }

    private float now = 1f;

    private void vol(float v) {
        if (v == now) return;
        now = v;
        volume.set(v);
        Log.i(TAG, "film sound " + v);
    }

    /** The sound comes back a moment after the last line ends, so it does not jump up between two lines. */
    private final Runnable restore = () -> { if (talking == 0 && (tts == null || !tts.isSpeaking())) vol(1f); };
    private final Runnable watchdog = () -> { if (tts == null || !tts.isSpeaking()) { talking = 0; vol(1f); } };

    private void doneOne() {
        talking = Math.max(0, talking - 1);
        if (talking == 0) { ui.removeCallbacks(restore); ui.postDelayed(restore, 350); }
    }

    /** Paused, seeking, another video, subtitles off: stop reading and give the sound back. */
    void hush() {
        shown = new java.util.ArrayList<>();
        pending = null;
        if (tts != null && ready) tts.stop();
        talking = 0;
        ui.removeCallbacks(restore);
        ui.removeCallbacks(watchdog);
        vol(1f);
    }

    void release() {
        hush();
        if (tts != null) { tts.shutdown(); tts = null; ready = false; }
    }
}
