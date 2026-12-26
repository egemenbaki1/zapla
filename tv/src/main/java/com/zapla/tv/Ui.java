package com.zapla.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/** Tasarım ölçüleri 1920x1080 piksel üzerinden verilir; ekrana göre ölçeklenir. */
final class Ui {
    // "Yay�n Masas�": mat panel, ayd�nlatmal� tu�lar, tally ���klar�
    static final int INK = 0xFFE9EDF2;
    static final int INK_DIM = 0xFF8A919B;
    static final int DARK = 0xFF111316;
    static final int PANEL = 0xFF15181C;
    static final int PANEL_2 = 0xFF1A1D22;
    static final int KEY_TOP = 0xFF2A2E35;
    static final int KEY_BOT = 0xFF1F2228;
    static final int KEY_EDGE = 0xFF050607;
    static final int RED = 0xFFFF3B30;     // yay�nda (program)
    static final int GREEN = 0xFF2FD06B;   // haz�r / �nizleme
    static final int ACCENT = RED;
    // white text on a red badge: RED gives 3.5:1, too little for 18 px letters; this keeps the brand red and reads at 5:1
    static final int RED_BADGE = 0xFFD32F2F;
    static final String BRAND = "Zapla";
    static final int GLASS = 0x57121016;
    static final int GLASS_STRONG = 0x8C121016;
    static final int LINE = 0x24FFFFFF;
    static final int LINE_STRONG = 0x80FFFFFF;

    static float s = 1f;
    static Typeface serifLight, serifMedium, serifItalic, sans500, sans600, sans700;

    static void init(Context c, int screenWidth) {
        s = screenWidth / 1920f;
        // TV'de uzaktan okunurluk için önizlemeden bir kademe kalın
        serifLight = font(c, "fonts/cormorant.ttf", 340);
        serifMedium = font(c, "fonts/cormorant.ttf", 600);
        serifItalic = font(c, "fonts/cormorant_italic.ttf", 450);
        sans500 = font(c, "fonts/manrope.ttf", 580);
        sans600 = font(c, "fonts/manrope.ttf", 660);
        sans700 = font(c, "fonts/manrope.ttf", 760);
    }

    private static Typeface font(Context c, String path, int weight) {
        try {
            Typeface t = new Typeface.Builder(c.getAssets(), path)
                    .setFontVariationSettings("'wght' " + weight)
                    .build();
            return t != null ? t : Typeface.DEFAULT;
        } catch (Exception e) {
            return Typeface.DEFAULT;
        }
    }

    static int px(float designPx) { return Math.round(designPx * s); }

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    static int lerpColor(int a, int b, float t) {
        return Color.argb(
                Math.round(lerp(Color.alpha(a), Color.alpha(b), t)),
                Math.round(lerp(Color.red(a), Color.red(b), t)),
                Math.round(lerp(Color.green(a), Color.green(b), t)),
                Math.round(lerp(Color.blue(a), Color.blue(b), t)));
    }

    /**
     * The TV's text size (Settings › Accessibility): small text follows it up to 1.3×, display text (40+, titles drawn
     * to the layout) keeps its size. Zapla drew every text at a fixed size, so the setting changed nothing here.
     */
    static float textScale = 1f;
    static float textScale(float fontScale) { return Math.max(1f, Math.min(1.3f, fontScale)); }
    static float sized(float designPx) { return px(designPx) * (designPx >= 40f ? 1f : textScale); }

    static TextView text(Context c, Typeface tf, float sizePx, int color) {
        TextView t = new TextView(c);
        t.setTypeface(tf);
        textScale = textScale(c.getResources().getConfiguration().fontScale);   // read each time: a screen opened after the change is right
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sized(sizePx));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.SUBPIXEL_TEXT_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG);
        // açık renkli yazılara hafif gölge: değişken arka planlarda kenarlar net kalsın
        if (Color.red(color) > 200) t.setShadowLayer(Math.max(2f, px(6)), 0, Math.max(1f, px(1)), 0x59000000);
        return t;
    }

    static GradientDrawable rounded(float radiusPx, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(radiusPx));
        g.setColor(fill);
        if (stroke != 0) g.setStroke(Math.max(1, px(1)), stroke);
        return g;
    }

    /** Basılabilir tuş kapağı: üstten alta koyulaşan yüzey ve altta koyu kenar. */
    static android.graphics.drawable.LayerDrawable key(float radiusPx, int top, int bottom) {
        GradientDrawable edge = new GradientDrawable();
        edge.setCornerRadius(px(radiusPx));
        edge.setColor(KEY_EDGE);
        GradientDrawable face = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        face.setCornerRadius(px(radiusPx));
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new Drawable[]{edge, face});
        l.setLayerInset(1, 0, 0, 0, Math.max(2, px(5)));
        return l;
    }

    static android.graphics.drawable.LayerDrawable key(float radiusPx) { return key(radiusPx, KEY_TOP, KEY_BOT); }

    /** Tally ışığı: küçük daire. */
    static android.view.View led(Context c, int color, float sizePx) {
        android.view.View v = new android.view.View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(Math.max(1, px(3)), (color & 0x00FFFFFF) | 0x55000000);
        v.setBackground(g);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(px(sizePx), px(sizePx)));
        return v;
    }

    /** Simgenin baskın (doygun) rengini bulur; kartın renk tonu için. */
    static int dominantColor(Drawable d) {
        try {
            Bitmap b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, 24, 24);
            d.draw(c);
            float r = 0, g = 0, bl = 0, wsum = 0;
            float[] hsv = new float[3];
            for (int y = 0; y < 24; y++)
                for (int x = 0; x < 24; x++) {
                    int p = b.getPixel(x, y);
                    if (Color.alpha(p) < 128) continue;
                    Color.colorToHSV(p, hsv);
                    float w = hsv[1] * hsv[1] * hsv[2] + 0.02f;
                    r += Color.red(p) * w; g += Color.green(p) * w; bl += Color.blue(p) * w; wsum += w;
                }
            b.recycle();
            if (wsum <= 0) return 0xFF5D6470;
            int col = Color.rgb(Math.round(r / wsum), Math.round(g / wsum), Math.round(bl / wsum));
            Color.colorToHSV(col, hsv);
            if (hsv[1] < .15f) return 0xFF5D6470;
            hsv[2] = Math.min(hsv[2], .85f);
            return Color.HSVToColor(hsv);
        } catch (Exception e) {
            return 0xFF5D6470;
        }
    }
}
