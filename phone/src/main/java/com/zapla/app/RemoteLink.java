package com.zapla.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The phone remote over the TV's own remote service ({@link AtvRemote}): once paired, keys go straight to the TV,
 * without USB debugging and without Zapla TV having to run. One connection, opened on the first key and reopened
 * when it drops; keys are sent in order on one background thread.
 */
final class RemoteLink {
    interface Done { void run(boolean ok, String error); }

    private static RemoteLink instance;

    private final Context app;
    private final SharedPreferences prefs;
    private final ExecutorService one = Executors.newSingleThreadExecutor();
    private AtvRemote remote;
    private AtvRemote.Pairing pairing;

    static synchronized RemoteLink get(Context c) {
        if (instance == null) instance = new RemoteLink(c.getApplicationContext());
        return instance;
    }

    private RemoteLink(Context app) {
        this.app = app;
        prefs = app.getSharedPreferences("atvremote", Context.MODE_PRIVATE);
    }

    /** The TV paired with the built-in remote service, or null. */
    String host() { return prefs.getString("host", null); }

    boolean paired() { return host() != null; }

    /** Android key code for a remote key name, or -1. */
    static int code(String name) {
        switch (name) {
            case "up": return 19;
            case "down": return 20;
            case "left": return 21;
            case "right": return 22;
            case "ok": return 23;
            case "back": return 4;
            case "home": return 3;
            case "menu": return 82;
            case "play": return 85;
            case "rew": return 89;
            case "ff": return 90;
            case "del": return 67;
            case "enter": return 66;
            case "volup": return 24;
            case "voldown": return 25;
            case "mute": return 164;
            case "settings": return 176;
            case "sleep": return 223;
            default: return -1;
        }
    }

    /** Sends one key; {@code done} (may be null) hears whether it went out. Runs on a background thread. */
    void key(String name, Done done) {
        int code = code(name);
        String host = host();
        if (code < 0 || host == null) { if (done != null) done.run(false, "key"); return; }
        one.execute(() -> {
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    if (remote == null || !remote.alive()) remote = AtvRemote.connect(identity(), host, Build.MODEL, version());
                    remote.key(code);
                    if (done != null) done.run(true, null);
                    return;
                } catch (Exception e) {
                    if (remote != null) remote.close();
                    remote = null;
                    if (attempt == 1 && done != null) done.run(false, e.getClass().getSimpleName());
                }
            }
        });
    }

    /** Types text into the field the TV shows, over the TV's own remote service. */
    void text(String t, Done done) {
        String host = host();
        if (host == null || t == null || t.isEmpty()) { if (done != null) done.run(false, "text"); return; }
        one.execute(() -> {
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    boolean fresh = remote == null || !remote.alive();
                    if (fresh) {
                        remote = AtvRemote.connect(identity(), host, Build.MODEL, version());
                        Thread.sleep(400);   // the TV says which field is up right after connecting
                    }
                    remote.text(t);
                    if (done != null) done.run(true, null);
                    return;
                } catch (Exception e) {
                    if (remote != null) remote.close();
                    remote = null;
                    if (attempt == 1 && done != null) done.run(false, e.getClass().getSimpleName());
                }
            }
        });
    }

    /** Step 1 of pairing: the TV shows a 6-character code when {@code done} hears ok. */
    void startPairing(String host, Done done) {
        one.execute(() -> {
            try {
                if (pairing != null) pairing.close();
                pairing = AtvRemote.Pairing.start(identity(), host, "Zapla (" + Build.MODEL + ")");
                done.run(true, null);
            } catch (java.net.ConnectException e) {
                done.run(false, "noservice");   // nothing listens on 6467: not a Google TV / Android TV, or the service is off
            } catch (Exception e) {
                done.run(false, e.getClass().getSimpleName());
            }
        });
    }

    /** Step 2: the code the viewer read off the TV. On success the TV is remembered. */
    void finishPairing(String host, String code, Done done) {
        one.execute(() -> {
            AtvRemote.Pairing p = pairing;
            if (p == null) { done.run(false, "nopairing"); return; }
            try {
                p.finish(code);
                prefs.edit().putString("host", host).apply();
                if (remote != null) { remote.close(); remote = null; }
                done.run(true, null);
            } catch (AtvRemote.BadCode e) {
                done.run(false, "code");
            } catch (Exception e) {
                done.run(false, e.getClass().getSimpleName());
            } finally {
                p.close();
                pairing = null;
            }
        });
    }

    void cancelPairing() {
        one.execute(() -> { if (pairing != null) { pairing.close(); pairing = null; } });
    }

    /** Forget the TV: keys go back through Zapla TV. */
    void forget() {
        prefs.edit().remove("host").apply();
        one.execute(() -> { if (remote != null) { remote.close(); remote = null; } });
    }

    private AtvRemote.Identity identity() throws Exception {
        return AtvRemote.identity(app.getFilesDir(), "Zapla");
    }

    private String version() {
        try { return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; }
        catch (Exception e) { return "1"; }
    }
}
