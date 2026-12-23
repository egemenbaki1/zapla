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
 * files are shifted by {@link Subs#shift} instead.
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
        if (offsetUs == 0) return es;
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

    /** A subtitle track whose samples are stamped {@code offsetUs} later. */
    static final class Output implements TrackOutput {
        private final TrackOutput t;
        private final long offsetUs;

        Output(TrackOutput t, long offsetUs) { this.t = t; this.offsetUs = offsetUs; }

        @Override public void format(@NonNull Format format) { t.format(format); }

        @Override public int sampleData(@NonNull DataReader input, int length, boolean allowEndOfInput, int sampleDataPart) throws IOException {
            return t.sampleData(input, length, allowEndOfInput, sampleDataPart);
        }

        @Override public void sampleData(@NonNull ParsableByteArray data, int length, int sampleDataPart) {
            t.sampleData(data, length, sampleDataPart);
        }

        @Override public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData cryptoData) {
            t.sampleMetadata(Math.max(0, timeUs + offsetUs), flags, size, offset, cryptoData);
        }
    }
}
