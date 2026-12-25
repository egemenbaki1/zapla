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

    // learned credits (IntroSkip): a 45 min episode whose credits begin 5 min before the end
    @Test public void learnedCreditsHaveBegun() { assertTrue(History.finished(40 * MIN, 45 * MIN, 5 * MIN)); }
    @Test public void justBeforeLearnedCredits() { assertTrue(History.finished(40 * MIN - 8_000, 45 * MIN, 5 * MIN)); }
    @Test public void wellBeforeLearnedCredits() { assertFalse(History.finished(39 * MIN, 45 * MIN, 5 * MIN)); }
    @Test public void sameMomentWithoutLearning() { assertFalse(History.finished(40 * MIN, 45 * MIN, -1)); }
    @Test public void implausibleCreditsAreIgnored() { assertFalse(History.finished(30 * MIN, 45 * MIN, 15 * MIN)); }
    @Test public void shortVideoIgnoresCredits() { assertFalse(History.finished(4 * MIN, 8 * MIN, 4 * MIN)); }
}
