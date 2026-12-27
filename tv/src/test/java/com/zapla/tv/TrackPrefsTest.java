package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackPrefsTest {
    @Test public void turkishByDefault() {
        assertEquals("tr", TrackPrefs.audioLanguage(null));
        assertEquals("tr", TrackPrefs.textLanguage(null));
        assertFalse(TrackPrefs.textOff(null));
    }

    @Test public void savedChoiceWins() {
        assertEquals("en", TrackPrefs.audioLanguage("en"));
        assertEquals("en", TrackPrefs.textLanguage("en"));
    }

    @Test public void subtitlesOffStaysOff() {
        assertTrue(TrackPrefs.textOff(TrackPrefs.OFF));
        assertEquals("tr", TrackPrefs.textLanguage(TrackPrefs.OFF));
    }

    @Test public void sameLanguageAcrossCodes() {
        assertTrue(TrackPrefs.sameLanguage("tr", "tur"));
        assertTrue(TrackPrefs.sameLanguage("tr-TR", "tr"));
        assertFalse(TrackPrefs.sameLanguage("tr", "en"));
        assertFalse(TrackPrefs.sameLanguage("und", "und"));
        assertFalse(TrackPrefs.sameLanguage(null, "tr"));
    }
}
