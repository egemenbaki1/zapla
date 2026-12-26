package com.zapla.tv;

import android.content.Context;
import android.os.Handler;

import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;

import java.util.ArrayList;

/**
 * Audio delay (lip sync) for Bluetooth headphones, hearing aids and soundbars, which play sound late: Kodi, VLC and MX
 * Player have it, ExoPlayer does not. The audio renderer is the player's clock and the picture follows that clock, so
 * moving the clock by the delay moves the picture against the sound, without touching the sound itself.
 * A positive delay plays the sound later (the picture runs ahead by that much); a negative one brings it earlier, which
 * is what late Bluetooth sound needs.
 */
@UnstableApi
final class AudioDelay {
    static final long MAX_MS = 3000;
    /** Read by the renderer on the playback thread. */
    static volatile long offsetUs;
    /** The sound's own position at the last clock reading (for the debug check of the picture against it). */
    static volatile long soundUs = -1;

    private AudioDelay() { }

    static long clamp(long ms) { return Math.max(-MAX_MS, Math.min(MAX_MS, ms)); }

    /** The clock the picture follows, from the sound's own position. */
    static long clock(long audioPositionUs, long offsetUs) { return audioPositionUs + offsetUs; }

    static final class Renderer extends MediaCodecAudioRenderer {
        Renderer(Context c, MediaCodecSelector s, boolean fallback, @Nullable Handler h, @Nullable AudioRendererEventListener l, AudioSink sink) {
            super(c, s, fallback, h, l, sink);
        }

        @Override public long getPositionUs() {
            long p = super.getPositionUs();
            soundUs = p;
            return clock(p, offsetUs);
        }
    }

    /** Renderers as usual, with the default audio renderer replaced by the one above. */
    static DefaultRenderersFactory factory(Context c) {
        return new DefaultRenderersFactory(c) {
            /** The usual sound path, with mono sound (MonoMix) in front of it; it passes sound on as it is while off. */
            @Override protected AudioSink buildAudioSink(Context ctx, boolean enableFloatOutput, boolean enableAudioTrackPlaybackParams) {
                return new androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(ctx)
                        .setAudioProcessors(new androidx.media3.common.audio.AudioProcessor[]{new MonoMix()})
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build();
            }
            @Override protected void buildAudioRenderers(Context ctx, int mode, MediaCodecSelector sel, boolean fallback, AudioSink sink,
                                                         Handler h, AudioRendererEventListener l, ArrayList<androidx.media3.exoplayer.Renderer> out) {
                out.add(new Renderer(ctx, sel, fallback, h, l, sink));
                ArrayList<androidx.media3.exoplayer.Renderer> rest = new ArrayList<>();
                super.buildAudioRenderers(ctx, mode, sel, fallback, sink, h, l, rest);
                for (androidx.media3.exoplayer.Renderer r : rest) if (!(r instanceof MediaCodecAudioRenderer)) out.add(r);
            }
        };
    }
}
