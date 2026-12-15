package com.zapla.tv;

import android.accessibilityservice.AccessibilityService;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Telefon klavyesi için: TV'de odaktaki yazı kutusuna metni doğrudan yazar (Türkçe harfler dahil).
 * ADB'nin "input text" komutu yalnızca İngilizce harfleri yazabildiğinden gerekir. Kullanıcı TV ayarlarından
 * (Erişilebilirlik → Zapla TV klavye) bir kez açar; açık değilse telefon sayfası İngilizce harflerle yazar.
 * İzinle mevcut alan metnini yerel olarak işler, kaydetmez ve göndermez.
 */
public class TypeService extends AccessibilityService {
    private static volatile TypeService self;

    static boolean allowed(android.content.Context c) {
        return c.getSharedPreferences("keyboard", MODE_PRIVATE).getBoolean("consent", false);
    }

    static void allow(android.content.Context c, boolean value) {
        c.getSharedPreferences("keyboard", MODE_PRIVATE).edit().putBoolean("consent", value).apply();
        TypeService active = self;
        if (!value && active != null) active.disableSelf();
    }

    static boolean ready() {
        TypeService active = self;
        return active != null && allowed(active);
    }

    /** Odaktaki yazı kutusunun sonuna ekler. Yazılamazsa false. */
    static boolean type(String text) {
        TypeService s = self;
        if (s == null || !allowed(s)) return false;
        final boolean[] ok = {false};
        final Object lock = new Object();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                AccessibilityNodeInfo root = self == s && allowed(s) ? s.getRootInActiveWindow() : null;
                AccessibilityNodeInfo f = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (f != null && f.isEditable() && !f.isPassword()) {
                    CharSequence cur = f.getText();
                    // kutu boşken bazı uygulamalar ipucu metnini "text" olarak verir: onu ekleme
                    String base = cur == null || (f.getHintText() != null && cur.toString().equals(f.getHintText().toString())) ? "" : cur.toString();
                    Bundle b = new Bundle();
                    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, base + text);
                    ok[0] = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                }
            } catch (Exception ignored) { }
            synchronized (lock) { lock.notifyAll(); }
        });
        synchronized (lock) { try { lock.wait(1500); } catch (InterruptedException ignored) { } }
        return ok[0];
    }

    @Override protected void onServiceConnected() { self = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent intent) { self = null; return super.onUnbind(intent); }
    @Override public void onDestroy() { self = null; super.onDestroy(); }
}
