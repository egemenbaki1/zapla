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
        if (in.encoding != C.ENCODING_PCM_16BIT) throw new UnhandledAudioFormatException(in);
        // active for every 16-bit sound of two or more channels, so it can be turned on and off while playing
        return in.channelCount >= 2 ? in : AudioFormat.NOT_SET;
    }

    @Override public void queueInput(ByteBuffer input) {
        int channels = inputAudioFormat.channelCount;
        int frameBytes = channels * 2;
        int frames = input.remaining() / frameBytes;
        ByteBuffer out = replaceOutputBuffer(frames * frameBytes);
        short[] frame = new short[channels];
        for (int f = 0; f < frames; f++) {
            for (int ch = 0; ch < channels; ch++) frame[ch] = input.getShort();
            if (BuildConfig.DEBUG && frame[0] != frame[1]) differing++;
            if (on) {
                short m = mix(frame);
                for (int ch = 0; ch < channels; ch++) out.putShort(m);
                if (BuildConfig.DEBUG && frame[0] != frame[1]) evened++;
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

    private long seen, differing, evened;   // debug measurement only

    /** The average of the channels (no clipping: an average never leaves the 16-bit range). */
    static short mix(short[] frame) {
        int sum = 0;
        for (short s : frame) sum += s;
        return (short) (sum / frame.length);
    }
}
