package com.zapla.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Telefondaki bir videoyu yerel ağda TV'ye sunar. Yalnızca seçilen dosya, tahmin edilemez bir adresten
 * verilir; ileri/geri sarma için bayt aralığı (Range) desteklenir. Süreç kapanmasın diye ön plan servisi.
 */
public class FileServer extends Service {
    @Override
    protected void attachBaseContext(Context base) {
        Context c = Lang.wrap(base);
        if (L.ctx == null) L.ctx = c;
        super.attachBaseContext(c);
    }

    private static ServerSocket server;
    private static final ExecutorService pool = Executors.newCachedThreadPool();
    private static volatile Uri uri;
    private static volatile String key = "", mime = "video/mp4";
    private static volatile long size = -1;
    private static Context app;

    /** Dosyayı paylaşıma açar ve TV'nin oynatacağı adresi döndürür (arka planda çağrılmalı). */
    static synchronized String share(Context c, Uri u) throws Exception {
        app = c.getApplicationContext();
        uri = u;
        key = UUID.randomUUID().toString().replace("-", "");
        String m = c.getContentResolver().getType(u);
        mime = m == null ? "video/mp4" : m;
        size = -1;
        if ("file".equals(u.getScheme()) && u.getPath() != null) size = new java.io.File(u.getPath()).length();
        else try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) size = cur.getLong(0);
        }
        if (size <= 0) try (ParcelFileDescriptor pfd = c.getContentResolver().openFileDescriptor(u, "r")) {
            if (pfd != null) size = pfd.getStatSize();   // boyut sorgusu desteklenmiyorsa dosyadan al
        }
        if (server == null || server.isClosed()) {
            server = new ServerSocket(0);
            pool.execute(FileServer::loop);
        }
        String ip = wifiIp(c);
        if (ip == null) throw new IllegalStateException(L.s(R.string.no_wifi_address));
        Intent svc = new Intent(c, FileServer.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(svc); else c.startService(svc);
        return "http://" + ip + ":" + server.getLocalPort() + "/v/" + key + "/" + Uri.encode(displayName(c, u));
    }

    /** Sayfada çözülmüş (blob:) listeler: TV bu metni telefondan alır. */
    private static final java.util.Map<String, String> texts = new java.util.concurrent.ConcurrentHashMap<>();

    /** Metni yerel ağda sunar ve adresini döndürür (arka planda çağrılmalı). */
    static synchronized String serveText(Context c, String text) throws Exception {
        if (app == null) app = c.getApplicationContext();
        if (server == null || server.isClosed()) {
            server = new ServerSocket(0);
            pool.execute(FileServer::loop);
        }
        String ip = wifiIp(c);
        if (ip == null) throw new IllegalStateException(L.s(R.string.no_wifi_address));
        String k = UUID.randomUUID().toString().replace("-", "");
        if (texts.size() > 40) texts.clear();
        texts.put(k, text);
        return "http://" + ip + ":" + server.getLocalPort() + "/p/" + k + ".m3u8";
    }

    static String displayName(Context c, Uri u) {
        if ("file".equals(u.getScheme()) && u.getLastPathSegment() != null) return u.getLastPathSegment();
        try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) return cur.getString(0);
        } catch (Exception ignored) { }
        return "video";
    }

    static String wifiIp(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
        if (lp == null) return null;
        for (LinkAddress la : lp.getLinkAddresses())
            if (la.getAddress() instanceof Inet4Address && !la.getAddress().isLoopbackAddress()) return la.getAddress().getHostAddress();
        return null;
    }

    private static void loop() {
        try {
            while (!server.isClosed()) {
                Socket s = server.accept();
                pool.execute(() -> handle(s));
            }
        } catch (Exception ignored) { }
    }

    private static void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(20000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            String req = line(in);
            if (req == null) return;
            String[] p = req.split(" ");
            String method = p[0], path = p.length > 1 ? p[1] : "";
            long start = 0, end = -1;
            boolean ranged = false;
            String l;
            while ((l = line(in)) != null && !l.isEmpty()) {
                if (l.toLowerCase(Locale.ROOT).startsWith("range:") && l.contains("bytes=")) {
                    String r = l.substring(l.indexOf("bytes=") + 6).trim();
                    String[] se = r.split("-", -1);
                    try {
                        if (!se[0].isEmpty()) start = Long.parseLong(se[0]);
                        if (se.length > 1 && !se[1].isEmpty()) end = Long.parseLong(se[1]);
                        ranged = true;
                    } catch (Exception ignored) { }
                }
            }
            OutputStream out = sock.getOutputStream();
            if (path.startsWith("/p/")) {   // sunulan liste metni
                String k = path.substring(3).replace(".m3u8", "");
                String t = texts.get(k);
                byte[] b = t == null ? new byte[0] : t.getBytes(StandardCharsets.UTF_8);
                String head = (t == null ? "HTTP/1.1 404 Not Found\r\n" : "HTTP/1.1 200 OK\r\n")
                        + "Content-Type: application/vnd.apple.mpegurl\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n";
                out.write(head.getBytes(StandardCharsets.US_ASCII));
                if (!method.equals("HEAD")) out.write(b);
                out.flush();
                return;
            }
            if (uri == null || !path.startsWith("/v/" + key + "/")) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            long total = size;
            if (end < 0 || (total > 0 && end >= total)) end = total > 0 ? total - 1 : -1;
            long len = end >= 0 ? end - start + 1 : -1;
            StringBuilder h = new StringBuilder();
            h.append(ranged && total > 0 ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n")
                    .append("Content-Type: ").append(mime).append("\r\n")
                    .append("Accept-Ranges: bytes\r\n")
                    .append("Connection: close\r\n");
            if (len >= 0) h.append("Content-Length: ").append(len).append("\r\n");
            if (ranged && total > 0) h.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(total).append("\r\n");
            h.append("\r\n");
            out.write(h.toString().getBytes(StandardCharsets.US_ASCII));
            if (method.equals("HEAD")) return;
            try (ParcelFileDescriptor pfd = app.getContentResolver().openFileDescriptor(uri, "r");
                 FileInputStream fis = new FileInputStream(pfd.getFileDescriptor())) {
                fis.getChannel().position(start);
                byte[] buf = new byte[256 * 1024];
                long left = len >= 0 ? len : Long.MAX_VALUE;
                int n;
                while (left > 0 && (n = fis.read(buf, 0, (int) Math.min(buf.length, left))) > 0) {
                    out.write(buf, 0, n);
                    left -= n;
                }
            }
            out.flush();
        } catch (Exception ignored) { }
    }

    private static String line(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1 && c != '\n') if (c != '\r') b.write(c);
        if (c == -1 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    // ---------------- ön plan servisi: paylaşım sürerken telefon süreci kapatılmasın
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("share") == null)
            nm.createNotificationChannel(new NotificationChannel("share", getString(R.string.share_channel), NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "share") : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.app_icon)
                .setContentTitle(getString(R.string.share_title))
                .setContentText(getString(R.string.share_text))
                .build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(9, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(9, n);
        return START_NOT_STICKY;
    }

    static void stop(Context c) {
        uri = null;
        c.stopService(new Intent(c, FileServer.class));
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
