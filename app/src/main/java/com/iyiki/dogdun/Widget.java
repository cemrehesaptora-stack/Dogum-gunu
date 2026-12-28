package com.iyiki.dogdun;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Ana ekranda sıradaki üç doğum günü. */
public class Widget extends AppWidgetProvider {
    private static final String MIDNIGHT = "com.iyiki.dogdun.MIDNIGHT";

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        if (MIDNIGHT.equals(i.getAction())) update(c);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        update(c);
    }

    static void update(Context c) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        ComponentName name = new ComponentName(c, Widget.class);
        if (manager.getAppWidgetIds(name).length == 0) return;
        RemoteViews views = new RemoteViews(c.getPackageName(), R.layout.widget);
        views.setTextViewText(R.id.body, list(c));
        views.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, 2,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        manager.updateAppWidget(name, views);
        // Gün değişince "kaç gün kaldı" yenilensin.
        long midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())
                .plusMinutes(1).toInstant().toEpochMilli();
        c.getSystemService(AlarmManager.class).set(AlarmManager.RTC, midnight,
                PendingIntent.getBroadcast(c, 3, new Intent(c, Widget.class).setAction(MIDNIGHT),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private static String list(Context c) {
        try {
            JSONArray people = new JSONArray(
                    c.getSharedPreferences("dg", Context.MODE_PRIVATE).getString("people", "[]"));
            LocalDate today = LocalDate.now();
            DateTimeFormatter format = DateTimeFormatter.ofPattern("d MMMM", new Locale("tr", "TR"));
            List<Object[]> rows = new ArrayList<>();
            for (int i = 0; i < people.length(); i++) {
                JSONObject p = people.getJSONObject(i);
                LocalDate born = LocalDate.parse(p.getString("date"));
                LocalDate next = born.withYear(today.getYear());
                if (next.isBefore(today)) next = born.withYear(today.getYear() + 1);
                long days = ChronoUnit.DAYS.between(today, next);
                rows.add(new Object[]{days, p.getString("name") + " · "
                        + (days == 0 ? "Bugün 🎉" : days + " gün (" + next.format(format) + ")")});
            }
            rows.sort((a, b) -> Long.compare((Long) a[0], (Long) b[0]));
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < Math.min(3, rows.size()); i++) {
                if (i > 0) text.append('\n');
                text.append(rows.get(i)[1]);
            }
            return rows.isEmpty() ? "Henüz kimse eklenmedi" : text.toString();
        } catch (Exception e) {
            android.util.Log.e("dg", "widget", e);
            return "Uygulamayı aç";
        }
    }
}
