package com.zapla.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Yayın Masası" görsel dili: mat panel, basılabilir tuş kapakları, tally ışıkları. */
final class Look {
    static final String BRAND = "Zapla";

    static final int BG = 0xFF111316;        // ekran zemini
    static final int DECK = 0xFF0C0D10;      // alttaki kontrol masası
    static final int PANEL = 0xFF1A1D22;     // satırlar, kutular
    static final int SHEET = 0xFF15181C;     // alt sayfa
    static final int LINE = 0xFF2A2E35;
    static final int INK = 0xFFE9EDF2;
    static final int WHITE = 0xFFFFFFFF;
    static final int DIM = 0xFF8A919B;
    static final int MUTED = 0xFF4B515A;
    static final int KEY_TOP = 0xFF2A2E35, KEY_BOT = 0xFF1F2228, KEY_EDGE = 0xFF050607;
    static final int RED = 0xFFFF3B30, RED_TOP = 0xFFFF5147, RED_BOT = 0xFFE2271D, RED_EDGE = 0xFF8A1009;
    static final int GREEN = 0xFF2FD06B, GREEN_BG = 0xFF1F2A22;
    static final int OFF = 0xFF3A3F47;       // sönük ışık

    private static Typeface w500, w600, w700, w800;

    static void init(Context c) {
        if (w500 != null) return;
        w500 = font(c, 500, "sans-serif");
        w600 = font(c, 600, "sans-serif-medium");
        w700 = font(c, 700, "sans-serif-medium");
        w800 = font(c, 800, "sans-serif-medium");
    }

    private static Typeface font(Context c, int weight, String fallback) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Typeface t = new Typeface.Builder(c.getAssets(), "fonts/manrope.ttf")
                        .setFontVariationSettings("'wght' " + weight).build();
                if (t != null) return t;
            } catch (Exception ignored) { }
        }
        return Typeface.create(fallback, Typeface.NORMAL);
    }

    static Typeface weight(int w) { return w >= 800 ? w800 : w >= 700 ? w700 : w >= 600 ? w600 : w500; }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static TextView text(Context c, float sp, int color, int weight) {
        init(c);
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(weight(weight));
        t.setIncludeFontPadding(false);
        return t;
    }

    static GradientDrawable round(Context c, int fill, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, r));
        return g;
    }

    /** Tuş kapağı: yukarıdan aşağı koyulaşan yüzey + altta koyu kenar. */
    static Drawable key(Context c, float r, int top, int bottom, int edge) {
        GradientDrawable e = new GradientDrawable();
        e.setCornerRadius(dp(c, r));
        e.setColor(edge);
        GradientDrawable f = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        f.setCornerRadius(dp(c, r));
        LayerDrawable l = new LayerDrawable(new Drawable[]{e, f});
        l.setLayerInset(1, 0, 0, 0, dp(c, 3.5f));
        return l;
    }

    static Drawable key(Context c, float r) { return key(c, r, KEY_TOP, KEY_BOT, KEY_EDGE); }

    static Drawable redKey(Context c, float r) { return key(c, r, RED_TOP, RED_BOT, RED_EDGE); }

    /** Basınca tuş hafifçe çöker. */
    static void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: view.animate().scaleX(.96f).scaleY(.96f).translationY(dp(view.getContext(), 1.5f)).setDuration(70).start(); break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: view.animate().scaleX(1f).scaleY(1f).translationY(0).setDuration(120).start(); break;
            }
            return false;
        });
    }

    /** Tally ışığı. */
    static View led(Context c, int color, float size) {
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (color != OFF) g.setStroke(dp(c, 2), (color & 0x00FFFFFF) | 0x50000000);
        v.setBackground(g);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, size), dp(c, size)));
        return v;
    }

    static void setLed(View led, int color) {
        GradientDrawable g = (GradientDrawable) led.getBackground();
        g.setColor(color);
        g.setStroke(color == OFF ? 0 : dp(led.getContext(), 2), (color & 0x00FFFFFF) | 0x50000000);
    }

    /** Küçük büyük-harf etiket (ör. "SES / DUBLAJ"). */
    static TextView label(Context c, String s, int color) {
        TextView t = text(c, 11, color, 700);
        t.setText(s);
        t.setLetterSpacing(.1f);
        return t;
    }
}
