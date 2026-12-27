package com.zapla.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import org.junit.Test;

/** A track's purpose is in its name, so a blind or deaf viewer can find theirs in the menu and on the phone. */
public class TrackRoleLabelTest {
    private static boolean has(String s, String... any) { for (String a : any) if (s.contains(a)) return true; return false; }

    @Test public void audioDescriptionNamed() {
        Format f = new Format.Builder().setRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO).build();
        assertTrue(has(PlayerActivity.trackLabel(f, C.TRACK_TYPE_AUDIO, 1), "betimleme", "audio description"));
    }

    @Test public void sdhNamed() {
        Format f = new Format.Builder().setRoleFlags(C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND).build();
        assertTrue(has(PlayerActivity.trackLabel(f, C.TRACK_TYPE_TEXT, 1), "SDH"));
    }

    @Test public void notSaidTwiceWhenTheLabelSaysIt() {
        Format f = new Format.Builder().setLabel("English SDH").setRoleFlags(C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND).build();
        String n = PlayerActivity.trackLabel(f, C.TRACK_TYPE_TEXT, 1);
        assertTrue(n.indexOf("SDH") == n.lastIndexOf("SDH"));
    }

    @Test public void plainTrackUnchanged() {
        Format f = new Format.Builder().build();
        String n = PlayerActivity.trackLabel(f, C.TRACK_TYPE_AUDIO, 1);
        assertFalse(has(n, "betimleme", "description", "SDH", "yorum", "commentary"));
    }

    @Test public void turkishCapitalINotSaidTwice() {
        Format f = new Format.Builder().setLabel("BETİMLEME").setRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO).build();
        assertFalse(has(PlayerActivity.trackLabel(f, C.TRACK_TYPE_AUDIO, 1), "· sesli betimleme", "· audio description"));
    }

    @Test public void shortWordsAreWholeWords() {
        Format ad = new Format.Builder().setLabel("English AD").setRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO).build();
        assertFalse(has(PlayerActivity.trackLabel(ad, C.TRACK_TYPE_AUDIO, 1), "· sesli betimleme", "· audio description"));
        Format brad = new Format.Builder().setLabel("Brad").setRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO).build();
        assertTrue(has(PlayerActivity.trackLabel(brad, C.TRACK_TYPE_AUDIO, 1), "· sesli betimleme", "· audio description"));
    }

    @Test public void channelsNotSaidTwice() {
        Format f = new Format.Builder().setLabel("Film 5.1").setChannelCount(6).build();
        String n = PlayerActivity.trackLabel(f, C.TRACK_TYPE_AUDIO, 1);
        assertTrue(n.indexOf("5.1") == n.lastIndexOf("5.1"));
    }
}
