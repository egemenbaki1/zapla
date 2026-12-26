package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class SubShiftTest {
    /** Remembers the time of every sample. */
    static final class Times implements TrackOutput {
        final List<Long> times = new ArrayList<>();
        @Override public void format(Format format) { }
        @Override public int sampleData(DataReader input, int length, boolean allowEndOfInput, int part) { return length; }
        @Override public void sampleData(ParsableByteArray data, int length, int part) { }
        @Override public void sampleMetadata(long timeUs, int flags, int size, int offset, CryptoData c) { times.add(timeUs); }
    }

    /** A pretend file with one video and one subtitle track, each writing a sample at 10 s. */
    static final class TwoTracks implements Extractor {
        @Override public boolean sniff(ExtractorInput input) { return true; }
        @Override public void init(ExtractorOutput o) {
            o.track(0, C.TRACK_TYPE_VIDEO).sampleMetadata(10_000_000, 0, 0, 0, null);
            o.track(1, C.TRACK_TYPE_TEXT).sampleMetadata(10_000_000, 0, 0, 0, null);
            o.track(2, C.TRACK_TYPE_TEXT).sampleMetadata(500_000, 0, 0, 0, null);
            o.endTracks();
        }
        @Override public int read(ExtractorInput input, PositionHolder p) { return RESULT_END_OF_INPUT; }
        @Override public void seek(long position, long timeUs) { }
        @Override public void release() { }
    }

    static final class Out implements ExtractorOutput {
        final Times video = new Times(), text = new Times(), text2 = new Times();
        @Override public TrackOutput track(int id, int type) { return id == 0 ? video : id == 1 ? text : text2; }
        @Override public void endTracks() { }
        @Override public void seekMap(SeekMap seekMap) { }
    }

    private static Out run(long offsetUs) {
        Extractor e = new SubShift(() -> new Extractor[]{new TwoTracks()}, offsetUs).createExtractors()[0];
        Out o = new Out();
        e.init(o);
        return o;
    }

    @Test public void subtitlesMoveVideoStays() {
        Out o = run(1_500_000);
        assertEquals(Long.valueOf(10_000_000), o.video.times.get(0));
        assertEquals(Long.valueOf(11_500_000), o.text.times.get(0));
    }

    @Test public void earlierNeverGoesBelowZero() {
        Out o = run(-2_000_000);
        assertEquals(Long.valueOf(8_000_000), o.text.times.get(0));
        assertEquals(Long.valueOf(0), o.text2.times.get(0));
    }

    @Test public void noDelayLeavesTheTimesAlone() {   // still wrapped: the lines are noted for auto sync
        TwoTracks t = new TwoTracks();
        assertSame(t, new SubShift(() -> new Extractor[]{t}, 0).createExtractors()[0].getUnderlyingImplementation());
        Out o = run(0);
        assertEquals(Long.valueOf(10_000_000), o.video.times.get(0));
        assertEquals(Long.valueOf(10_000_000), o.text.times.get(0));
    }
}
