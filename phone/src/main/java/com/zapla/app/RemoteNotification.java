package com.zapla.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Yayın sırasında bildirim ve kilit ekranında görünen TV kumandası. */
public class RemoteNotification extends BroadcastReceiver {
    private static final String CH = "remote";
    private static final int ID = 7;

    static void show(Context base, String title, boolean playing) {
        Context c = Lang.wrap(base);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, c.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.app_icon)
                .setContentTitle(title == null || title.isEmpty() ? c.getString(R.string.cast_ok) : title)
                .setContentText(Look.BRAND)
                .setContentIntent(open)
                .setOngoing(playing)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(action(c, "seekBy", -10, android.R.drawable.ic_media_rew, c.getString(R.string.notif_back)))
                .addAction(action(c, "toggle", 0, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? c.getString(R.string.notif_pause) : c.getString(R.string.notif_play)))
                .addAction(action(c, "seekBy", 10, android.R.drawable.ic_media_ff, c.getString(R.string.notif_fwd)))
                .addAction(action(c, "stop", 0, android.R.drawable.ic_menu_close_clear_cancel, c.getString(R.string.notif_stop)))
                .setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2));
        try { nm.notify(ID, b.build()); } catch (SecurityException ignored) { }   // bildirim izni yoksa sessizce geç
    }

    static void hide(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID);
    }

    private static Notification.Action action(Context c, String act, double value, int icon, String label) {
        Intent i = new Intent(c, RemoteNotification.class).setAction("zapla." + act + "." + value)
                .putExtra("action", act).putExtra("value", value);
        PendingIntent pi = PendingIntent.getBroadcast(c, (act + value).hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(c, icon), label, pi).build();
    }

    @Override
    public void onReceive(Context c, Intent i) {
        String act = i.getStringExtra("action");
        double value = i.getDoubleExtra("value", 0);
        String host = c.getSharedPreferences("tv", Context.MODE_PRIVATE).getString("host", null);
        if (act == null || host == null) return;
        if (act.equals("stop")) hide(c);
        PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                byte[] body = new JSONObject().put("action", act).put("value", value).toString().getBytes(StandardCharsets.UTF_8);
                HttpURLConnection h = (HttpURLConnection) new URL("http://" + host + ":" + Tv.PORT + "/control").openConnection();
                h.setConnectTimeout(3000);
                h.setReadTimeout(3000);
                h.setRequestMethod("POST");
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                String tok = c.getSharedPreferences("tv", Context.MODE_PRIVATE).getString("token", "");
                if (!tok.isEmpty()) h.setRequestProperty("X-Zapla-Token", tok);
                h.getOutputStream().write(body);
                h.getResponseCode();
                h.disconnect();
            } catch (Exception ignored) {
            } finally {
                pr.finish();
            }
        }).start();
    }
}
