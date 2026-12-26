package com.zapla.tv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

public class EmbeddedCuesTest {
    @Before public void reset() { EmbeddedCues.clear(); EmbeddedCues.video("http://x/film.mkv"); }

    private static void put(String id, long ms, String text) {
        byte[] b = ("xx" + text + "yy").getBytes(StandardCharsets.UTF_8);
        EmbeddedCues.sample(id, ms * 1000, b, 2, b.length - 4);
    }

    @Test public void mkvHeadersGiveTheEnd() {
        assertEquals(2500, EmbeddedCues.durationMs("1\n00:00:00,000 --> 00:00:02,500\nHello"));
        assertEquals(61_250, EmbeddedCues.durationMs("1\n00:00:00,000 --> 00:01:01,250\nHi"));
        assertEquals(3420, EmbeddedCues.durationMs("Dialogue: 0:00:00:00,0:00:03:42,Default,,0,0,0,,Merhaba"));
        assertEquals(0, EmbeddedCues.durationMs("Just text"));
    }

    @Test public void linesWithAndWithoutEnds() {
        put("3", 10_000, "1\n00:00:00,000 --> 00:00:02,000\nOne");
        put("3", 15_000, "Two");          // no end: until the next line
        put("3", 17_000, "Three");
        put("3", 40_000, "Four");         // no next close by: capped
        List<long[]> c = EmbeddedCues.between("3", 0, 60_000);
        assertEquals(4, c.size());
        assertArrayEquals(new long[]{10_000, 12_000}, c.get(0));
        assertArrayEquals(new long[]{15_000, 17_000}, c.get(1));
        assertArrayEquals(new long[]{17_000, 17_000 + EmbeddedCues.MAX_MS}, c.get(2));
        assertArrayEquals(new long[]{40_000, 40_000 + EmbeddedCues.DEFAULT_MS}, c.get(3));
    }

    @Test public void emptySampleEndsTheLineBefore() {
        put("1", 5_000, "Hello there");
        put("1", 6_200, "");
        put("1", 9_000, "Next");
        List<long[]> c = EmbeddedCues.between("1", 0, 20_000);
        assertEquals(2, c.size());
        assertArrayEquals(new long[]{5_000, 6_200}, c.get(0));
    }

    @Test public void anEndMarkerAfterASeekDoesNotStretchALine() {
        put("1", 59_000, "Before the seek");
        put("1", 600_000, "");                 // first thing read after a seek to 10:00
        List<long[]> c = EmbeddedCues.between("1", 0, 700_000);
        assertEquals(1, c.size());
        assertArrayEquals(new long[]{59_000, 59_000 + EmbeddedCues.DEFAULT_MS}, c.get(0));
        EmbeddedCues.cue("1", 70_000_000, Long.MIN_VALUE + 1, true);
        EmbeddedCues.cue("1", 900_000_000, 0, false);
        assertArrayEquals(new long[]{70_000, 70_000 + EmbeddedCues.DEFAULT_MS}, EmbeddedCues.between("1", 65_000, 80_000).get(0));
    }

    @Test public void playerIdsWithASourcePrefixMatch() {
        put("3", 1_000, "A line");
        assertEquals(1, EmbeddedCues.between("0:3", 0, 5_000).size());
        assertArrayEquals(new long[]{1_000, 1_000}, EmbeddedCues.span("0:3"));
        assertNull(EmbeddedCues.span("0:4"));
    }

    @Test public void tracksAreKeptApartAndANewVideoForgets() {
        put("3", 1_000, "Turkish");
        put("4", 1_000, "English");
        put("4", 2_000, "English 2");
        assertEquals(1, EmbeddedCues.between("3", 0, 9_000).size());
        assertEquals(2, EmbeddedCues.between("4", 0, 9_000).size());
        EmbeddedCues.video("http://x/film.mkv");   // same video (a reload for a delay): kept
        assertEquals(2, EmbeddedCues.between("4", 0, 9_000).size());
        EmbeddedCues.video("http://x/other.mkv");
        assertTrue(EmbeddedCues.between("4", 0, 9_000).isEmpty());
    }

    @Test public void blankKnowsHeadersFromWords() {
        assertTrue(EmbeddedCues.blank(""));
        assertTrue(EmbeddedCues.blank("1\n00:00:00,000 --> 00:00:02,000\n"));
        assertFalse(EmbeddedCues.blank("1\n00:00:00,000 --> 00:00:02,000\nSelam"));
        assertFalse(EmbeddedCues.blank("2"));
    }
}
