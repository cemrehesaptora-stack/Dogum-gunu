package com.iyiki.dogdun;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/** GitHub'daki son sürüm etiketine (apk-N, versionCode 100+N) bakar. */
class Update {
    private static final String REPO = "https://github.com/cemrehesaptora-stack/Dogum-gunu";
    private static final String API =
            "https://api.github.com/repos/cemrehesaptora-stack/Dogum-gunu/releases/latest";
    private static final long WAIT = 15 * 60 * 1000;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("dg", Context.MODE_PRIVATE);
    }

    static boolean available(Context c) {
        try {
            int installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
            int latest = prefs(c).getInt("latest", 0);
            return latest > 0 && 100 + latest > installed;
        } catch (Exception e) {
            Log.e("dg", "version", e);
            return false;
        }
    }

    static Intent download() {
        return new Intent(Intent.ACTION_VIEW,
                Uri.parse(REPO + "/releases/latest/download/app-debug.apk"));
    }

    /** Arka planda çalışır; bitince done her durumda çağrılır. */
    static void check(Context c, Runnable done) {
        new Thread(() -> {
            try {
                if (System.currentTimeMillis() - prefs(c).getLong("asked", 0) >= WAIT) fetch(c);
                notifyOnce(c);
            } catch (Exception e) {
                Log.e("dg", "update", e);
            } finally {
                done.run();
            }
        }).start();
    }

    private static void fetch(Context c) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(API).openConnection();
        http.setConnectTimeout(4000);
        http.setReadTimeout(4000);
        try (InputStream in = http.getInputStream()) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            for (int n = in.read(part); n > 0; n = in.read(part)) body.write(part, 0, n);
            String tag = new JSONObject(body.toString("UTF-8")).getString("tag_name");
            prefs(c).edit().putInt("latest", Integer.parseInt(tag.replace("apk-", "")))
                    .putLong("asked", System.currentTimeMillis()).apply();
        } finally {
            http.disconnect();
        }
    }

    private static synchronized void notifyOnce(Context c) {
        int latest = prefs(c).getInt("latest", 0);
        if (!available(c) || prefs(c).getInt("told", 0) == latest) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled()) return;
        nm.createNotificationChannel(new NotificationChannel(
                "upd", "Güncellemeler", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 1, download(),
                PendingIntent.FLAG_IMMUTABLE);
        nm.notify("update".hashCode(), new Notification.Builder(c, "upd")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Yeni sürüm hazır 🎉")
                .setContentText("İndirmek için dokun")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
        prefs(c).edit().putInt("told", latest).apply();
    }
}
