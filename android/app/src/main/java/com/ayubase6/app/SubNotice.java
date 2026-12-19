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
 *      confirmed ended    -> a grace of 3 days (config: grace, 1 to 7): Premium stays on, one notice, a new check once a day
 *      no answer (offline)-> the same grace: Premium stays on, one gentle notice "go online", a new check once a day
 *    On the last day of the grace (10 AM) one more notice "Reminders pause tomorrow". When the grace is over the plan ends: the reminders and
 *    alarms are paused and one notice says so (a last check with Google Play first: it may have renewed).
 * The page hands over the end time (plan()) whenever the plan is known, and clears the pause as soon as a live plan is handed over.
 */
public class SubNotice extends BroadcastReceiver {
    private static final String PREFS = "ayu_sub", CH = "subscription", ACTION = "com.ayubase6.app.SUB_NOTICE";
    private static final long DAY = 86400000L;

    /** The grace after the end date, in ms: 3 days unless the config file says otherwise (kept between 1 and 7). */
    static long grace(Context c) {
        int d = 3; try { d = prefs(c).getInt("cfg_grace", 3); } catch (Throwable ignored) { }
        return Math.max(1, Math.min(7, d)) * DAY;
    }
    private static boolean flag(Context c, String k) { try { return prefs(c).getBoolean(k, true); } catch (Throwable t) { return true; } }

    /** The switches and the grace length from the config file (the page hands them over with the plan). */
    static void cfg(Context c, int grace, boolean n7, boolean n1, boolean nDay, boolean nEnd) {
        try { prefs(c).edit().putInt("cfg_grace", Math.max(1, Math.min(7, grace))).putBoolean("cfg_n7", n7).putBoolean("cfg_n1", n1).putBoolean("cfg_nday", nDay).putBoolean("cfg_nend", nEnd).apply(); } catch (Throwable ignored) { }
    }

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
        if (old != end) { e.putLong("end", end).putBoolean("done", false).putBoolean("warned", false).putBoolean("gconf", false).putLong("retry", 0L); }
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
        for (int i = 0; i < 6; i++) am.cancel(pending(c, i));
        if (end <= 0 || sp.getBoolean("done", false)) return;
        long g = grace(c);
        long[] at = { tenAm(end - 7 * DAY), tenAm(end - DAY), end, sp.getLong("retry", 0L), tenAm(end + g - DAY), end + g };   // [4] = the last day of the grace, [5] = the end of the grace
        for (int i = 0; i < 6; i++) {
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
            if (i < 0 || i > 5 || end <= 0 || sp.getBoolean("done", false)) return;
            final boolean gift = "gift".equals(sp.getString("src", "play")), renew = sp.getBoolean("renew", false);
            if (i <= 1) {   // 7 days / 1 day before
                if (renew && !gift) return;   // it renews by itself
                if (AnnouncementCheck.appVisible || !flag(c, i == 0 ? "cfg_n7" : "cfg_n1")) return;
                int d = i == 0 ? 7 : 1;
                show(c, (gift ? "Your Premium access ends in " : "Your subscription ends in ") + d + (d == 1 ? " day" : " days"),
                    gift ? "Your data stays safe. Your reminders and alarms pause when it ends."
                         : "It is not set to renew. Open Google Play to renew and keep your reminders and alarms running.");
                return;
            }
            if (i == 4) {   // the last day of the grace: the plan has not come back, one day left
                long left = end + grace(c) - System.currentTimeMillis();
                if (gift || left <= 0 || left > 2 * DAY || !flag(c, "cfg_nday") || AnnouncementCheck.appVisible) return;
                show(c, "Reminders pause tomorrow", "Subscribe, or go online today, to keep your reminders and alarms running.");
                return;
            }
            if (i == 5) {   // the grace is over: a last look at Google Play, then the plan ends
                if (gift || end + grace(c) > System.currentTimeMillis() + 60000L) return;
                check(c, end, goAsync());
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
                        prefs(c).edit().putLong("end", expiry).putBoolean("renew", renewing).putBoolean("done", false).putBoolean("warned", false).putBoolean("gconf", false).putLong("retry", 0L).putBoolean("paused", false).apply();
                        rearm(c);
                    } else if (answered) {
                        if (System.currentTimeMillis() < end + grace(c) - 60000L) confirmedEnd(c, end); else ended(c, false);
                    }
                    else noAnswer(c, end);
                } catch (Throwable ignored) { }
                finally { try { pr.finish(); } catch (Throwable ignored) { } }
            });
        } catch (Throwable t) { giveUp.run(); }
    }

    /** Google Play says it has ended: Premium stays on for the grace; one notice, and a new look once a day (the person may subscribe again). */
    private static void confirmedEnd(Context c, long end) {
        SharedPreferences sp = prefs(c);
        long now = System.currentTimeMillis();
        if (!sp.getBoolean("gconf", false)) {
            sp.edit().putBoolean("gconf", true).apply();
            int d = (int) Math.max(1, (end + grace(c) - now + DAY - 1) / DAY);
            if (!AnnouncementCheck.appVisible && flag(c, "cfg_nend")) show(c, "Your subscription has ended", "Subscribe within " + d + (d == 1 ? " day" : " days") + " to keep your reminders and alarms running.");
        }
        sp.edit().putLong("retry", now + DAY).apply();
        rearm(c);
    }

    /** No answer from Google Play (offline, Play Store busy): keep Premium for the grace, ask again once a day. */
    private static void noAnswer(Context c, long end) {
        SharedPreferences sp = prefs(c);
        long now = System.currentTimeMillis();
        if (now >= end + grace(c) - 60000L) { ended(c, false); return; }
        if (!sp.getBoolean("warned", false)) {
            sp.edit().putBoolean("warned", true).apply();
            int d = (int) Math.max(1, (end + grace(c) - now + DAY - 1) / DAY);
            if (!AnnouncementCheck.appVisible && flag(c, "cfg_nend")) show(c, "Go online to confirm your subscription", "We could not check it. Your reminders and alarms keep running for " + d + (d == 1 ? " more day." : " more days."));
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
