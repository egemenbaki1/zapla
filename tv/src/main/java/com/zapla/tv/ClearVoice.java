package com.zapla.tv;

import android.content.Context;
import android.media.audiofx.DynamicsProcessing;
import android.util.Log;

/**
 * "Net diyalog" (clear dialogue): for hard-of-hearing viewers and for late nights. On the player's audio session the
 * speech band (1–4 kHz) is lifted, the rumbling lows are lowered and sudden loud peaks are held down by a limiter, so
 * voices stand out without turning everything up. A setting of the TV; it changes the sound at once while playing.
 * (Passthrough sound to an amplifier, and the VLC player, are not touched by Android's effects.)
 */
final class ClearVoice {
    private ClearVoice() { }

    static final String PREF = "clear_voice";
    private static final String TAG = "ZaplaVoice";

    /** Upper edge of each pre-EQ band (Hz) and its gain (dB): lows down, speech up, air a little up. */
    static final float[] EDGES = {150f, 1000f, 4000f, 20000f};
    static final float[] GAINS = {-6f, 0f, 6f, 2f};

    private static android.media.audiofx.AudioEffect fx;   // a DynamicsProcessing (Android 9+)
    private static int session;

    static boolean on(Context c) { return c.getSharedPreferences("player", Context.MODE_PRIVATE).getBoolean(PREF, false); }

    static void set(Context c, boolean on) {
        c.getSharedPreferences("player", Context.MODE_PRIVATE).edit().putBoolean(PREF, on).apply();
        Log.i(TAG, "clear dialogue " + (on ? "on" : "off"));
        if (session != 0) attach(c, session);
    }

    /** The player's audio session, at start and whenever it changes; 0 when the player goes. */
    static synchronized void attach(Context c, int audioSession) {
        session = audioSession;
        if (audioSession == 0 || !on(c)) { release(); return; }
        try {
            if (android.os.Build.VERSION.SDK_INT < 28) { Log.w(TAG, "clear dialogue needs Android 9"); return; }
            if (fx == null || sessionOf != audioSession) {
                release();
                fx = build(audioSession);
                sessionOf = audioSession;
            }
            fx.setEnabled(true);
            Log.i(TAG, "clear dialogue on session " + audioSession + ", enabled " + fx.getEnabled());
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            Log.w(TAG, "clear dialogue unavailable on this TV: " + e);
            release();
        }
    }

    @androidx.annotation.RequiresApi(28)
    private static DynamicsProcessing build(int audioSession) {
                DynamicsProcessing.Config.Builder b = new DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                        true, EDGES.length, false, 0, false, 0, true);
                DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, EDGES.length);
                for (int i = 0; i < EDGES.length; i++) eq.setBand(i, new DynamicsProcessing.EqBand(true, EDGES[i], GAINS[i]));
                b.setPreEqAllChannelsTo(eq);
                // attack 1 ms, release 60 ms, ratio 4, threshold -14 dB, then +4 dB: loud bangs held down, speech lifted
                b.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 4f, -14f, 4f));
                return new DynamicsProcessing(0, audioSession, b.build());
    }

    private static int sessionOf;

    static synchronized void release() {
        if (fx != null) {
            try { fx.setEnabled(false); fx.release(); } catch (RuntimeException ignored) { }
            Log.i(TAG, "clear dialogue released");
        }
        fx = null;
        sessionOf = 0;
    }
}
