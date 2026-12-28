package com.ayubase6.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

/**
 * The notification for an admin message (config/messages.json, see MessageCheck), and whether the app is on screen. Tapping the
 * notification opens the Announcements tab. Outside the sound hours set in Admin > GitHub the notification is silent.
 */
public final class Notice {
    private Notice() {}
    static final String CH = "announcements", CH_QUIET = "announcements_quiet";
    static volatile boolean appVisible = false;

    /** The app is open: the message is in front of the person as a card (and in the Announcements tab), so its notification leaves the tray. */
    static void clearTray(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            for (android.service.notification.StatusBarNotification n : nm.getActiveNotifications()) {
                String ch = n.getNotification() == null ? null : n.getNotification().getChannelId();
                if (CH.equals(ch) || CH_QUIET.equals(ch) || OccasionArt.WISH_CH.equals(ch)) nm.cancel(n.getTag(), n.getId());
            }
        } catch (Exception ignored) {}
    }

    static void notify(Context c, String id, String title, String msg) {
        if (ReminderScheduler.muted(c)) return;   // Mute notifications is on: no announcement or message pops up (they stay in the app)
        final boolean quiet = !MessageCheck.soundNow(c);   // outside the sound hours (Admin > GitHub; 9 am to 9 pm unless changed): shown, but with no sound
        final String chan = quiet ? CH_QUIET : CH;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && quiet && nm.getNotificationChannel(CH_QUIET) == null) {
                NotificationChannel q = new NotificationChannel(CH_QUIET, "Announcements (night, silent)", NotificationManager.IMPORTANCE_LOW);
                q.setDescription("News from Ayu Base6 received between 9 pm and 9 am, without sound");
                nm.createNotificationChannel(q);
            }
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "Announcements", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("News from Ayu Base6");
                nm.createNotificationChannel(ch);
            }
        }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(ReminderScheduler.EXTRA_KEY, "ann").putExtra(ReminderScheduler.EXTRA_SECTION, "announcements");
        PendingIntent pi = PendingIntent.getActivity(c, ("ann" + id).hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, chan))
            .setSmallIcon(R.drawable.ic_stat_lotus)      // the app's own mark, top left
            .setContentTitle(title.isEmpty() ? "Ayu Base6" : title)   // only the title: the message is read in the app
            .setColor(NotificationArt.REMINDERS.deep)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(title.isEmpty() ? "Ayu Base6" : title).setBigContentTitle(""))   // opened out, the whole title shows
            .addAction(0, "Read message", pi)
            .setContentIntent(pi).setAutoCancel(true);
        if (quiet) b.setPriority(NotificationCompat.PRIORITY_LOW);
        try { NotificationManagerCompat.from(c).notify(("ann" + id).hashCode(), b.build()); } catch (SecurityException ignored) {}
    }
}
