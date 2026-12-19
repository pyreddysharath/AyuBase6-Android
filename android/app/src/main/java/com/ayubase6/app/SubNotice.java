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
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.util.Calendar;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The end of a paid or gifted Premium, handled on the phone even when the app is closed.
 *  - 7 days and 1 day before the end (at 10 in the morning): one notice each, only when the plan will NOT renew (a cancelled Google Play
 *    subscription, or a gift). A Play subscription that renews by itself gets no notice.
 *  - At the end: a gift just ends. A Google Play subscription is checked with the Play Store app first (it may have renewed).
 *      renewed            -> the new end date is kept, the alarms are set again, nothing is said
 *      confirmed ended    -> one notice "has ended" and the reminders and alarms are paused
 *      no answer (offline)-> Premium stays on for up to 7 days; one gentle notice, and a new check once a day. On day 6 (10 AM) one more notice
 *                            "Connect to the internet today" if there is still no answer. After 7 days it ends.
 * The page hands over the end time (plan()) whenever the plan is known, and clears the pause as soon as a live plan is handed over.
 */
public class SubNotice extends BroadcastReceiver {
    private static final String PREFS = "ayu_sub", CH = "subscription", ACTION = "com.ayubase6.app.SUB_NOTICE";
    private static final long DAY = 86400000L, GRACE = 7 * DAY;

    /** end: when the plan ends (ms); renew: Play will renew it by itself; src: "play" or "gift"; on=false clears everything. */
    static void plan(Context c, long end, boolean renew, String src, boolean on) {
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        if (!on || end <= 0) {
            e.clear().apply();
            rearm(c);
            return;
        }
        long old = sp.getLong("end", 0L);
        e.putBoolean("renew", renew).putString("src", "gift".equals(src) ? "gift" : "play");
        if (old != end) { e.putLong("end", end).putBoolean("done", false).putBoolean("warned", false).putLong("retry", 0L); }
        if (end > System.currentTimeMillis()) e.putBoolean("paused", false).putBoolean("done", false);   // a live plan lifts the pause
        e.apply();
        rearm(c);
    }

    /** True from "confirmed ended" until a live plan is handed over: the reminder alarms stay quiet. */
    static boolean paused(Context c) {
        try { return prefs(c).getBoolean("paused", false); } catch (Throwable t) { return false; }
    }

