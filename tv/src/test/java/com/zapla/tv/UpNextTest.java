package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class UpNextTest {
    private static final Map<String, String> SERIES = new HashMap<>();
    private static final Map<String, Integer> RANK = new HashMap<>();
    static {
        SERIES.put("A2", "A"); SERIES.put("A3", "A"); SERIES.put("B5", "B"); SERIES.put("C1", "C");
        RANK.put("A", 2); RANK.put("B", 0); RANK.put("C", 3); RANK.put("film", 1);
    }
    private static List<String> merge(List<String> partial, List<String> next) {
        return UpNext.merge(partial, next, SERIES::get, t -> RANK.getOrDefault(SERIES.getOrDefault(t, t), 99));
    }

    @Test public void nextEpisodesJoinTheRowByWhenTheSeriesWasWatched() {
        assertEquals(Arrays.asList("B5", "film", "A2", "C1"), merge(Arrays.asList("film", "A2"), Arrays.asList("B5", "C1")));
    }
    @Test public void oneCardPerSeries() {
        assertEquals(Arrays.asList("A2"), merge(Arrays.asList("A2"), Arrays.asList("A3")));
    }
    @Test public void emptyStaysEmpty() {
        assertEquals(0, merge(Arrays.asList(), Arrays.asList()).size());
    }
}
