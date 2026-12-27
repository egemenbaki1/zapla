package com.zapla.tv;

import android.content.Context;
import android.media.AudioManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * The phone remote: key names become Android key codes sent through the TV's own network ADB
 * (the user accepts the debugging prompt on the TV once). Keys pressed in quick succession go out
 * in one "input keyevent" command so the D-pad feels immediate.
 */
final class Keys {
    private static final LinkedBlockingQueue<Integer> queue = new LinkedBlockingQueue<>();
    private static Thread loop;
    private static volatile String lastError = "";

    private Keys() { }

    static String lastError() { return lastError; }

    /** Volume needs no ADB: an earlier key's error must not be reported for it. */
    private static boolean volumeDone() { if (!AdbLocal.ON) lastError = ""; return true; }

    /** Returns false for an unknown key name. */
    static synchronized boolean press(Context c, String name) {
        Context app = c.getApplicationContext();
        AudioManager am = app.getSystemService(AudioManager.class);
        if (!AdbLocal.ON && !name.startsWith("vol") && !"mute".equals(name)) {   // Play build: the phone pairs with the TV's own remote service
            lastError = "noadb";
            return code(name) >= 0 || "settings".equals(name) || "sleep".equals(name);
        }
        switch (name) {
            case "volup": am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); return volumeDone();
            case "voldown": am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return volumeDone();
            case "mute": am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI); return volumeDone();
            case "settings":   // the Settings key (176) does nothing on many boxes: open the Settings screen itself
                shell(app, "am start -a android.settings.SETTINGS");
                return true;
            case "sleep": queue.offer(223); break;   // KEYCODE_SLEEP: screen off
            default: {
                int code = code(name);
                if (code < 0) return false;
                queue.offer(code);
            }
        }
        if (loop == null) {
            loop = new Thread(() -> run(app), "zapla-keys");
            loop.setDaemon(true);
            loop.start();
        }
        return true;
    }

    static int code(String name) {
        switch (name) {
            case "up": return 19;
            case "down": return 20;
            case "left": return 21;
            case "right": return 22;
            case "ok": return 23;
            case "back": return 4;
            case "home": return 3;
            case "play": return 85;
            case "menu": return 82;
            case "del": return 67;
            case "enter": return 66;
            case "rew": return 89;
            case "ff": return 90;
            default: return -1;
        }
    }

    private static void run(Context app) {
        while (true) {
            try {
                List<Integer> batch = new ArrayList<>();
                batch.add(queue.take());
                queue.drainTo(batch, 12);
                StringBuilder cmd = new StringBuilder("input keyevent");
                for (int k : batch) cmd.append(' ').append(k);
                AdbLocal.shell(app, cmd.toString(), 5555);
                lastError = "";
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                android.util.Log.w("Zapla", "remote key", e);
            }
        }
    }

    private static void shell(Context app, String cmd) {
        new Thread(() -> { try { AdbLocal.shell(app, cmd, 5555); } catch (Exception ignored) { } }, "zapla-shell").start();
    }

    /**
     * Types into the focused text box: with the accessibility helper on, every letter (Turkish included);
     * without it, through "input text", which only knows plain ASCII. Returns "full" or "ascii".
     */
    static String type(Context c, String text) {
        if (text.isEmpty()) return "full";
        if (TypeService.ready()) return TypeService.type(text) ? "full" : "unavailable";
        if (!AdbLocal.ON) return "helper";   // Play build: typing needs the accessibility helper (Connect › Phone keyboard)
        StringBuilder sb = new StringBuilder();
        for (char ch : ascii(text).toCharArray()) {
            if (ch == ' ') sb.append("%s");
            else if ("\\'\"`$&|;<>()*?!#~".indexOf(ch) >= 0) sb.append('\\').append(ch);
            else if (ch >= 32 && ch < 127) sb.append(ch);
        }
        shell(c.getApplicationContext(), "input text '" + sb.toString().replace("'", "") + "'");
        return "ascii";
    }

    static String ascii(String s) {
        return s.replace('ş', 's').replace('Ş', 'S').replace('ğ', 'g').replace('Ğ', 'G').replace('ı', 'i').replace('İ', 'I')
                .replace('ö', 'o').replace('Ö', 'O').replace('ü', 'u').replace('Ü', 'U').replace('ç', 'c').replace('Ç', 'C');
    }
}