    /** Sets the alarms again from the kept end time (also after a restart). */
    static void rearm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        SharedPreferences sp = prefs(c);
        long end = sp.getLong("end", 0L), now = System.currentTimeMillis();
        for (int i = 0; i < 5; i++) am.cancel(pending(c, i));
        if (end <= 0 || sp.getBoolean("done", false)) return;
        long[] at = { tenAm(end - 7 * DAY), tenAm(end - DAY), end, sp.getLong("retry", 0L), tenAm(end + 6 * DAY) };   // [4] = day 6 of the offline grace
        for (int i = 0; i < 5; i++) {
            if (at[i] > now) { try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at[i], pending(c, i)); } catch (Exception ignored) { } }
        }
        // the end has passed and no answer came yet (e.g. the phone was off): look again soon
        if (end <= now && sp.getLong("retry", 0L) <= now) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + 60000L, pending(c, 3)); } catch (Exception ignored) { }
        }
    }

    private static long tenAm(long t) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(t);
        cal.set(Calendar.HOUR_OF_DAY, 10); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static PendingIntent pending(Context c, int i) {
        return PendingIntent.getBroadcast(c, 7640 + i, new Intent(c, SubNotice.class).setAction(ACTION).putExtra("i", i),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context c = context.getApplicationContext();
        try {
            int i = intent.getIntExtra("i", -1);
            final SharedPreferences sp = prefs(c);
            final long end = sp.getLong("end", 0L);
            if (i < 0 || i > 4 || end <= 0 || sp.getBoolean("done", false)) return;
            final boolean gift = "gift".equals(sp.getString("src", "play")), renew = sp.getBoolean("renew", false);
            if (i <= 1) {   // 7 days / 1 day before
                if (renew && !gift) return;   // it renews by itself
                if (AnnouncementCheck.appVisible) return;
                int d = i == 0 ? 7 : 1;
                show(c, (gift ? "Your Premium access ends in " : "Your subscription ends in ") + d + (d == 1 ? " day" : " days"),
                    gift ? "Your data stays safe. Your reminders and alarms pause when it ends."
                         : "It is not set to renew. Open Google Play to renew and keep your reminders and alarms running.");
                return;
            }
            if (i == 4) {   // day 6 of the offline grace: still no answer from Google Play, one day left
                if (gift || !sp.getBoolean("warned", false) || AnnouncementCheck.appVisible) return;
                show(c, "Connect to the internet today", "We still could not check your subscription. Open the app online today to keep your reminders and alarms running.");
                return;
            }
            if (end > System.currentTimeMillis() + 60000L) return;   // not the end yet (an alarm from an older end date)
            if (gift) { ended(c, true); return; }
            check(c, end, goAsync());
        } catch (Throwable ignored) { }
    }

    /** The end has come for a Google Play subscription: ask the Play Store app before saying anything. */
    private static void check(final Context c, final long end, final PendingResult pr) {
        final AtomicBoolean once = new AtomicBoolean();
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable giveUp = () -> { if (once.compareAndSet(false, true)) { try { noAnswer(c, end); } catch (Throwable ignored) { } finally { try { pr.finish(); } catch (Throwable ignored) { } } } };
        h.postDelayed(giveUp, 8000L);
        try {
            AyuBilling.state(c, (avail, active, product, expiry, renewing, error) -> {
                if (!once.compareAndSet(false, true)) return;
                h.removeCallbacks(giveUp);
                try {
                    boolean answered = avail && (error == null || error.isEmpty());
                    if (answered && active && expiry > System.currentTimeMillis()) {   // renewed: keep the new end date, say nothing
                        prefs(c).edit().putLong("end", expiry).putBoolean("renew", renewing).putBoolean("done", false).putBoolean("warned", false).putLong("retry", 0L).putBoolean("paused", false).apply();
                        rearm(c);
                    } else if (answered) ended(c, false);
                    else noAnswer(c, end);
                } catch (Throwable ignored) { }
                finally { try { pr.finish(); } catch (Throwable ignored) { } }
            });
        } catch (Throwable t) { giveUp.run(); }
    }

    /** No answer from Google Play (offline, Play Store busy): keep Premium for up to 7 days, ask again once a day. */
    private static void noAnswer(Context c, long end) {
        SharedPreferences sp = prefs(c);
        long now = System.currentTimeMillis();
        if (now >= end + GRACE) { ended(c, false); return; }
        if (!sp.getBoolean("warned", false)) {
            sp.edit().putBoolean("warned", true).apply();
            if (!AnnouncementCheck.appVisible) show(c, "We could not check your subscription", "Please connect to the internet once and open the app. Your reminders and alarms keep running for now.");
        }
        sp.edit().putLong("retry", now + DAY).apply();
        rearm(c);
    }

    private static void ended(Context c, boolean gift) {
        SharedPreferences sp = prefs(c);
        sp.edit().putBoolean("done", true).putBoolean("paused", true).putLong("retry", 0L).apply();
        rearm(c);
        if (AnnouncementCheck.appVisible) return;
        show(c, gift ? "Your Premium access has ended" : "Your subscription has ended", "Your data is safe. Reminders and alarms are paused until you subscribe.");
    }

    private static void show(Context c, String title, String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "Subscription", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Notices before and when your Premium ends");
                nm.createNotificationChannel(ch);
            }
        }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 7650, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, CH))
            .setSmallIcon(R.drawable.ic_stat_lotus)
            .setLargeIcon(BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic_launcher))
            .setContentTitle(title).setContentText(text)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setColor(NotificationArt.REMINDERS.deep)
            .setContentIntent(pi).setAutoCancel(true);
        try { NotificationManagerCompat.from(c).notify(7660 + (int) (System.currentTimeMillis() % 1000), b.build()); } catch (SecurityException ignored) { }
    }
}
