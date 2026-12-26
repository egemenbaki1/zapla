package com.zapla.tv;

import android.content.Context;
import android.os.Build;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.CaptioningManager;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionParameters;

/**
 * The TV's own accessibility settings, which a player should follow without being told twice:
 * Settings › Accessibility › Captions (a deaf or hard-of-hearing viewer wants subtitles on, even in their own language,
 * preferably the ones that also describe sounds, and at the size they chose) and audio description (a blind viewer
 * wants the soundtrack that narrates the picture, Android 13 and later).
 */
final class SystemA11y {
    private SystemA11y() { }

    static boolean captions(Context c) {
        CaptioningManager m = (CaptioningManager) c.getSystemService(Context.CAPTIONING_SERVICE);
        return m != null && m.isEnabled();
    }

    /** The caption size the viewer set (1 = normal). */
    static float captionScale(Context c) {
        CaptioningManager m = (CaptioningManager) c.getSystemService(Context.CAPTIONING_SERVICE);
        return m != null && m.isEnabled() ? Math.max(0.5f, Math.min(2f, m.getFontScale())) : 1f;
    }

    static boolean describe(Context c) {
        if (Build.VERSION.SDK_INT < 33) return false;
        AccessibilityManager m = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return m != null && m.isAudioDescriptionRequested();
    }

    /** Track choice: the described soundtrack first, and subtitles that describe sounds first. */
    static TrackSelectionParameters.Builder apply(TrackSelectionParameters.Builder b, boolean captions, boolean describe) {
        if (describe) b.setPreferredAudioRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO);
        if (captions) b.setPreferredTextRoleFlags(C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND | C.ROLE_FLAG_TRANSCRIBES_DIALOG | C.ROLE_FLAG_CAPTION)
                .setSelectUndeterminedTextLanguage(true);
        return b;
    }

    /** Audio description turned on or off in the TV's settings while a video plays: the described soundtrack first, or not. */
    static TrackSelectionParameters.Builder describeChanged(TrackSelectionParameters.Builder b, boolean describe) {
        return b.setPreferredAudioRoleFlags(describe ? C.ROLE_FLAG_DESCRIBES_VIDEO : 0);
    }

    /**
     * Captions turned on or off in the TV's settings while a video plays. On: the subtitles come on, sound-describing
     * first. Off: back to Zapla's own choice. Either way a choice the viewer made for this series ({@code viewerChose})
     * stays: their subtitles stay off if they turned them off.
     */
    static TrackSelectionParameters.Builder changed(TrackSelectionParameters.Builder b, boolean captions, boolean viewerChose) {
        if (captions) {
            apply(b, true, false);
            if (!viewerChose) b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
        } else b.setPreferredTextRoleFlags(0).setSelectUndeterminedTextLanguage(false);
        return b;
    }

    /**
     * Whether subtitles in the soundtrack's own language are switched off by themselves (Zapla's default: a Turkish
     * viewer of a Turkish film does not want them). Never when the viewer turned captions on, nor after they chose.
     */
    static boolean dropSameLanguage(boolean captions, boolean viewerChose) { return !captions && !viewerChose; }

    /**
     * The subtitle look: the TV's own caption style when captions are on and the viewer picked a preset other than the
     * default there (preset 0), unless they chose one of Zapla's looks from the phone.
     */
    static boolean useSystemStyle(boolean captions, int preset, boolean viewerChoseZaplaLook) {
        return captions && preset != 0 && !viewerChoseZaplaLook;
    }

    /** The TV's caption style to use, or null for Zapla's own look. */
    @androidx.media3.common.util.UnstableApi
    static androidx.media3.ui.CaptionStyleCompat style(Context c, boolean viewerChoseZaplaLook) {
        CaptioningManager m = (CaptioningManager) c.getSystemService(Context.CAPTIONING_SERVICE);
        if (m == null) return null;
        int preset = android.provider.Settings.Secure.getInt(c.getContentResolver(), "accessibility_captioning_preset", 0);
        if (!useSystemStyle(m.isEnabled(), preset, viewerChoseZaplaLook)) return null;
        return androidx.media3.ui.CaptionStyleCompat.createFromCaptionStyle(m.getUserStyle());
    }
}
