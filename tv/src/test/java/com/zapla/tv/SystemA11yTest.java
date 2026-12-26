package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionParameters;
import org.junit.Test;

public class SystemA11yTest {
    @Test public void sameLanguageSubtitlesStayWhenCaptionsAreOn() {
        assertTrue(SystemA11y.dropSameLanguage(false, false));
        assertFalse(SystemA11y.dropSameLanguage(true, false));
        assertFalse(SystemA11y.dropSameLanguage(false, true));
    }

    @Test public void describedSoundtrackAndSoundSubtitlesPreferred() {
        TrackSelectionParameters p = SystemA11y.apply(TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT.buildUpon(), true, true).build();
        assertEquals(C.ROLE_FLAG_DESCRIBES_VIDEO, p.preferredAudioRoleFlags);
        assertTrue((p.preferredTextRoleFlags & C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0);
        assertTrue(p.selectUndeterminedTextLanguage);
    }

    @Test public void nothingChangesWhenBothAreOff() {
        TrackSelectionParameters p = SystemA11y.apply(TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT.buildUpon(), false, false).build();
        assertEquals(TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT, p);
    }
}
