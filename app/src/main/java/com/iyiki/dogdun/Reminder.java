package com.iyiki.dogdun;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import org.json.JSONArray;
import org.json.JSONObject;

public class Reminder extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        schedule(c);
        check(c);
        PendingResult pending = goAsync();
        Update.check(c, pending::finish);
    }

    /** index.html içindeki phone() ile aynı kural. */
    private static String phone(String raw) {
        String x = raw.replaceAll("\\D", "");
        if (x.startsWith("00")) return x.substring(2);
        if (x.startsWith("0")) return "90" + x.substring(1);
        if (x.length() == 10 && x.startsWith("5")) return "90" + x;
        return x;
    }

    static void schedule(Context c) {
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, c.getSharedPreferences("dg", Context.MODE_PRIVATE).getInt("hour", 10));
        at.set(Calendar.MINUTE, 0);
        PendingIntent p = PendingIntent.getBroadcast(c, 0, new Intent(c, Reminder.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        c.getSystemService(AlarmManager.class).setInexactRepeating(
                AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), AlarmManager.INTERVAL_DAY, p);
    }

    static synchronized void check(Context c) {
        Widget.update(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "dg", "Doğum günleri", NotificationManager.IMPORTANCE_DEFAULT));
        if (!nm.areNotificationsEnabled()) return;
        SharedPreferences prefs = c.getSharedPreferences("dg", Context.MODE_PRIVATE);
        try {
            JSONArray people = new JSONArray(prefs.getString("people", "[]"));
            LocalDate today = LocalDate.now();
            for (int i = 0; i < people.length(); i++) {
                JSONObject person = people.getJSONObject(i);
                String name = person.getString("name");
                LocalDate born = LocalDate.parse(person.getString("date"));
                LocalDate next = born.withYear(today.getYear());
                if (next.isBefore(today)) next = born.withYear(today.getYear() + 1);
                long days = ChronoUnit.DAYS.between(today, next);
                int step = days == 0 ? 0 : -1;
                for (String part : prefs.getString("days", "7,3,1").split(",")) {
                    if (part.isEmpty()) continue;
                    int v = Integer.parseInt(part);
                    if (v >= days && (step < 0 || v < step)) step = v;
                }
                if (step < 0) continue;
                String key = name + born + next + "_" + step;
                if (prefs.getBoolean(key, false)) continue;
                String text = days == 0 ? "Bugün " + name + " için doğum günü! Kutlamak için dokun 🎉"
                        : name + ": doğum gününe " + days + " gün kaldı";
                // Doğum günü bildirimi, dokununca o kişiyi kutlama ekranını açar.
                Intent intent = new Intent(c, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                if (days == 0) intent.putExtra("greet", name + "|" + person.getString("date"));
                PendingIntent open = PendingIntent.getActivity(c, days == 0 ? key.hashCode() : 0,
                        intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                Notification.Builder note = new Notification.Builder(c, "dg")
                        .setSmallIcon(android.R.drawable.ic_popup_reminder)
                        .setContentTitle("İyi ki Doğdun")
                        .setContentText(text)
                        .setStyle(new Notification.BigTextStyle().bigText(text))
                        .setContentIntent(open)
                        .setAutoCancel(true);
                if (days == 0) {
                    String phone = phone(person.optString("phone"));
                    String say = person.optString("say");
                    if (phone.isEmpty() || say.isEmpty()) {
                        note.addAction(new Notification.Action.Builder(null, "Kutla 🎉", open).build());
                    } else {
                        // Uygulamaya uğramadan, hazır mesajla WhatsApp açılır.
                        Intent wa = new Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://wa.me/" + phone + "?text=" + Uri.encode(say)));
                        note.addAction(new Notification.Action.Builder(null, "WhatsApp'tan kutla 🎉",
                                PendingIntent.getActivity(c, key.hashCode(), wa,
                                        PendingIntent.FLAG_IMMUTABLE
                                                | PendingIntent.FLAG_UPDATE_CURRENT)).build());
                    }
                }
                nm.notify(key.hashCode(), note.build());
                prefs.edit().putBoolean(key, true).apply();
            }
        } catch (Exception e) {
            android.util.Log.e("dg", "check", e);
        }
    }
}
