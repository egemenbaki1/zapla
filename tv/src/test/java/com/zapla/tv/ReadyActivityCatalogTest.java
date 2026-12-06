package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.util.Locale;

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

    @Test public void seriesBadgeAndMetaReflectInProgressFirstEpisode() {
        Locale prev = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr"));
            assertEquals("BAŞLA · 1x1", ReadyActivity.seriesBadgeText(false, 0, 7, false, "1x1"));
            assertEquals("henüz izlenmedi", ReadyActivity.seriesMetaText(false, 0, 7, false, "1x1"));
            assertEquals("DEVAM ET · 1x1", ReadyActivity.seriesBadgeText(false, 0, 7, true, "1x1"));
            assertEquals("izleniyor · 1x1", ReadyActivity.seriesMetaText(false, 0, 7, true, "1x1"));
            assertEquals("2/7 · SIRADAKİ 1x3", ReadyActivity.seriesBadgeText(false, 2, 7, true, "1x3"));
            assertEquals("2 / 7 bölüm izlendi", ReadyActivity.seriesMetaText(false, 2, 7, true, "1x3"));
            assertEquals("TÜMÜ İZLENDİ ✓", ReadyActivity.seriesBadgeText(true, 7, 7, true, ""));
            assertEquals("tüm bölümler izlendi", ReadyActivity.seriesMetaText(true, 7, 7, true, ""));
        } finally {
            Locale.setDefault(prev);
        }
    }
}
