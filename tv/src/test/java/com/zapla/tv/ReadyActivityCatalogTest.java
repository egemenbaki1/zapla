package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class ReadyActivityCatalogTest {
    @Test public void seriesKindOpensSeriesSection() {
        int home = ReadyActivity.sectionForKind(null);
        int series = ReadyActivity.sectionForKind("series");
        assertNotEquals(home, series);
    }

    @Test public void filmAndOtherKindsOpenFilmsSection() {
        int home = ReadyActivity.sectionForKind(null);
        int series = ReadyActivity.sectionForKind("series");
        int film = ReadyActivity.sectionForKind("film");
        int other = ReadyActivity.sectionForKind("other");
        assertNotEquals(home, film);
        assertNotEquals(series, film);
        assertEquals(film, other);
    }

    @Test public void unknownOrMissingKindFallsBackToHome() {
        int home = ReadyActivity.sectionForKind(null);
        assertEquals(home, ReadyActivity.sectionForKind(""));
        assertEquals(home, ReadyActivity.sectionForKind("bogus"));
    }
}
