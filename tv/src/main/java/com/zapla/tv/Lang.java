package com.zapla.tv;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * In-app language. The default and fallback language is English (res/values). The user can pick any
 * language in the world on first launch or later in settings; languages without a translation yet
 * (res/values-xx) are shown in English. The choice is stored per app, independent of the device language.
 */
final class Lang {
    /** Languages with a complete translation in res/values-xx. Add a code here when a translation lands. */
    static final Set<String> TRANSLATED = new HashSet<>(Arrays.asList("en", "tr"));

    private static final String PREFS = "settings", KEY = "lang", KEY_CHOSEN = "lang_chosen";

    private Lang() { }

    /** Stored language tag; empty = follow the device. */
    static String tag(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    /** Has the user been asked for a language yet (first-launch picker)? */
    static boolean chosen(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CHOSEN, false);
    }

    static void markChosen(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CHOSEN, true).apply();
    }

    /** Wraps a base context with the chosen language. Call from attachBaseContext. */
    static Context wrap(Context base) {
        String t = tag(base);
        if (t.isEmpty()) {
            Locale sys = android.content.res.Resources.getSystem().getConfiguration().getLocales().get(0);
            Locale.setDefault(sys);
            Configuration conf = new Configuration(base.getResources().getConfiguration());
            conf.setLocale(sys);
            return base.createConfigurationContext(conf);
        }
        Locale loc = Locale.forLanguageTag(t);
        Locale.setDefault(loc);
        Configuration conf = new Configuration(base.getResources().getConfiguration());
        conf.setLocale(loc);
        return base.createConfigurationContext(conf);
    }

    /** Saves the choice and reloads the screen so every text switches language. */
    static void set(Activity a, String tag) {
        a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).putBoolean(KEY_CHOSEN, true).apply();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(a::recreate);   // also safe when called from onCreate
    }

    /** Language actually in use on screen (two-letter code). */
    static String current(Context c) {
        return c.getResources().getConfiguration().getLocales().get(0).getLanguage();
    }

    static boolean translated(String tag) {
        return TRANSLATED.contains(Locale.forLanguageTag(tag).getLanguage());
    }

    /** Native name of a language, e.g. "Deutsch", "Türkçe", "日本語". */
    static String nativeName(String tag) {
        Locale l = Locale.forLanguageTag(tag);
        String n = l.getDisplayName(l);
        return n.isEmpty() ? tag : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** Name of a language in the current UI language, e.g. "German". */
    static String localName(Context c, String tag) {
        Locale ui = c.getResources().getConfiguration().getLocales().get(0);
        String n = Locale.forLanguageTag(tag).getDisplayName(ui);
        return n.isEmpty() ? tag : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /**
     * Every language the device knows a name for (ISO 639-1, about 180), translated ones first,
     * then alphabetically by native name.
     */
    static List<String> all() {
        List<String> done = new ArrayList<>(), rest = new ArrayList<>();
        for (String code : Locale.getISOLanguages()) {
            Locale l = new Locale(code);
            String own = l.getDisplayLanguage(l);
            if (own.isEmpty() || own.equalsIgnoreCase(code)) continue;   // no name data for this language
            (TRANSLATED.contains(code) ? done : rest).add(code);
        }
        Collator col = Collator.getInstance(Locale.ROOT);
        done.sort((a, b) -> col.compare(nativeName(a), nativeName(b)));
        rest.sort((a, b) -> col.compare(nativeName(a), nativeName(b)));
        done.addAll(rest);
        return done;
    }
}