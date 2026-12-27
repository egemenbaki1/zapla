package com.zapla.tv;

import android.content.Context;

/**
 * Localized text lookup for code that has no Context at hand (helpers, background threads).
 * Every Activity and Service sets {@link #ctx} to its language-wrapped context in attachBaseContext.
 */
final class L {
    static volatile Context ctx;

    private L() { }

    static String s(int id, Object... args) {
        Context c = ctx;
        if (c == null) return "";
        return args.length == 0 ? c.getString(id) : c.getString(id, args);
    }

    /** Turkish or English by the current language. */
    static String t(String tr, String en) {
        Context c = ctx;
        String lang = c != null ? c.getResources().getConfiguration().getLocales().get(0).getLanguage() : java.util.Locale.getDefault().getLanguage();
        return "tr".equals(lang) ? tr : en;
    }

    /** "2. Sezon 3. Bölüm" / "Season 2, Episode 3". */
    static String se(Object season, Object episode) { return t(season + ". Sezon " + episode + ". Bölüm", "Season " + season + ", Episode " + episode); }

    /** "2. Sezon · 3. Bölüm" / "Season 2 · Episode 3". */
    static String seDot(Object season, Object episode) { return t(season + ". Sezon · " + episode + ". Bölüm", "Season " + season + " · Episode " + episode); }

    static String season(Object n) { return t(n + ". Sezon", "Season " + n); }

    static String episode(Object n) { return t(n + ". Bölüm", "Episode " + n); }

    /** English count with its noun: "1 season", "2 seasons" (Turkish needs no plural after a number). */
    static String n(int n, String one, String many) { return n + " " + (n == 1 ? one : many); }
}
