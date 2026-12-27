package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NoEmptyTracksTest {
    @Test public void unknownTracksKeepTheMenu() { assertFalse(NoEmptyTracks.nothingToChoose(false, false, false)); }
    @Test public void videoOnlyHidesIt() { assertTrue(NoEmptyTracks.nothingToChoose(true, false, false)); }
    @Test public void soundOrSubtitlesKeepIt() {
        assertFalse(NoEmptyTracks.nothingToChoose(true, true, false));
        assertFalse(NoEmptyTracks.nothingToChoose(true, false, true));
    }
}
