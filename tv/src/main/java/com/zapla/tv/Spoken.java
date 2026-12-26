package com.zapla.tv;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a screen reader (TalkBack) says for Zapla TV's menu and cards: words, not glyphs, codes or addresses.
 * "⌂    Ana Sayfa" is read "Ana Sayfa"; "S01E03" is read "1. sezon 3. bölüm"; a host like 127.0.0.1 is left out.
 * Pure: tested.
 */
final class Spoken {
    private Spoken() { }

    private static final Pattern SE = Pattern.compile("(?i)\\bS(\\d{1,2})\\s*E(\\d{1,3})\\b");
    private static final Pattern X = Pattern.compile("\\b(\\d{1,2})x(\\d{1,3})\\b");

    /** Keeps a view's spoken label as its text without the leading symbol, also when the text changes later. */
    static void follow(android.widget.TextView v) {
        v.setContentDescription(nav(String.valueOf(v.getText())));
        v.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) { v.setContentDescription(nav(s.toString())); }
        });
    }

    /** "Telefon klavyesi, kapalı. Açmak için seçin": a setting read with its state, and what selecting it does. */
    static String toggle(String label, boolean on, String hint) {
        String s = nav(label) + ", " + (on ? L.t("açık", "on") : L.t("kapalı", "off"));
        return hint == null || hint.isEmpty() ? s : s + ". " + hint;
    }

    /** Reads a setting's state when the screen reader reaches it, so it is right after a trip to the system settings. */
    static void live(android.view.View v, java.util.function.Supplier<String> said) {
        v.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setContentDescription(said.get());
            }
        });
        v.setContentDescription(said.get());
    }

    /** A menu line without its leading symbol. */
    static String nav(String shown) {
        String s = shown.trim();
        int i = 0;
        while (i < s.length() && !Character.isLetterOrDigit(s.codePointAt(i))) i += Character.charCount(s.codePointAt(i));
        return s.substring(i).trim().replaceAll("\\s*·\\s*", ", ");
    }

    /** An episode label in words; anything else is returned as it is, with "·" read as a pause. */
    static String episode(String label) {
        if (label == null) return "";
        String s = label.trim();
        Matcher m = SE.matcher(s);
        if (!m.find()) { m = X.matcher(s); if (!m.find()) return s.replaceAll("\\s*·\\s*", ", "); }
        return (s.substring(0, m.start()) + words(m) + s.substring(m.end())).replaceAll("\\s*·\\s*", ", ").trim();
    }

    private static String words(Matcher m) {
        return L.t(Integer.parseInt(m.group(1)) + ". sezon " + Integer.parseInt(m.group(2)) + ". bölüm",
                "season " + Integer.parseInt(m.group(1)) + ", episode " + Integer.parseInt(m.group(2)));
    }

    /** A card: title, episode (in words), then its state, joined as short phrases. Blank parts are skipped. */
    static String card(String title, String episode, String state) {
        StringBuilder b = new StringBuilder();
        for (String part : new String[]{episode(title), episode(episode), state}) {   // a code inside the title too
            if (part == null || part.trim().isEmpty()) continue;
            if (b.length() > 0) b.append(", ");
            b.append(part.trim());
        }
        return b.toString();
    }

    /** "12 dk" → "12 dakika", "1 sa 5 dk" → "1 saat 5 dakika": abbreviations are spelled out for speech. */
    static String duration(String shortTime) {
        String s = shortTime.replace(" sa ", " saat ").replace(" dk", " dakika").replace(" h ", " hours ").replace(" min", " minutes");
        return s.replaceAll("\\b1 hours\\b", "1 hour").replaceAll("\\b1 minutes\\b", "1 minute");
    }
}
