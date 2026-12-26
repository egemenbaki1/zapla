package com.zapla.tv;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Telefondan gelen bildirim: ekranın sağ üstünde, hiçbir şeyi durdurmadan ve odak almadan 7 saniye görünen cam kart.
 * Üst üste gelirse sıradaki eskisinin yerine geçer.
 */
final class Notice {
    private Notice() { }

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static View shown;

    static void show(Context c, String app, String title, String text) {
        UI.post(() -> {
            Context a = c.getApplicationContext();
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(a)) {
                Guide.toast(a, app + ": " + title + (text.isEmpty() ? "" : " — " + text), Toast.LENGTH_LONG);
                return;
            }
            Guide.announce(a, app + ": " + title + (text.isEmpty() ? "" : ". " + text));   // the card takes no focus: read it out
            if (Ui.s <= 0 || Ui.sans700 == null) Ui.init(a, Math.max(a.getResources().getDisplayMetrics().widthPixels, a.getResources().getDisplayMetrics().heightPixels));
            WindowManager wm = (WindowManager) a.getSystemService(Context.WINDOW_SERVICE);
            hide(wm);
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(Ui.px(28), Ui.px(22), Ui.px(28), Ui.px(24));
            card.setBackground(Ui.rounded(24, 0xEB15171C, 0x33FFFFFF));
            card.setElevation(Ui.px(16));
            TextView ap = Ui.text(a, Ui.sans700, 15, 0xFFFFB46B);
            ap.setText(("📱  " + app).toUpperCase(new java.util.Locale("tr")));
            ap.setLetterSpacing(.14f);
            ap.setSingleLine(true);
            card.addView(ap);
            TextView t = Ui.text(a, Ui.sans700, 24, 0xFFFFFFFF);
            t.setText(title);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
            tl.topMargin = Ui.px(8);
            card.addView(t, tl);
            if (!text.isEmpty()) {
                TextView d = Ui.text(a, Ui.sans500, 19, 0xCCFFFFFF);
                d.setText(text);
                d.setMaxLines(3);
                d.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, -2);
                dl.topMargin = Ui.px(6);
                card.addView(d, dl);
            }
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(Ui.px(520), WindowManager.LayoutParams.WRAP_CONTENT,
                    Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = Ui.px(48);
            lp.y = Ui.px(48);
            card.setAlpha(0f);
            card.setTranslationX(Ui.px(60));
            try { wm.addView(card, lp); } catch (Exception e) { return; }
            shown = card;
            card.animate().alpha(1f).translationX(0).setDuration(260).start();
            UI.postDelayed(() -> {
                if (shown != card) return;
                card.animate().alpha(0f).translationX(Ui.px(60)).setDuration(260).withEndAction(() -> { if (shown == card) hide(wm); }).start();
            }, 7000);
        });
    }

    private static void hide(WindowManager wm) {
        if (shown == null) return;
        try { wm.removeView(shown); } catch (Exception ignored) { }
        shown = null;
    }
}
