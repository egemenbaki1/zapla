package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class SpokenSubsTest {
    @Test public void linesJoinedAndCleaned() {
        assertEquals("Nereye gidiyorsun? Eve.", SpokenSubs.line(Arrays.asList("- Nereye gidiyorsun?\n- Eve.")));
        assertEquals("Merhaba dünya", SpokenSubs.line(Arrays.asList("Merhaba", "dünya")));
    }

    @Test public void markupAndMusicDropped() {
        assertEquals("Seni seviyorum", SpokenSubs.line(Arrays.asList("<i>Seni</i> {\\an8}seviyorum")));
        assertEquals("", SpokenSubs.line(Arrays.asList("♪ ♪")));
    }

    @Test public void soundDescriptionsKept() {   // an SDH line tells a blind viewer what is heard
        assertEquals("[kapı çalar] Kim o?", SpokenSubs.line(Arrays.asList("[kapı çalar]\nKim o?")));
    }

    @Test public void nothingOnScreenIsEmpty() {
        assertEquals("", SpokenSubs.line(Collections.<CharSequence>emptyList()));
        assertEquals("", SpokenSubs.line(Arrays.asList((CharSequence) null)));
    }

    @Test public void overlappingLinesReadOnce() {   // A at 1–5 s, B at 3–6 s: A, then B, then nothing
        assertEquals("A satırı", SpokenSubs.fresh(Collections.<String>emptyList(), Arrays.asList("A satırı")));
        assertEquals("B satırı", SpokenSubs.fresh(Arrays.asList("A satırı"), Arrays.asList("A satırı", "B satırı")));
        assertEquals("", SpokenSubs.fresh(Arrays.asList("A satırı", "B satırı"), Arrays.asList("B satırı")));
    }

    @Test public void rollUpReadsOnlyNewWords() {
        assertEquals("dünya", SpokenSubs.fresh(Arrays.asList("Merhaba"), Arrays.asList("Merhaba dünya")));
    }

    @Test public void hashtagsKept() {
        assertEquals("#1 numara", SpokenSubs.clean("#1 numara"));
    }
}
