package com.zapla.tv;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Home's single "Continue watching" row, as Infuse and Netflix do it: one card per series, the half-watched episode or,
 * once it is finished, the next one; films and other videos as they are. Ordered by when each was last watched.
 */
final class UpNext {
    private UpNext() { }

    /**
     * @param partial half-watched items, newest first (at most one per series already)
     * @param next    next episodes of series whose last episode is finished
     * @param series  series key of an item, or null for a film / other video
     * @param rank    position of an item's series (or of the item) in the watch history, 0 = newest
     */
    static <T> List<T> merge(List<T> partial, List<T> next, Function<T, String> series, Function<T, Integer> rank) {
        List<T> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (T t : partial) {
            String s = series.apply(t);
            if (s == null || seen.add(s)) out.add(t);
        }
        for (T t : next) {
            String s = series.apply(t);
            if (s == null || seen.add(s)) out.add(t);
        }
        Map<T, Integer> r = new HashMap<>();
        for (T t : out) r.put(t, rank.apply(t));
        out.sort((a, b) -> Integer.compare(r.get(a), r.get(b)));   // stable: equal ranks keep their order
        return out;
    }
}
