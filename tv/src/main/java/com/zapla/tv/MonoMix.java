package com.zapla.tv;

import android.content.Context;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;

/**
 * Mono sound: every channel carries the mix of all of them. For a viewer who hears with one ear (or one working
 * hearing aid), a film's voices or music panned to the other side are otherwise lost. A setting of the TV, off by
 * default, like clear dialogue; it changes the sound at once. Works on decoded (PCM) sound; a Dolby stream passed
 * through to the TV or receiver as it is does not go through here.
 */
@OptIn(markerClass = UnstableApi.class)
final class MonoMix extends BaseAudioProcessor {
    static final String PREF = "mono";
    /** Read on the playback thread. */
    static volatile boolean on;

    static boolean on(Context c) { return c.getSharedPreferences("player", Context.MODE_PRIVATE).getBoolean(PREF, false); }

    static void set(Context c, boolean v) {
        c.getSharedPreferences("player", Context.MODE_PRIVATE).edit().putBoolean(PREF, v).apply();
        on = v;
    }

    /** Takes the setting into the processor, when a player is made. */
    static void load(Context c) { on = on(c); }

    @Override protected AudioFormat onConfigure(AudioFormat in) throws UnhandledAudioFormatException {
        if (BuildConfig.DEBUG) android.util.Log.i("ZaplaMono", "configure: " + in);
        // the sink hands over 16-bit sound; anything else passes by untouched rather than failing playback
        if (in.encoding != C.ENCODING_PCM_16BIT) return AudioFormat.NOT_SET;
        // active for every 16-bit sound of two or more channels, so it can be turned on and off while playing
        if (in.channelCount < 2) return AudioFormat.NOT_SET;
        return in;   // the weights follow the new format at flush, when the old frames are gone
    }

    private float[] weights = weights(2);
    /** How much of the mono mix is in the output now: moves to 1 or 0 over about 10 ms, so a switch does not click. */
    private float share = -1;

    @Override public void queueInput(ByteBuffer input) {
        int channels = inputAudioFormat.channelCount;
        int frameBytes = channels * 2;
        int frames = input.remaining() / frameBytes;
        ByteBuffer out = replaceOutputBuffer(frames * frameBytes);
        if (weights.length != channels) weights = weights(channels);   // never mix with another layout's weights
        boolean want = on;
        if (share < 0) share = want ? 1 : 0;
        float target = want ? 1 : 0, step = 1f / Math.max(1, inputAudioFormat.sampleRate / 100);
        short[] frame = new short[channels];
        for (int f = 0; f < frames; f++) {
            for (int ch = 0; ch < channels; ch++) frame[ch] = input.getShort();
            if (BuildConfig.DEBUG && frame[0] != frame[1]) differing++;
            if (share != target) share = share < target ? Math.min(target, share + step) : Math.max(target, share - step);
            if (share > 0) {
                float m = mixF(frame, weights);
                for (int ch = 0; ch < channels; ch++) out.putShort(clip(share * m + (1 - share) * frame[ch]));
                if (BuildConfig.DEBUG && share == 1 && frame[0] != frame[1]) evened++;
            } else {
                for (int ch = 0; ch < channels; ch++) out.putShort(frame[ch]);
            }
        }
        input.position(input.limit());
        out.flip();
        if (BuildConfig.DEBUG && (seen += frames) > inputAudioFormat.sampleRate * 5L) {   // every 5 s of sound: what was done
            android.util.Log.i("ZaplaMono", channels + " ch, on " + on + ": " + differing + " frames with different channels, " + evened + " made equal");
            seen = differing = evened = 0;
        }
    }

    @Override protected void onFlush() { weights = weights(inputAudioFormat.channelCount); }

    @Override protected void onReset() { share = -1; }

    private long seen, differing, evened;   // debug measurement only

    /**
     * The share of each channel in the mono mix, in Android's channel order (front left, front right, centre, LFE,
     * back left, back right, side left, side right): the usual downmix, so dialogue in the centre keeps its weight
     * and the bass channel is left out, as a stereo TV would.
     */
    static float[] shares(int channels) {
        final float F = 0.5f, C = 0.707f, S = 0.35f;
        switch (channels) {
            case 2: return new float[]{F, F};
            case 3: return new float[]{F, F, C};                          // L R C
            case 4: return new float[]{F, F, S, S};                       // quad: L R BL BR
            case 5: return new float[]{F, F, C, S, S};                    // L R C BL BR
            case 6: return new float[]{F, F, C, 0, S, S};                 // 5.1: L R C LFE BL BR
            case 7: return new float[]{F, F, C, 0, S, S, S};              // 6.1
            case 8: return new float[]{F, F, C, 0, S, S, S, S};           // 7.1: + SL SR
            default: { float[] w = new float[channels]; java.util.Arrays.fill(w, 1f / channels); return w; }
        }
    }

    /** The shares scaled to add up to 1, so even the loudest scene stays in range (5.1 adds up to 2.4 unscaled). */
    static float[] weights(int channels) {
        float[] w = shares(channels);
        float sum = 0;
        for (float x : w) sum += x;
        if (sum > 1) for (int i = 0; i < w.length; i++) w[i] /= sum;
        return w;
    }

    static float mixF(short[] frame, float[] w) {
        float sum = 0;
        for (int i = 0; i < frame.length; i++) sum += frame[i] * w[i];
        return sum;
    }

    static short clip(float v) { return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(v))); }

    /** The stereo mono mix (kept for the tests): the average of the two. */
    static short mix(short[] frame) { return clip(mixF(frame, weights(frame.length))); }

    /**
     * Whether a sound of this kind goes to the TV or receiver as it is (Dolby, DTS over HDMI), where mono cannot reach it.
     */
    static boolean passedThrough(Context c, @androidx.annotation.Nullable String mime) {
        if (mime == null) return false;
        int enc = androidx.media3.common.MimeTypes.getEncoding(mime, null);
        if (enc == C.ENCODING_INVALID || enc == C.ENCODING_PCM_16BIT) return false;
        @SuppressWarnings("deprecation")
        androidx.media3.exoplayer.audio.AudioCapabilities caps = androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(c);
        return caps.supportsEncoding(enc);
    }
}
