package com.zapla.tv;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;

import java.io.IOException;

/**
 * Subtitle delay for tracks inside the video file (MKV, MP4): every subtitle sample is stamped {@code offsetUs}
 * later (or earlier, when negative) as it is read from the file. Video and sound are untouched. Separate subtitle
 * files are shifted by {@link Subs#shift} instead. Every subtitle sample is also noted, as written in the file, in
 * {@link EmbeddedCues} for auto sync.
 */
@UnstableApi
final class SubShift implements ExtractorsFactory {
    private final ExtractorsFactory base;
    private final long offsetUs;

    SubShift(ExtractorsFactory base, long offsetUs) {
        this.base = base;
        this.offsetUs = offsetUs;
    }

    @NonNull @Override public Extractor[] createExtractors() {
        Extractor[] es = base.createExtractors();
        Extractor[] out = new Extractor[es.length];
        for (int i = 0; i < es.length; i++) out[i] = new Shifted(es[i], offsetUs);
        return out;
    }

    private static final class Shifted implements Extractor {
        private final Extractor e;
        private final long offsetUs;

        Shifted(Extractor e, long offsetUs) { this.e = e; this.offsetUs = offsetUs; }

        @Override public boolean sniff(@NonNull ExtractorInput input) throws IOException { return e.sniff(input); }

        @Override public void init(@NonNull ExtractorOutput output) {
            e.init(new ExtractorOutput() {
                @NonNull @Override public TrackOutput track(int id, int type) {
                    TrackOutput t = output.track(id, type);
                    return type == C.TRACK_TYPE_TEXT ? new Output(t, offsetUs) : t;
                }
                @Override public void endTracks() { output.endTracks(); }
                @Override public void seekMap(@NonNull SeekMap seekMap) { output.seekMap(seekMap); }
            });
        }

        @Override public int read(@NonNull ExtractorInput input, @NonNull PositionHolder seekPosition) throws IOException {
            return e.read(input, seekPosition);
        }

        @Override public void seek(long position, long timeUs) { e.seek(position, timeUs); }
        @Override public void release() { e.release(); }
        @NonNull @Override public Extractor getUnderlyingImplementation() { return e.getUnderlyingImplementation(); }
    }

    /** A subtitle track whose samples are stamped {@code offsetUs} later, and noted (unshifted) for auto sync. */
    static final class Output implements TrackOutput {
        private final TrackOutput t;
        private final long offsetUs;
        private String id, mime;
        /** Bytes given since the last whole sample: the reader hands a sample's bytes first, then its time. */
        private byte[] pending = new byte[256];
        private int count;
        private static final int MAX_PENDING = 64 * 1024;   // text lines are small; anything bigger is not noted

        Output(TrackOutput t, long offsetUs) { this.t = t; this.offsetUs = offsetUs; }

        @Override public void format(@NonNull Format format) {
            id = format.id;
            mime = format.sampleMimeType;
            // only text is noted: picture subtitles (PGS, VobSub, DVB) and closed captions are not lines to match
            String src = androidx.media3.common.MimeTypes.APPLICATION_MEDIA3_CUES.equals(mime) ? format.codecs : mime;
            text = src != null && TEXT.contains(src);
            t.format(format);
        }

        private boolean text;
        private static final java.util.Set<String> TEXT = new java.util.HashSet<>(java.util.Arrays.asList(
                androidx.media3.common.MimeTypes.APPLICATION_SUBRIP, androidx.media3.common.MimeTypes.TEXT_SSA,
                androidx.media3.common.MimeTypes.TEXT_VTT, androidx.media3.common.MimeTypes.APPLICATION_TX3G,
                androidx.media3.common.MimeTypes.APPLICATION_TTML, androidx.media3.common.MimeTypes.APPLICATION_MP4VTT));

        @Override public int sampleData(@NonNull DataReader input, int length, boolean allowEndOfInput, int sampleDataPart) throws IOException {
            byte[] b = new byte[length];
            int n = input.read(b, 0, length);
            if (n == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return C.RESULT_END_OF_INPUT;
                throw new java.io.EOFException();
            }
            keep(b, 0, n);
            t.sampleData(new ParsableByteArray(b, n), n, sampleDataPart);
            return n;
        }

        @Override public void sampleData(@NonNull ParsableByteArray data, int length, int sampleDataPart) {
            keep(data.getData(), data.getPosition(), length);
            t.sampleData(data, length, sampleDataPart);
        }

        private void keep(byte[] b, int from, int n) {
            if (count + n > MAX_PENDING) { count = 0; return; }
            if (count + n > pending.length) pending = java.util.Arrays.copyOf(pending, Math.max(pending.length * 2, count + n));
            System.arraycopy(b, from, pending, count, n);
            count += n;
        }

        @Override public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData cryptoData) {
            int start = count - offset - size;
            if (text && start >= 0 && size > 0) {
                if (androidx.media3.common.MimeTypes.APPLICATION_MEDIA3_CUES.equals(mime)) {
                    // the reader already turned the line into the player's own cues: their duration is in them
                    try {
                        androidx.media3.extractor.text.CuesWithTiming c = new androidx.media3.extractor.text.CueDecoder()
                                .decode(timeUs, java.util.Arrays.copyOfRange(pending, start, start + size));
                        EmbeddedCues.cue(id, c.startTimeUs, c.durationUs, !c.cues.isEmpty());
                    } catch (RuntimeException ignored) { }
                } else EmbeddedCues.sample(id, timeUs, pending, start, size);
            }
            // what follows this sample (offset bytes) belongs to the next one
            if (offset > 0 && offset <= count) System.arraycopy(pending, count - offset, pending, 0, offset);
            count = Math.max(0, Math.min(offset, count));
            t.sampleMetadata(Math.max(0, timeUs + offsetUs), flags, size, offset, cryptoData);
        }
    }
}
