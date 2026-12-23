package com.zapla.tv;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionParameters;

/**
 * Audio and subtitle choices remembered per series (Infuse and Plex do this): pick the original audio with
 * English subtitles once, and the next episode starts that way instead of going back to Turkish.
 * Only a language is kept (episodes list their tracks in different orders), or "off" for subtitles.
 */
final class TrackPrefs {
    static final String OFF = "off";
    private static final String FILE = "track_prefs";

    private TrackPrefs() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    /** Remembers a choice for the series; a track with no language tag is not remembered. */
    static void save(Context c, String series, int type, String language) {
        if (series == null || language == null || language.isEmpty() || language.equals("und")) return;
        sp(c).edit().putString((type == C.TRACK_TYPE_AUDIO ? "a|" : "t|") + series, language).apply();
    }

    static String audio(Context c, String series) { return series == null ? null : sp(c).getString("a|" + series, null); }
    static String text(Context c, String series) { return series == null ? null : sp(c).getString("t|" + series, null); }

    /** Default: Turkish audio first, Turkish subtitles only when the audio is not Turkish. A saved choice wins. */
    static String audioLanguage(String saved) { return saved != null ? saved : "tr"; }
    static boolean textOff(String saved) { return OFF.equals(saved); }
    static String textLanguage(String saved) { return saved != null && !OFF.equals(saved) ? saved : "tr"; }

    /** "tr", "tur" and "tr-TR" are one language; unknown languages never match. */
    static boolean sameLanguage(String a, String b) {
        if (a == null || b == null || a.equals("und") || b.equals("und")) return false;
        return base(a).equals(base(b));
    }

    private static String base(String l) {
        String s = l.toLowerCase(java.util.Locale.ROOT);
        int dash = s.indexOf('-');
        if (dash > 0) s = s.substring(0, dash);
        switch (s) {
            case "tur": return "tr";
            case "eng": return "en";
            case "ger": case "deu": return "de";
            case "fre": case "fra": return "fr";
            case "spa": return "es";
            default: return s;
        }
    }

    static TrackSelectionParameters.Builder apply(TrackSelectionParameters.Builder b, String audio, String text) {
        return b.setPreferredAudioLanguage(audioLanguage(audio))
                .setPreferredTextLanguage(textLanguage(text))
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textOff(text));
    }
}
