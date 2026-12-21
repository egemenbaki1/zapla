package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WatchingTest {
    @Test public void countsDownAtFirst() { assertFalse(Watching.shouldAsk(0, 60_000)); }
    @Test public void countsDownForTwoAutoEpisodes() { assertFalse(Watching.shouldAsk(2, 90 * 60_000L)); }
    @Test public void asksAfterThreeAutoEpisodes() { assertTrue(Watching.shouldAsk(3, 60_000)); }
    @Test public void asksAfterTwoIdleHours() { assertTrue(Watching.shouldAsk(0, 2 * 60 * 60_000L)); }
}
