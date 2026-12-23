package com.zapla.app;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.zapla.app.Hifi.t;

/**
 * Settings › Install on TV: gets Zapla TV (latest release, or APK files the user picked) and
 * installs them on the TV over network ADB. Runs on a background thread; reports through {@link Listener}.
 */
final class TvInstaller {
    /** Latest release assets. The file names match the release workflow (.github/workflows/build.yml). */
    static final String RELEASES = "https://github.com/egemenbaki1/zapla/releases/latest/download/";
    static final String[][] APPS = {{"Zapla-TV.apk", "Zapla TV"}};

    interface Listener {
        void status(String text);
        void done(boolean ok, String text);
    }

    private TvInstaller() { }

    /** Downloads the latest release (picked == null) or uses the picked files, then installs on host. */
    static void run(Context c, String host, List<Uri> picked, Listener l) {
        if (!BuildConfig.ADB_TOOLS) return;   // the Play build has no ADB installer: R8 drops it whole
        new Thread(() -> {
            Adb adb = null;
            try {
                List<File> files = new ArrayList<>();
                List<String> names = new ArrayList<>();
                File dir = new File(c.getCacheDir(), "tv-apks");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                if (picked == null) {
                    for (String[] a : APPS) {
                        File f = new File(dir, a[0]);
                        download(RELEASES + a[0], f, (d, tot) -> l.status(String.format(Locale.getDefault(),
                                t("%s indiriliyor… %d / %d MB", "Downloading %s… %d / %d MB"), a[1], d >> 20, Math.max(1, tot >> 20))));
                        files.add(f);
                        names.add(a[1]);
                    }
                } else {
                    // players before launchers: a launcher uses the permission the player declares
                    List<Uri> order = new ArrayList<>(picked);
                    order.sort((x, y) -> Boolean.compare(isHome(c, x), isHome(c, y)));
                    for (Uri u : order) {
                        String n = displayName(c, u);
                        File f = new File(dir, "picked-" + files.size() + ".apk");
                        l.status(t("Hazırlanıyor: ", "Preparing: ") + n);
                        copy(c, u, f);
                        files.add(f);
                        names.add(n.replaceAll("(?i)\\.apk$", ""));
                    }
                }

                l.status(t("TV'ye bağlanılıyor…", "Connecting to the TV…"));
                KeyPair kp = Adb.keys(c);
                adb = Adb.connect(kp, "zapla-phone@" + Build.MODEL, host, 90_000, () -> l.status(t(
                        "Yalnızca bu kurulum için başlattığınız ve tanıdığınız bağlantıyı onaylayın.",
                        "Approve only the connection you recognise and initiated for this installation.")));

                for (int i = 0; i < files.size(); i++) {
                    final String n = names.get(i);
                    String r = adb.install(files.get(i), (d, tot) -> l.status(String.format(Locale.getDefault(),
                            t("%s kuruluyor… %%%d", "Installing %s… %d%%"), n, tot == 0 ? 0 : d * 100 / tot)));
                    if (!r.startsWith("Success")) {
                        l.done(false, n + t(" kurulamadı: ", " could not be installed: ") + r);
                        return;
                    }
                }
                l.done(true, t("Kuruldu: ", "Installed: ") + android.text.TextUtils.join(", ", names));
            } catch (Adb.NeedsApproval e) {
                l.done(false, t("TV izin vermedi. Yeniden deneyin ve TV'deki soruyu onaylayın.",
                        "The TV didn't allow it. Try again and accept the prompt on the TV."));
            } catch (java.net.ConnectException | java.net.SocketTimeoutException | java.net.NoRouteToHostException e) {
                l.done(false, t("TV'ye bağlanılamadı. IP adresini ve TV'de USB (ağ) hata ayıklamanın açık olduğunu kontrol edin.",
                        "Couldn't connect to the TV. Check the IP address and that USB (network) debugging is on."));
            } catch (DownloadError e) {
                l.done(false, t("İndirilemedi (", "Download failed (") + e.getMessage() + t("). \"APK dosyalarını seç\" ile deneyin.",
                        "). Try \"Choose APK files\"."));
            } catch (Exception e) {
                l.done(false, t("Kurulum yarıda kaldı: ", "Installation stopped: ") + e.getMessage());
            } finally {
                if (adb != null) adb.close();
                File[] left = new File(c.getCacheDir(), "tv-apks").listFiles();
                if (left != null) for (File f : left) //noinspection ResultOfMethodCallIgnored
                    f.delete();
            }
        }, "tv-install").start();
    }

    // ------------------------------------------------------------------ files
    static final class DownloadError extends Exception { DownloadError(String m) { super(m); } }

    private static void download(String url, File to, Adb.Progress p) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10_000);
            h.setReadTimeout(30_000);
            h.setInstanceFollowRedirects(true);
            int code = h.getResponseCode();
            if (code != 200) throw new DownloadError("HTTP " + code);
            long total = h.getContentLengthLong();
            try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[64 * 1024];
                long done = 0, shown = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (done - shown > 1 << 20) { shown = done; p.on(done, total); }
                }
            }
        } catch (java.net.UnknownHostException e) {
            throw new DownloadError(t("internet yok", "no internet"));
        } finally {
            h.disconnect();
        }
    }

    private static void copy(Context c, Uri u, File to) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(u); OutputStream out = new FileOutputStream(to)) {
            if (in == null) throw new java.io.IOException("file");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static boolean isHome(Context c, Uri u) { return displayName(c, u).toLowerCase(Locale.ROOT).contains("home"); }

    static String displayName(Context c, Uri u) {
        try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) return cur.getString(0);
        } catch (Exception ignored) { }
        String s = u.getLastPathSegment();
        return s == null ? "APK" : s;
    }
}
