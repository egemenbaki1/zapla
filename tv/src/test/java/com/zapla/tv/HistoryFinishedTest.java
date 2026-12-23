package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HistoryFinishedTest {
    private static final long MIN = 60_000L;

    @Test public void shortClipIsNotWatchedAfterOneMinute() { assertFalse(History.finished(MIN, 4 * MIN)); }
    @Test public void shortClipAtNinetyPercent() { assertTrue(History.finished(216_000, 4 * MIN)); }
    @Test public void episodeInTheCredits() { assertTrue(History.finished(43 * MIN + 30_000, 45 * MIN)); }
    @Test public void episodeHalfway() { assertFalse(History.finished(22 * MIN, 45 * MIN)); }
    @Test public void filmAtNinetyPercent() { assertTrue(History.finished(108 * MIN, 120 * MIN)); }
    @Test public void unknownLength() { assertFalse(History.finished(10 * MIN, 0)); }
}
