package com.ayubase6.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Home screen widget: the next reminder and the one after it (from the reminders already on the phone, so it works offline).
 * Redrawn whenever the reminders are set again (ReminderScheduler.reschedule), and by Android every 30 minutes. Tapping it opens the app.
 * The logo is the festival logo while a festival icon is on.
 */
public class NextWidget extends AppWidgetProvider {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final int DAYS = 8;

    @Override
    public void onUpdate(final Context context, final AppWidgetManager mgr, final int[] ids) {
        final Context app = context.getApplicationContext();
        final PendingResult done = goAsync();
        new Thread(() -> { try { paint(app, mgr, ids); } catch (Throwable ignored) { } finally { done.finish(); } }, "ayu-widget").start();
    }

    /** Redraws every placed copy of the widget (safe to call from any background thread). */
    static void refresh(Context c) {
        try {
            Context app = c.getApplicationContext();
            AppWidgetManager mgr = AppWidgetManager.getInstance(app);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(app, NextWidget.class));
            if (ids != null && ids.length > 0) paint(app, mgr, ids);
        } catch (Throwable ignored) { }
    }

    private static String when(ZonedDateTime t, LocalDate today) {
        String h = t.format(TIME).toUpperCase(Locale.ENGLISH);
        LocalDate d = t.toLocalDate();
        if (d.equals(today)) return h;
        if (d.equals(today.plusDays(1))) return "Tomorrow " + h;
        return t.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + h;
    }

    private static String name(List<ReminderRules.Due> due) {
        String t = due.get(0).title == null ? "" : due.get(0).title.trim();
        if (t.isEmpty()) t = "Reminder";
        return due.size() > 1 ? t + " +" + (due.size() - 1) : t;
    }

    private static void paint(Context c, AppWidgetManager mgr, int[] ids) {
        String t1 = null, w1 = "", t2 = "";
        try {
            JSONObject rules = ReminderScheduler.loadRules(c);
            if (rules != null) {
                long now = System.currentTimeMillis() / 60000L;
                ZoneId zone = ZoneId.systemDefault();
                LocalDate today = LocalDate.now(zone);
                int found = 0;
                for (long t = now + 1; t <= now + DAYS * 1440L && found < 2; t++) {
                    List<ReminderRules.Due> due = ReminderRules.due(rules, ReminderScheduler.local(t), t);
                    if (due.isEmpty()) continue;
                    ZonedDateTime z = Instant.ofEpochMilli(t * 60000L).atZone(zone);
                    if (found == 0) { t1 = name(due); w1 = when(z, today); }
                    else t2 = "Then: " + name(due) + "  " + when(z, today);
                    found++;
                }
            }
        } catch (Throwable ignored) { }
        int logo = R.mipmap.ic_launcher_foreground;
        try {
            String f = OccasionArt.iconFolder(c);
            if (f != null) {
                int id = c.getResources().getIdentifier("ic_fest_" + f.toLowerCase(Locale.ROOT) + "_fg", "drawable", c.getPackageName());
                if (id != 0) logo = id;
            }
        } catch (Throwable ignored) { }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(ReminderScheduler.EXTRA_SECTION, "alerts");
        PendingIntent pi = PendingIntent.getActivity(c, 7313, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        for (int id : ids) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_next);
            v.setImageViewResource(R.id.wn_logo, logo);
            if (t1 == null) {
                v.setTextViewText(R.id.wn_title, "No reminder set");
                v.setTextViewText(R.id.wn_time, "Open the app to add one");
                v.setTextViewText(R.id.wn_then, "");
            } else {
                v.setTextViewText(R.id.wn_title, t1);
                v.setTextViewText(R.id.wn_time, w1);
                v.setTextViewText(R.id.wn_then, t2);
            }
            v.setOnClickPendingIntent(R.id.wn_root, pi);
            mgr.updateAppWidget(id, v);
        }
    }
}
