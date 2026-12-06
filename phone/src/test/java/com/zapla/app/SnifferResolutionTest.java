package com.zapla.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SnifferResolutionTest {
    @Test public void picksHighestResolution() {
        String m3u8 = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\nlow.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\nhigh.m3u8\n";
        assertEquals(1080, Sniffer.maxResolution(m3u8));
    }

    @Test public void noResolutionIsZero() {
        assertEquals(0, Sniffer.maxResolution("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\na.m3u8\n"));
    }

    /** Bozuk/kötü niyetli liste: 10+ haneli yükseklik int'e sığmaz; çökmemeli. */
    @Test public void hugeResolutionDoesNotThrow() {
        String m3u8 = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1920x1080\nok.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2,RESOLUTION=1x99999999999\nbad.m3u8\n";
        int best = Sniffer.maxResolution(m3u8);
        assertTrue(best >= 1080);
    }
}
