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
    private String lang = "", lastLine = "", pending;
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

    /** The text to read for the cues on the screen now: lines joined, music marks and tags dropped. Empty: nothing. */
    static String line(List<CharSequence> texts) {
        StringBuilder b = new StringBuilder();
        for (CharSequence t : texts) {
            if (t == null) continue;
            String s = t.toString()
                    .replaceAll("<[^>]*>", " ")          // stray markup
                    .replaceAll("\\{[^}]*\\}", " ")      // SSA override tags
                    .replaceAll("[♪♫♬#]+", " ")          // music marks: the music itself is heard
                    .replaceAll("^\\s*-\\s*", "")         // a dash that starts a speaker's line
                    .replaceAll("\\n\\s*-\\s*", " ")
                    .replaceAll("\\s+", " ").trim();
            if (s.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(s);
        }
        return b.toString();
    }

    /** New cues from the player (main thread). The same line twice in a row (a cue split in parts) is read once. */
    void cues(List<CharSequence> texts, String language) {
        if (!on(owner)) return;
        String s = line(texts);
        if (s.isEmpty() || s.equals(lastLine)) { if (s.isEmpty()) lastLine = ""; return; }
        lastLine = s;
        speak(s, language);
    }

    private void speak(String s, String language) {
        if (tts == null) {
            pending = s;
            tts = new TextToSpeech(owner.getApplicationContext(), st -> ui.post(() -> {
                ready = st == TextToSpeech.SUCCESS;
                if (!ready) { Log.w(TAG, "no speech engine (" + st + ")"); tts = null; return; }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { ui.post(() -> { talking++; vol(DUCK); }); }
                    @Override public void onDone(String id) { ui.post(SpokenSubs.this::doneOne); }
                    @Override public void onError(String id) { ui.post(SpokenSubs.this::doneOne); }
                    @Override public void onStop(String id, boolean interrupted) { ui.post(SpokenSubs.this::doneOne); }
                });
                if (pending != null) { String p = pending; pending = null; speak(p, language); }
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
        // a new line replaces one still being read: the voice stays with the picture
        tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "s" + System.nanoTime());
    }

    private float now = 1f;

    private void vol(float v) {
        if (v == now) return;
        now = v;
        volume.set(v);
        Log.i(TAG, "film sound " + v);
    }

    private void doneOne() {
        talking = Math.max(0, talking - 1);
        if (talking == 0 && (tts == null || !tts.isSpeaking())) vol(1f);
    }

    /** Paused, seeking, another video, subtitles off: stop reading and give the sound back. */
    void hush() {
        lastLine = "";
        pending = null;
        if (tts != null && ready) tts.stop();
        talking = 0;
        vol(1f);
    }

    void release() {
        hush();
        if (tts != null) { tts.shutdown(); tts = null; ready = false; }
    }
}
