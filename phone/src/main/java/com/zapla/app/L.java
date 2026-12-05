package com.zapla.app;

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
}