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

    @Test public void systemCaptionStyleOnlyWhenChosenThere() {
        assertTrue(SystemA11y.useSystemStyle(true, 3, false));
        assertFalse(SystemA11y.useSystemStyle(true, 0, false));    // the default preset: Zapla's look
        assertFalse(SystemA11y.useSystemStyle(false, 3, false));   // captions off
        assertFalse(SystemA11y.useSystemStyle(true, 3, true));     // the viewer picked a Zapla look on the phone
    }

    @Test public void captionsTurnedOnDuringPlaybackBringSubtitlesBackUnlessTheViewerTurnedThemOff() {
        TrackSelectionParameters off = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build();
        TrackSelectionParameters on = SystemA11y.changed(off.buildUpon(), true, false).build();
        assertFalse(on.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertTrue((on.preferredTextRoleFlags & C.ROLE_FLAG_CAPTION) != 0);
        assertTrue(SystemA11y.changed(off.buildUpon(), true, true).build().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));   // their choice stays
        TrackSelectionParameters back = SystemA11y.changed(on.buildUpon(), false, false).build();
        assertEquals(0, back.preferredTextRoleFlags);
        assertFalse(back.selectUndeterminedTextLanguage);
    }

    @Test public void audioDescriptionTurnedOnOrOffDuringPlayback() {
        TrackSelectionParameters on = SystemA11y.describeChanged(TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT.buildUpon(), true).build();
        assertEquals(C.ROLE_FLAG_DESCRIBES_VIDEO, on.preferredAudioRoleFlags);
        assertEquals(0, SystemA11y.describeChanged(on.buildUpon(), false).build().preferredAudioRoleFlags);
    }
}
