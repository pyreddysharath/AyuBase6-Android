package com.ayubase6.app;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.util.Calendar;

/**
 * Tells the person the free trial is ending, even when the app is closed: 7, 3 and 1 days before the end (at 10 in the morning)
 * and once when it ends. Four alarms in all, set when the page says a trial is running (the page hands over the end time) and
 * cancelled as soon as the person subscribes. Set again after a restart. Nothing is sent while the app is open.
 */
public class TrialNotice extends BroadcastReceiver {
    private static final String PREFS = "ayu_trial", CH = "trial", ACTION = "com.ayubase6.app.TRIAL_NOTICE";
    private static final int[] DAYS = {7, 3, 1, 0};   // days before the end; 0 is the end itself

    /** end: when the trial ends (ms); on false cancels everything. */
    static void plan(Context c, long end, boolean on) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putLong("end", on ? end : 0L).apply();
        rearm(c);
    }

    /** Sets the alarms again from the kept end time (also after a restart). */
    static void rearm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long end = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("end", 0L);
        for (int i = 0; i < DAYS.length; i++) {
            PendingIntent pi = pending(c, i);
            am.cancel(pi);
            if (end <= 0) continue;
            long at = when(end, DAYS[i]);
            if (at > System.currentTimeMillis()) {
                try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); } catch (Exception ignored) {}
            }
        }
    }

    private static long when(long end, int daysBefore) {
        if (daysBefore == 0) return end;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(end - daysBefore * 86400000L);
        cal.set(Calendar.HOUR_OF_DAY, 10); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static PendingIntent pending(Context c, int i) {
        return PendingIntent.getBroadcast(c, 7610 + i, new Intent(c, TrialNotice.class).setAction(ACTION).putExtra("i", i),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        try {
            int i = intent.getIntExtra("i", -1);
            long end = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("end", 0L);
            if (i < 0 || i >= DAYS.length || end <= 0 || AnnouncementCheck.appVisible) return;
            String title, text;
            if (DAYS[i] == 0) { title = "Your free trial has ended"; text = "Your data is safe. Reminders and alarms are paused until you subscribe."; }
            else {
                title = "Your free trial ends in " + DAYS[i] + (DAYS[i] == 1 ? " day" : " days");
                text = "Your data stays safe. Subscribe to keep your reminders and alarms running.";
            }
            show(c, title, text);
        } catch (Exception ignored) {}
    }

    private static void show(Context c, String title, String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "Free trial", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("A few notices before your free trial ends");
                nm.createNotificationChannel(ch);
            }
        }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 7620, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, CH))
            .setSmallIcon(R.drawable.ic_stat_lotus)
            .setLargeIcon(BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic_launcher))
            .setContentTitle(title).setContentText(text)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setColor(NotificationArt.REMINDERS.deep)
            .setContentIntent(pi).setAutoCancel(true);
        try { NotificationManagerCompat.from(c).notify(7630 + (int) (System.currentTimeMillis() % 1000), b.build()); } catch (SecurityException ignored) {}
    }
}
