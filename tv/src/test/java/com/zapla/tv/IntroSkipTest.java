package com.zapla.tv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class IntroSkipTest {
    @Test public void arrowPressesMakeOneSkip() {
        IntroSkip s = new IntroSkip();
        long t = 1_000;
        long pos = 45_000;
        for (int i = 0; i < 9; i++) { s.seeked(pos, pos + 10_000, t); pos += 10_000; t += 600; }   // nine presses of +10 s
        assertNull(s.done(t + 1_000));   // still pressing, as far as it knows
        assertArrayEquals(new long[]{45_000, 135_000}, s.done(t + 5_000));
        assertNull(s.done(t + 6_000));   // reported once
    }

    @Test public void overshootThenBackIsStillOneSkip() {
        IntroSkip s = new IntroSkip();
        s.seeked(60_000, 160_000, 0);
        s.seeked(160_000, 150_000, 1_500);   // back 10 s
        assertArrayEquals(new long[]{60_000, 150_000}, s.done(10_000));
    }

    @Test public void notAnIntro() {
        assertFalse(IntroSkip.learnable(0, 10_000));   // a short nudge
        assertFalse(IntroSkip.learnable(30_000, 30_000 + 4 * 60_000));   // jumping far ahead
        assertFalse(IntroSkip.learnable(20 * 60_000, 21 * 60_000));   // the middle of the episode
        assertFalse(IntroSkip.learnable(90_000, 30_000));   // back
        assertTrue(IntroSkip.learnable(70_000, 160_000));
    }

    @Test public void offeredAroundTheIntro() {
        long[] span = {60_000, 150_000};
        assertFalse(IntroSkip.offer(span, 40_000));
        assertTrue(IntroSkip.offer(span, 52_000));
        assertTrue(IntroSkip.offer(span, 140_000));
        assertFalse(IntroSkip.offer(span, 146_000));
        assertFalse(IntroSkip.offer(null, 60_000));
    }

    @Test public void creditsLearnedFromASkipToTheEnd() {
        long dur = 45 * 60_000L;
        assertTrue(IntroSkip.creditsFrom(dur - 300_000, dur - 10_000, dur) == 300_000);   // 5 min of credits
        assertTrue(IntroSkip.creditsFrom(dur - 300_000, dur - 200_000, dur) < 0);   // stopped before the end: not the credits
        assertTrue(IntroSkip.creditsFrom(dur - 20 * 60_000, dur - 5_000, dur) < 0);   // too far from the end
        assertTrue(IntroSkip.creditsFrom(dur - 10_000, dur - 2_000, dur) < 0);   // already at the end
        assertTrue(IntroSkip.cardWindow(-1) == IntroSkip.CREDITS_DEFAULT_MS);
        assertTrue(IntroSkip.cardWindow(300_000) == 305_000);
    }
}
