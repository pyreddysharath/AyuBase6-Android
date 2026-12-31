package com.ayubase6.app;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import android.widget.RemoteViews;

import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Keeps one Android alarm set for the next minute at which a reminder is due.
 * When it rings, AlarmReceiver shows what is due and sets the alarm for the next one.
 * The rules are stored on the phone, so this works with the app closed and after a restart.
 */
final class ReminderScheduler {
    private ReminderScheduler() {}

    static final String TAG = "AyuReminders";
    static final String CHANNEL_REMINDERS = "reminders";
    static final String CHANNEL_REMINDERS_QUIET = "reminders_novib";
    static final String CHANNEL_UPDATES = "updates";
    static final String EXTRA_MINUTE = "ayu_minute";
    static final String EXTRA_KEY = "ayu_key";
    static final String EXTRA_SECTION = "ayu_section";
    private static final String PREFS = "ayu_reminders";
    private static final String PREF_RULES = "rules";
    private static final String PREF_NEXT = "next";
    private static final int ALARM_REQUEST = 7001;
    private static final int SEARCH_DAYS = 8;      // every rule repeats at least weekly
    private static final int MAX_LATE_MIN = 60;    // an alarm this late (phone was off) shows only what is still recent

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static JSONObject loadRules(Context c) {
        String s = prefs(c).getString(PREF_RULES, null);
        if (s == null) return null;
        try {
            JSONObject r = new JSONObject(s);
            JSONObject ck = r.optJSONObject("checks"), sh = wakeShift(c);   // a snoozed wake-up alarm moves today's checks
            if (ck != null && sh != null && ck.optBoolean("follow", true)) { ck.put("shiftDay", sh.optString("day")); ck.put("shiftMin", sh.optInt("min")); }
            return r;
        } catch (Exception e) { return null; }
    }

    /** Today's shift of the Checks times after the wake-up alarm was snoozed: {day, min}, or null. The app takes it over when it opens. */
    static JSONObject wakeShift(Context c) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("wakeShift", "{}"));
            String today = local(System.currentTimeMillis() / 60000L).day;
            return today.equals(o.optString("day")) && o.optInt("min", 0) > 0 ? o : null;
        } catch (Exception e) { return null; }
    }
    static void addWakeShift(Context c, int minutes) {
        try {
            JSONObject old = wakeShift(c);
            String today = local(System.currentTimeMillis() / 60000L).day;
            prefs(c).edit().putString("wakeShift", new JSONObject().put("day", today).put("min", (old == null ? 0 : old.optInt("min")) + minutes).toString())
                .putString("wakeTotal", new JSONObject().put("day", today).put("min", wakeTotal(c) + minutes).toString()).apply();   // wakeTotal stays when the app takes the shift over
        } catch (Exception ignored) {}
    }
    /** All minutes today's wake-up alarm has moved the day (snoozes and the final Stop); not cleared when the app takes the shift over. */
    static int wakeTotal(Context c) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("wakeTotal", "{}"));
            return local(System.currentTimeMillis() / 60000L).day.equals(o.optString("day")) ? Math.max(0, o.optInt("min", 0)) : 0;
        } catch (Exception e) { return 0; }
    }
    /** When the person got up today: {day, min (minute of the day), guess (true = from a snooze, not a Stop), ts}, or null. The app shows it under the Wake-up time. */
    static JSONObject wakeActual(Context c) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("wakeActual", "{}"));
            return local(System.currentTimeMillis() / 60000L).day.equals(o.optString("day")) ? o : null;
        } catch (Exception e) { return null; }
    }
    private static void saveWakeActual(Context c, int min, boolean guess) {
        try { prefs(c).edit().putString("wakeActual", new JSONObject().put("day", local(System.currentTimeMillis() / 60000L).day).put("min", min).put("guess", guess).put("w", wakeAlarmAt(c)).put("ts", System.currentTimeMillis()).toString()).apply(); } catch (Exception ignored) {}   // w = the alarm time then: today's checks stay on it if the alarm is changed later
    }
    private static int wakeAlarmAt(Context c) {
        try { JSONObject a = AlarmService.config(c, "alarm-wake"); return a == null ? -1 : a.optInt("at", -1); } catch (Exception e) { return -1; }
    }
    /** The Wake-up Alarm was snoozed: the time it rings next is the best guess of when the person is up (a Stop later replaces it). */
    static void wakeSnoozed(Context c) {
        int at = wakeAlarmAt(c); if (at < 0) return;
        JSONObject cur = wakeActual(c); if (cur != null && !cur.optBoolean("guess", true)) return;
        saveWakeActual(c, at + wakeTotal(c), true);
    }
    /** The person pressed Stop on the Wake-up Alarm: that is when the day starts. Only a Stop 0 to 3 hours after the alarm counts, and only the first one of the day. */
    static void wakeStopped(Context c) {
        int at = wakeAlarmAt(c); if (at < 0) return;
        JSONObject cur = wakeActual(c); if (cur != null && !cur.optBoolean("guess", true)) return;
        int now = local(System.currentTimeMillis() / 60000L).min, delta = now - at;
        if (delta < 0 || delta > 180) return;
        dayStartsAfter(c, delta);
        saveWakeActual(c, now, false);
        reschedule(c);
        fireStartCheck(c);
    }
    /** "Start my day" on the note before the Wake-up Alarm: the person is up now, so the day starts at this minute (the same as pressing Stop). */
    static void startMyDay(Context c, long ringMs) {
        try {
            int at = wakeAlarmAt(c);
            JSONObject cur = wakeActual(c);
            if (at >= 0) {   // every tap counts: the latest "Start my day" is when the day starts
                int now = local(System.currentTimeMillis() / 60000L).min, delta = now - at;
                if (delta <= 180) {
                    dayStartsAfter(c, delta);
                    saveWakeActual(c, now, false);
                }
            }
        } catch (Exception ignored) {}
        dismissUpcoming(c, ringMs);
        reschedule(c);
        fireStartCheck(c);
        AyuRemindersPlugin.alarmChanged();
    }
    /** "Start my day" on the Snoozed note of the Wake-up Alarm: up now, so the day starts at this minute and the snoozed ring is dropped. */
    static void startMyDaySnoozed(Context c, String key) {
        try {
            int at = wakeAlarmAt(c);
            JSONObject cur = wakeActual(c);
            if (at >= 0) {   // every tap counts: the latest "Start my day" is when the day starts
                int now = local(System.currentTimeMillis() / 60000L).min, delta = now - at;
                if (delta <= 180) {
                    dayStartsAfter(c, delta);
                    saveWakeActual(c, now, false);
                }
            }
        } catch (Exception ignored) {}
        cancelAlarmSnooze(c, key);
        fireStartCheck(c);
        AyuRemindersPlugin.alarmChanged();
    }
    /** The day starts `delta` minutes after the Wake-up alarm: the checks move by exactly that (also earlier than a snooze had moved them), and the first check ("palms") comes up now. */
    static void dayStartsAfter(Context c, int delta) {
        try {
            delta = Math.max(0, delta);
            int extra = delta - wakeTotal(c);
            if (extra != 0) {
                JSONObject ws = wakeShift(c);
                int pending = Math.max(0, (ws == null ? 0 : ws.optInt("min")) + extra);
                String today = local(System.currentTimeMillis() / 60000L).day;
                SharedPreferences.Editor ed = prefs(c).edit();
                if (pending > 0) ed.putString("wakeShift", new JSONObject().put("day", today).put("min", pending).toString()); else ed.remove("wakeShift");
                ed.putString("wakeTotal", new JSONObject().put("day", today).put("min", delta).toString()).apply();
            }
        } catch (Exception ignored) {}
    }
    /** The first check of the day ("Rub palms") is not sent by the clock while a Wake-up alarm is on: it comes up when the person acts on the alarm (Stop or "Start my day"). Once a day. */
    static final String START_CHECK = "palms";
    static void fireStartCheck(Context c) {
        try {
            JSONObject rules = loadRules(c); if (rules == null) return;
            String today = local(System.currentTimeMillis() / 60000L).day;
            if (today.equals(prefs(c).getString("startCheckDay", ""))) return;
            JSONObject ck = rules.optJSONObject("checks"); org.json.JSONArray items = ck == null ? null : ck.optJSONArray("items");
            if (items == null || !ReminderRules.dayAllowed(ck, local(System.currentTimeMillis() / 60000L).dow)) return;
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null || !START_CHECK.equals(it.optString("key")) || it.optBoolean("muted", false)) continue;
                org.json.JSONArray done = today.equals(ck.optString("doneDay")) ? ck.optJSONArray("done") : null;
                for (int k = 0; done != null && k < done.length(); k++) if (START_CHECK.equals(done.optString(k))) return;
                prefs(c).edit().putString("startCheckDay", today).apply();
                String title = it.optString("title", "Relax Your Eyes"), body = it.optString("body", "");
                show(c, "nudge-routine-" + START_CHECK, title, body, false, NotificationArt.forKey("routines", "routine-" + START_CHECK), "routines", "routine-" + START_CHECK, actionsFor("routine-" + START_CHECK));
                return;
            }
        } catch (Throwable ignored) {}
    }
    static void clearWakeShift(Context c) { prefs(c).edit().remove("wakeShift").apply(); }

    // ── Checks that only matter while the phone is in use ("Do not use mobile", "Sleep"): not sent to a phone that is put away ──
    static boolean onlyInUse(String key) { return key != null && key.matches("^routine-(end-|again-)?(nomobile|sleep)$"); }
    static boolean inUse(Context c) {
        try { android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE); return pm == null || pm.isInteractive(); }
        catch (Exception e) { return true; }
    }

    // ── A quiet note two hours before an alarm rings ("Alarm at 6:30 AM"), also on the lock screen ──
    /** Android 17 shows the app's launcher logo on the card instead of the small lotus; this asks it to keep the small, section-coloured icon (ignored where not allowed). */
    static NotificationCompat.Builder keepSmall(NotificationCompat.Builder b) {
        try { android.os.Bundle x = new android.os.Bundle(); x.putBoolean("android.app.preferSmallIcon", true); b.addExtras(x); } catch (RuntimeException ignored) { }
        return b;
    }
    static final String UPCOMING_TAG = "alarm-upcoming", A_REPOST = "com.ayubase6.app.REPOST_ALARM_NOTE";
    /** An alarm note (upcoming or snoozed) was swiped away: show it again. */
    static void repostAlarmNote(Context c, String key, String title, long atMs, String section) {
        boolean snoozed = false;   // a snoozed note comes back only while that snooze still exists (Stop / Dismiss remove it first)
        org.json.JSONArray sn = snoozes(c);
        for (int i = 0; key != null && i < sn.length(); i++) { JSONObject o = sn.optJSONObject(i); if (o != null && o.optBoolean("alarm", false) && key.equals(o.optString("key"))) snoozed = true; }
        if (snoozed && atMs > System.currentTimeMillis()) showSnoozed(c, key, title, atMs, section);
        else if (key == null) reschedule(c);   // the note before an alarm: rebuilt from the alarm rules (not if Dismiss was tapped)
    }
    static final String A_UP_START = "upcoming-start", A_UP_DISMISS = "upcoming-dismiss", PREF_UP_DISMISSED = "upDismissed", EXTRA_RING_MS = "ayu_ring_ms";
    /** The wake-up time was picked again on the clock (the same time): today's "Dismiss" / "Start my day" no longer skips that ring, so the alarm is armed again. */
    static void rearmWake(Context c) { rearmWake(c, true, false); }
    /** The wake-up alarm was picked again or changed. keepRef: today's "You woke up at" (a real Stop / Start my day) stays; otherwise it, the snooze shift and the snooze guess are forgotten.
     *  resetDay: the first check of the day (Rub palms) may come up again today. */
    static void rearmWake(Context c, boolean keepRef, boolean resetDay) {
        try {
            SharedPreferences.Editor e = prefs(c).edit().remove(PREF_UP_DISMISSED).remove(PREF_UP_DISMISSED_SET);
            if (!keepRef) e.remove("wakeActual").remove("wakeShift").remove("wakeTotal");
            if (resetDay) e.remove("startCheckDay");
            e.apply();
        } catch (Exception ignored) {}
        reschedule(c);
    }
    /** The "You woke up at" note was closed in the app: the phone forgets it too, so the next Stop / Start my day counts again. */
    static void wakeForget(Context c) {
        try { prefs(c).edit().remove("wakeActual").remove("wakeShift").remove("wakeTotal").apply(); } catch (Exception ignored) {}
        reschedule(c);
    }
    /** "Dismiss" on the note before an alarm: that ring is skipped (a repeating alarm rings next time as scheduled). */
    static void dismissUpcoming(Context c, long ringMs) {
        rememberDismissed(c, ringMs);
        cancel(c, UPCOMING_TAG); reschedule(c);
    }
    /** Every dismissed ring is remembered (not only the last one), so dismissing or acting on another alarm never brings an earlier dismissed note back. */
    private static void rememberDismissed(Context c, long ringMs) {
        try {
            org.json.JSONArray old = new org.json.JSONArray(prefs(c).getString(PREF_UP_DISMISSED_SET, "[]")), keep = new org.json.JSONArray();
            long nowMs = System.currentTimeMillis();
            for (int i = 0; i < old.length(); i++) { long v = old.optLong(i); if (v > nowMs - 3600000L && v != ringMs) keep.put(v); }   // rings long past are forgotten
            if (ringMs > 0) keep.put(ringMs);
            prefs(c).edit().putString(PREF_UP_DISMISSED_SET, keep.toString()).putLong(PREF_UP_DISMISSED, ringMs).apply();
        } catch (Exception e) { prefs(c).edit().putLong(PREF_UP_DISMISSED, ringMs).apply(); }
    }
    static boolean isDismissed(Context c, long ringMs) {
        if (ringMs <= 0) return false;
        if (prefs(c).getLong(PREF_UP_DISMISSED, 0) == ringMs) return true;
        try { org.json.JSONArray a = new org.json.JSONArray(prefs(c).getString(PREF_UP_DISMISSED_SET, "[]")); for (int i = 0; i < a.length(); i++) if (a.optLong(i) == ringMs) return true; } catch (Exception ignored) { }
        return false;
    }
    static final String PREF_UP_DISMISSED_SET = "upDismissedSet";
    private static final long UPCOMING_MS = 2 * 60 * 60000L;
    private static void upcoming(Context c, AlarmManager am, JSONObject rules, long now) {
        Intent wi = new Intent(c, AlarmReceiver.class).setAction("com.ayubase6.app.UPCOMING");
        PendingIntent wake = PendingIntent.getBroadcast(c, ALARM_REQUEST + 2, wi, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(wake);
        long ring = 0; String key = null, title = "";
        if (rules != null) for (long t = now + 1; t <= now + 1440L && ring == 0; t++) {
            for (ReminderRules.Due d : ReminderRules.due(rules, local(t), t))
                if (d.key.startsWith("alarm-") && AlarmService.config(c, d.key) != null) { ring = t; key = d.key; title = d.title; break; }
        }
        if (ring == 0) { cancel(c, UPCOMING_TAG); return; }
        long ms = ring * 60000L, left = ms - System.currentTimeMillis();
        if (isDismissed(c, ms)) { cancel(c, UPCOMING_TAG); return; }   // "Dismiss" was tapped for this ring
        if (left > UPCOMING_MS) {   // not yet: come back two hours before it
            cancel(c, UPCOMING_TAG);
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms - UPCOMING_MS, wake); } catch (Exception ignored) {}
            return;
        }
        NotificationManagerCompat nm = NotificationManagerCompat.from(c);
        if (!nm.areNotificationsEnabled()) return;
        ensureChannels(c);
        String sec = "alarm-wake".equals(key) ? "routines" : "alerts";
        NotificationArt.Theme theme = NotificationArt.forSection(sec);
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_KEY, key).putExtra(EXTRA_SECTION, sec);
        PendingIntent pi = PendingIntent.getActivity(c, idFor(UPCOMING_TAG), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String when = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new java.util.Date(ms));
        String name = noTime(title), label = "Alarm".equals(name) || name.isEmpty() ? "" : name;   // the title says it all; only a named alarm gets a second line
        Intent dis = new Intent(c, ActionReceiver.class).setAction("com.ayubase6.app.ACTION." + A_UP_DISMISS)
            .putExtra(ActionReceiver.EXTRA_ACTION, A_UP_DISMISS).putExtra(ActionReceiver.EXTRA_TAG, UPCOMING_TAG).putExtra(EXTRA_RING_MS, ms);
        PendingIntent disPi = PendingIntent.getBroadcast(c, idFor(UPCOMING_TAG) + 7, dis, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent st = new Intent(c, ActionReceiver.class).setAction("com.ayubase6.app.ACTION." + A_UP_START)
            .putExtra(ActionReceiver.EXTRA_ACTION, A_UP_START).putExtra(ActionReceiver.EXTRA_TAG, UPCOMING_TAG).putExtra(EXTRA_RING_MS, ms);
        PendingIntent stPi = PendingIntent.getBroadcast(c, idFor(UPCOMING_TAG) + 8, st, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, CHANNEL_UPDATES))
            .setSmallIcon(smallIcon(c))
            .setContentTitle("Alarm at " + when)
            .setContentText(label.isEmpty() ? null : label)
            .setLargeIcon(alarmIcon(c, theme))   // an alarm clock in the section's colour; a festival picture instead while a festival is on
            .setColor(NotificationArt.accentColor(c, theme)).setContentIntent(pi)
            .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true).setSilent(true)
            .setUsesChronometer(true).setChronometerCountDown(true).setWhen(ms).setShowWhen(true)
            .setTimeoutAfter(Math.max(1000L, ms - System.currentTimeMillis()))   // the note goes away at the ring time itself: the countdown never runs below 0:00
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDeleteIntent(PendingIntent.getBroadcast(c, idFor(UPCOMING_TAG) + 9, new Intent(c, ActionReceiver.class).setAction(A_REPOST).putExtra(ActionReceiver.EXTRA_ACTION, A_REPOST),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));   // swiped away: it comes back; only Dismiss removes it
        // The Wake-up Alarm (also when a Clock alarm is set for the same time: only the Wake-up Alarm rings): "Start my day" = I am up now
        boolean wakeKey = "alarm-wake".equals(key);
        // The buttons are drawn by the app so that they are in the section colour (the phone draws plain actions white)
        if (!colouredButtons(c, b, theme, "Alarm at " + when, label, "Dismiss", disPi, wakeKey ? "I\u2019m up" : null, wakeKey ? stPi : null)) {
            b.addAction(new NotificationCompat.Action.Builder(0, tinted(c, theme, "Dismiss"), disPi).setAuthenticationRequired(false).build());
            if (wakeKey) b.addAction(new NotificationCompat.Action.Builder(0, tinted(c, theme, "I\u2019m up"), stPi).setAuthenticationRequired(false).build());
            sectionTitle(c, b, theme, "Alarm at " + when, label);
        }
        try { nm.notify(idFor(UPCOMING_TAG), b.build()); } catch (SecurityException ignored) {}
    }

    static void saveRules(Context c, JSONObject rules) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (rules == null) e.remove(PREF_RULES); else e.putString(PREF_RULES, rules.toString());
        e.apply();
    }

    static long nextAt(Context c) { return prefs(c).getLong(PREF_NEXT, 0); }

    static ReminderRules.Local local(long epochMin) {
        ZonedDateTime z = Instant.ofEpochMilli(epochMin * 60000L).atZone(ZoneId.systemDefault());
        String day = String.format(Locale.US, "%04d-%02d-%02d", z.getYear(), z.getMonthValue(), z.getDayOfMonth());
        int dow = z.getDayOfWeek().getValue() % 7;   // Monday=1 ... Sunday=7 -> Sunday=0
        return new ReminderRules.Local(day, z.getHour() * 60 + z.getMinute(), dow);
    }

    static boolean canExact(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    private static PendingIntent alarmIntent(Context c, long minute) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction("com.ayubase6.app.REMINDER");
        i.putExtra(EXTRA_MINUTE, minute);
        return PendingIntent.getBroadcast(c, ALARM_REQUEST, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** The phone's alarm-clock alarm for a ringing alarm (its own request code, so it does not replace the alarm for the next due reminder). */
    private static PendingIntent ringIntent(Context c, long minute) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction("com.ayubase6.app.REMINDER");
        i.putExtra(EXTRA_MINUTE, minute);
        return PendingIntent.getBroadcast(c, ALARM_REQUEST + 3, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** What tapping the phone's time / next alarm opens: this alarm in Ayu Base6, or the phone's own Clock app. tapOut[0] = "app" or "clock". */
    /** What tapping the phone's alarm time opens. When the Care wake-up alarm and an Alarm & Clock alarm are due in the same minute, the Alarm & Clock alarm wins;
     *  with no such alarm at that minute it stays the wake-up alarm. Which alarm rings is not changed. */
    private static String tapKey(Context c, JSONObject rules, org.json.JSONArray sn, long t, String key) {
        if (!"alarm-wake".equals(key)) return key;
        try {
            if (rules != null) {
                // the rules drop every other alarm in a minute where the wake-up alarm is due (only it rings), so look again without the wake-up alarm
                JSONObject copy = new JSONObject(rules.toString());
                org.json.JSONArray all = copy.optJSONArray("alarms"), rest = new org.json.JSONArray();
                for (int i = 0; all != null && i < all.length(); i++) {
                    JSONObject al = all.optJSONObject(i);
                    if (al != null && !"wake".equals(al.optString("id"))) rest.put(al);
                }
                copy.put("alarms", rest);
                for (ReminderRules.Due d : ReminderRules.due(copy, local(t), t))
                    if (d.key.startsWith("alarm-") && AlarmService.config(c, d.key) != null) return d.key;
            }
            for (int i = 0; sn != null && i < sn.length(); i++) {
                JSONObject o = sn.optJSONObject(i);
                if (o != null && o.optLong("t") == t && o.optBoolean("alarm", false) && !"alarm-wake".equals(o.optString("key", "alarm-rem"))) return o.optString("key", "alarm-rem");
            }
        } catch (Exception ignored) {}
        return key;
    }

    private static PendingIntent showIntent(Context c, JSONObject rules, String ringKey, String[] tapOut) {
        String sec = "alarm-wake".equals(ringKey) ? "routines" : "alerts";
        Intent open = new Intent(c, MainActivity.class)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_KEY, ringKey).putExtra(EXTRA_SECTION, sec);
        // Clock → Alarm "Tapping the phone's time opens: Phone's Clock": the phone's own Clock app (if it has one)
        tapOut[0] = "app";
        if (rules != null && "clock".equals(rules.optString("alarmTap"))) {
            Intent clk = new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (clk.resolveActivity(c.getPackageManager()) != null) { open = clk; tapOut[0] = "clock"; }
        }
        return PendingIntent.getActivity(c, ALARM_REQUEST + 1, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Sets the alarm for the next due minute after now. Returns its time in ms, or 0 when nothing is due. */
    static long reschedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0;
        am.cancel(alarmIntent(c, 0));
        am.cancel(ringIntent(c, 0));
        JSONObject rules = loadRules(c);
        long next = 0, nextRing = 0;      // next = the next minute anything is due; nextRing = the next minute an alarm rings
        String nextRingKey = null;
        long now = System.currentTimeMillis() / 60000L;
        if (rules != null) {
            for (long t = now + 1; t <= now + SEARCH_DAYS * 1440L; t++) {
                java.util.List<ReminderRules.Due> due = ReminderRules.due(rules, local(t), t);
                if (due.isEmpty()) continue;
                if (next == 0) next = t;
                for (ReminderRules.Due d : due)
                    if (nextRing == 0 && d.key.startsWith("alarm-") && !isDismissed(c, t * 60000L) && AlarmService.config(c, d.key) != null) { nextRing = t; nextRingKey = d.key; }
                if (nextRing != 0) break;
            }
        }
        // "Not yet" asks again later: the earliest of those, if it comes first
        org.json.JSONArray sn = snoozes(c);
        for (int i = 0; i < sn.length(); i++) {
            JSONObject o = sn.optJSONObject(i);
            long t = o == null ? 0 : o.optLong("t");
            if (t > now && (next == 0 || t < next)) next = t;
            if (t > now && o.optBoolean("alarm", false) && (nextRing == 0 || t < nextRing)) { nextRing = t; nextRingKey = o.optString("key", "alarm-rem"); }
        }
        long clockMs = 0; String clockTap = "none";   // the alarm-clock alarm Android shows (status bar, lock screen) and what tapping it opens
        if (next > 0) {
            long ms = next * 60000L;
            PendingIntent pi = alarmIntent(c, next);
            try {
                // A ringing alarm is due: Android's alarm-clock alarm (on time even in deep sleep and battery saving,
                // and allowed to start ringing with the app closed); the alarm icon shows in the status bar.
                String ringKey = ringKeyAt(c, rules, sn, next);
                boolean rings = ringKey != null;
                if (canExact(c) && rings) {
                    String[] tap = new String[1];
                    PendingIntent show = showIntent(c, rules, tapKey(c, rules, sn, next, ringKey), tap);
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(ms, show), pi);
                    clockMs = ms; clockTap = tap[0];
                }
                else if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi);
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi);
                // Another reminder is due before the next alarm: the alarm still gets its own alarm-clock alarm,
                // so the phone shows it (lock screen, status bar) and it rings on time
                if (!rings && nextRing > 0 && nextRing != next && canExact(c)) {
                    String[] tap = new String[1];
                    PendingIntent show = showIntent(c, rules, tapKey(c, rules, sn, nextRing, nextRingKey), tap);
                    long rms = nextRing * 60000L;
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(rms, show), ringIntent(c, nextRing));
                    clockMs = rms; clockTap = tap[0];
                }
                if (clockMs > 0 && (prefs(c).getLong("loggedNext", 0) != clockMs || !clockTap.equals(prefs(c).getString("loggedTap", "")))) {   // once per alarm time (and again when the time-tap choice changes)
                    prefs(c).edit().putLong("loggedNext", clockMs).putString("loggedTap", clockTap).apply();
                    AlarmLog.add(c, "set:" + clockMs + ":" + (canExact(c) ? "clock" : "inexact") + ":" + clockTap);
                }
            } catch (SecurityException e) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi);
            }
        }
        // The alarm that was set is gone before its time (deleted or turned off): record it, so Help does not call it a missed alarm
        long loggedAt = prefs(c).getLong("loggedNext", 0);
        if (loggedAt > 0 && !alarmStillSet(c, rules, loggedAt / 60000L)) { prefs(c).edit().putLong("loggedNext", 0).apply(); AlarmLog.add(c, "cleared:" + loggedAt); }
        try { upcoming(c, am, rules, now); } catch (Exception ignored) {}
        long nextMs = next * 60000L;
        prefs(c).edit().putLong(PREF_NEXT, nextMs).apply();
        Log.i(TAG, "next reminder at " + (next > 0 ? Instant.ofEpochMilli(nextMs).toString() : "none") + (canExact(c) ? " (exact)" : " (inexact)"));
        return nextMs;
    }

    /** Is an enabled alarm still in the list for minute t? (false when it was deleted or turned off since it was set) */
    static boolean alarmStillSet(Context c, JSONObject rules, long t) {
        try {
            if (rules != null) for (ReminderRules.Due d : ReminderRules.due(rules, local(t), t))
                if (d.key.startsWith("alarm-") && AlarmService.config(c, d.key) != null) return true;
            org.json.JSONArray sn = snoozes(c);
            for (int i = 0; i < sn.length(); i++) { JSONObject o = sn.optJSONObject(i); if (o != null && o.optLong("t") == t) return true; }
        } catch (Exception ignored) { return true; }
        return false;
    }

    /** The alarm (Checks wake-up or Reminders alarm) that rings at minute t, or null. */
    static String ringKeyAt(Context c, JSONObject rules, org.json.JSONArray sn, long t) {
        try {
            if (rules != null) for (ReminderRules.Due d : ReminderRules.due(rules, local(t), t))
                if (d.key.startsWith("alarm-") && AlarmService.config(c, d.key) != null) return d.key;
            for (int i = 0; sn != null && i < sn.length(); i++) {
                JSONObject o = sn.optJSONObject(i);
                if (o != null && o.optLong("t") == t && o.optBoolean("alarm", false)) return o.optString("key", "alarm-rem");
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** The alarm for minute `target` rang: show what is due (latest per reminder), then set the next alarm. */
    static void onAlarm(Context c, long target) {
        try { onAlarmInner(c, target); }
        catch (Throwable t) { AlarmLog.add(c, "onAlarm-failed:" + t.getClass().getSimpleName()); }
        finally { try { reschedule(c); } catch (Throwable ignored) { } }
    }

    private static final java.util.concurrent.ScheduledExecutorService GAP = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();

    private static void onAlarmInner(Context c, long target) {
        if (SubNotice.paused(c)) return;   // the plan has ended (confirmed with Google Play): reminders and alarms stay quiet until a live plan is back
        JSONObject rules = loadRules(c);
        long now = System.currentTimeMillis() / 60000L;
        if (rules != null && target > 0) {
            long from = Math.max(target, now - MAX_LATE_MIN);
            Map<String, ReminderRules.Due> latest = new LinkedHashMap<>();
            Map<String, Long> dueAt = new java.util.HashMap<>();
            for (long t = from; t <= now; t++) {
                for (ReminderRules.Due d : ReminderRules.due(rules, local(t), t)) { latest.put(d.key, d); dueAt.put(d.key, t); }
            }
            int soundIdx = 0;
            for (Map.Entry<String, ReminderRules.Due> e : latest.entrySet()) {
                ReminderRules.Due d = e.getValue();
                // Checks → Alarm rings (only if it is due now, not hours late); everything else is a notification
                boolean isAlarm = d.key.startsWith("alarm-") && AlarmService.config(c, d.key) != null;
                if (isAlarm && isDismissed(c, dueAt.getOrDefault(d.key, 0L) * 60000L)) continue;   // "Dismiss" on the note: skip this ring
                if ("routine-palms".equals(d.key)) {   // the first check: once a day, either when Stop / Start my day started the day or, if neither was pressed, at its own time
                    String today = local(now).day;
                    if (today.equals(prefs(c).getString("startCheckDay", ""))) continue;
                    prefs(c).edit().putString("startCheckDay", today).apply();
                }
                long late = now - dueAt.getOrDefault(d.key, 0L);
                boolean ring = isAlarm && late <= 2;
                if (isAlarm && !ring) AlarmLog.add(c, "late:" + d.key + ":" + late);
                if (ring) { boolean ok = AlarmService.start(c, d.key, d.title, d.body, 0); AlarmLog.add(c, (ok ? "fired:" : "blocked:") + d.key); if (ok) continue; }
                if (onlyInUse(d.key) && !inUse(c)) continue;   // the phone is put away: no "Do not use mobile" / "Sleep" reminder
                try {
                    final NotificationArt.Theme art = NotificationArt.forKey(d.section, d.key);
                    if (soundIdx == 0) {
                        show(c, "nudge-" + d.key, d.title, d.body, false, art, d.section, d.key, actionsFor(d.key), d.vibrate, d.sound);
                    } else {
                        // Several due together: the sound plays once; the others appear quietly now and ring one by one, 45 s apart
                        show(c, "nudge-" + d.key, d.title, d.body, true, art, d.section, d.key, actionsFor(d.key), false, d.sound);
                        final ReminderRules.Due dd = d; final long gapSec = 45L * soundIdx; final Context app = c.getApplicationContext();
                        GAP.schedule(() -> { try { show(app, "nudge-" + dd.key, dd.title, dd.body, false, art, dd.section, dd.key, actionsFor(dd.key), dd.vibrate, dd.sound); } catch (Throwable ignored) { } },
                                gapSec, java.util.concurrent.TimeUnit.SECONDS);
                    }
                    soundIdx++;
                    if (!d.say.isEmpty() && NotificationManagerCompat.from(c).areNotificationsEnabled()) Speaker.say(c, d.say, d.voice, d.lang);
                } catch (Throwable t) { AlarmLog.add(c, "show-failed:" + d.key + ":" + t.getClass().getSimpleName()); }
            }
        }
        // "Not yet" reminders that are due now (or missed by less than an hour)
        org.json.JSONArray sn = snoozes(c), keep = new org.json.JSONArray();
        for (int i = 0; i < sn.length(); i++) {
            JSONObject o = sn.optJSONObject(i); if (o == null) continue;
            long t = o.optLong("t");
            if (t > now) { keep.put(o); continue; }
            if (o.optBoolean("alarm", false)) cancel(c, SNOOZE_TAG + o.optString("key"));   // the "Snoozed" note goes: it rings now
            if (o.optBoolean("alarm", false) && now - t <= 2 && (o.has("cfg") || AlarmService.config(c, o.optString("key")) != null)
                    && AlarmService.startSnoozed(c, o.optString("key"), o.optString("title"), o.optString("body"), o.optInt("count", 1), o.optString("cfg", ""))) continue;
            if (now - t <= MAX_LATE_MIN) {
                String k = o.optString("key");
                String sec = (k.startsWith("alarm-rem") || k.startsWith("med")) ? "alerts" : "routines";   // Reminders alarms: "rem", "rem-<id>"
                show(c, "nudge-" + k, o.optString("title"), o.optString("body"), false, NotificationArt.forKey(sec, k), sec, k, actionsFor(k));
            }
        }
        saveSnoozes(c, keep);
    }


    static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        try { for (NotificationChannel o : nm.getNotificationChannels()) if (o.getId().startsWith("tone_")) nm.deleteNotificationChannel(o.getId()); } catch (Exception ignored) {}
        if (nm.getNotificationChannel(CHANNEL_REMINDERS) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Eyes, Walk, Water, Eye Exercise, Checks and My Reminders");
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 200, 100, 200, 100, 200});
            ch.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CHANNEL_REMINDERS_QUIET) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_REMINDERS_QUIET, "Reminders (no vibration)", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Reminders whose Vibrate switch is off");
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ch.enableVibration(false);
            ch.setVibrationPattern(new long[]{0});
            ch.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CHANNEL_UPDATES) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_UPDATES, "Timers", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Countdowns that update quietly, such as the 20-second eye timer");
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
    }

    static int idFor(String tag) { return tag == null ? 0 : tag.hashCode(); }

    static void show(Context c, String tag, String title, String body, boolean silent, NotificationArt.Theme theme, String section, String tapKey) {
        show(c, tag, title, body, silent, theme, section, tapKey, new String[0]);
    }

    // ── Buttons on reminders, the same as the website's: Checks "✓ Done" / "Not yet", Eyes and Breathing "▶ Start"; a tap on the notification opens the reminder, where it can be turned off ──
    static final String A_DONE = "done", A_NOT_YET = "not-yet", A_TAKEN = "taken", A_SKIP = "skipped", A_SNOOZE10 = "snooze10";
    static String[] actionsFor(String key) {
        if ("routine-palms".equals(key)) return new String[]{A_PALMS_START, A_DONE, A_NOT_YET};   // Rub palms: Start begins the 10 s rub and the 30 s rest
        if (key.startsWith("routine-")) return new String[]{A_DONE, A_NOT_YET};
        if (key.matches("^med[A-Za-z0-9]+$")) return new String[]{A_TAKEN, A_SNOOZE10, A_SKIP};   // Medicine
        if ("break".equals(key)) return new String[]{A_EYES_START};   // Eyes (20-20-20): Start begins the 20-second countdown
        if ("breathe".equals(key)) return new String[]{A_BREATHE_START};   // Breathing: Start begins the 4 rounds
        return new String[0];   // the others have no buttons, as on the website
    }
    /** A button label in the section colour (Day Plan "✓ Done"). */
    /** A button label in bold (the colour is set on the text view). */
    private static CharSequence boldLabel(String label) {
        android.text.SpannableString s = new android.text.SpannableString(label);
        s.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, s.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }
    static CharSequence tinted(Context c, NotificationArt.Theme t, String label) {
        android.text.SpannableString s = new android.text.SpannableString(label);
        s.setSpan(new android.text.style.ForegroundColorSpan(NotificationArt.accentColor(c, t)), 0, s.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }
    private static String actionLabel(String a) {
        switch (a) {
            case A_DONE: return "✓ Done";
            case A_NOT_YET: return "Not yet";
            case A_TAKEN: return "✓ Taken";
            case A_SKIP: return "Skip";
            case A_SNOOZE10: return "Snooze";
            default: return "▶ Start";   // Eyes and Breathing
        }
    }

    static void show(Context c, String tag, String title, String body, boolean silent, NotificationArt.Theme theme, String section, String tapKey, String[] actions) {
        show(c, tag, title, body, silent, theme, section, tapKey, actions, true);
    }

    static void show(Context c, String tag, String title, String body, boolean silent, NotificationArt.Theme theme, String section, String tapKey, String[] actions, boolean vibrate) {
        show(c, tag, title, body, silent, theme, section, tapKey, actions, vibrate, "");
    }

    /** A channel per app tone (Android keeps the sound per channel), with and without vibration.
     *  "tn2_": the sound is named, not numbered (the old "tone_" channels could point at no file after an update: no sound). */
    static final String TONE_CH = "tn2_";
    static String toneChannel(Context c, String tone, boolean vibrate) {
        String id = TONE_CH + (tone.startsWith("content://") ? "u" + Integer.toHexString(tone.hashCode()) : tone) + (vibrate ? "" : "_nv");
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return id;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(id) != null) return id;
        NotificationChannel ch = new NotificationChannel(id, ("none".equals(tone) ? "Reminders · no sound" : "Checks · " + (tone.startsWith("content:") ? "phone sound" : tone)) + (vibrate ? "" : " (no vibration)"), NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Checks notifications with this sound");
        if ("none".equals(tone)) ch.setSound(null, null);   // No sound (vibrate only)
        else ch.setSound(AlarmService.notifTone(c, tone), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ch.enableVibration(vibrate);
        ch.setVibrationPattern(vibrate ? new long[]{0, 200, 100, 200, 100, 200} : new long[]{0});
        ch.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        return id;
    }


    /** Collapsed / lock-screen / heads-up notes are clipped by the phone at about 64 dp, so they show the whole title only (the message shows when the note is opened).
     *  With a button row under the title the title stays on one line and its size shrinks (down to 11 sp) until all of it fits; without buttons it may use two lines. */
    static void fitTitle(Context c, android.widget.RemoteViews v, int titleId, String title, boolean withRow) {
        try {
            android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
            float fs = c.getResources().getConfiguration().fontScale; if (fs < 0.8f) fs = 1f;
            float avail = Math.max(120f, dm.widthPixels / dm.density - 124f);
            int tl = title == null ? 0 : title.length();
            float sp = 14f;
            if (withRow) while (sp > 11f && tl * sp * fs * 0.58f > avail) sp -= 1f;
            v.setTextViewTextSize(titleId, android.util.TypedValue.COMPLEX_UNIT_SP, sp);
            v.setBoolean(titleId, "setSingleLine", false); v.setInt(titleId, "setMaxLines", withRow ? 1 : 2);
        } catch (Throwable ignored) { }
    }

    /** The reminder as the app draws it. Closed (`open` false): the whole title, with Start (or the countdown, Done / Not yet) right below it; no message text.
     *  Open: the title, the whole message, then Start (or the countdown, Done / Not yet) on the last line. */
    private static android.widget.RemoteViews offView(Context c, String title, String body, PendingIntent start, boolean open, long countMs, PendingIntent done, PendingIntent notYet, int tint, NotificationArt.Theme th) {
        android.widget.RemoteViews v = new android.widget.RemoteViews(c.getPackageName(), R.layout.notif_reminder);
        v.setTextViewText(R.id.nr_title, title == null ? "" : title);
        v.setTextViewText(R.id.nr_text, body == null ? "" : body);
        if (open) { v.setInt(R.id.nr_text, "setMaxLines", 10); if (body != null && body.length() > 240) v.setTextViewTextSize(R.id.nr_text, android.util.TypedValue.COMPLEX_UNIT_SP, 13f); }
        else {   // closed: the whole title, then (for a Health Break) one short line, then the buttons; the whole message shows when opened
            v.setViewVisibility(R.id.nr_text, android.view.View.GONE);
            boolean rowNow = start != null || countMs > 0 || done != null;
            int nb = (start != null && countMs <= 0 ? 1 : 0) + (countMs > 0 ? 1 : 0) + (done != null ? 1 : 0) + (notYet != null ? 1 : 0);
            Object[] sh = !rowNow ? null : fitShort(c, title, nb * 96f + 8f);   // the buttons keep their room first; the detail gets what is left
            if (sh != null) {
                v.setViewVisibility(R.id.nr_short, android.view.View.VISIBLE); v.setViewVisibility(R.id.nr_spacer, android.view.View.GONE);
                v.setTextViewText(R.id.nr_short, (String) sh[0]); v.setTextViewTextSize(R.id.nr_short, android.util.TypedValue.COMPLEX_UNIT_SP, (Float) sh[1]);
            }
            fitTitle(c, v, R.id.nr_title, title, start != null || countMs > 0 || done != null);
        }
        final boolean steps = open && stepsNow != null && stepsNow.length == 5 && countMs > 0;   // Breathing after Start (opened): heading, step rows, Rest box; the countdown is on the current row
        if (steps) {
            final int[] sid = {R.id.nr_s1, R.id.nr_s2, R.id.nr_s3, R.id.nr_s4, R.id.nr_s5}, cid = {R.id.nr_c1, R.id.nr_c2, R.id.nr_c3, R.id.nr_c4, R.id.nr_c5};
            v.setViewVisibility(R.id.nr_text, android.view.View.GONE);
            v.setViewVisibility(R.id.nr_steps, android.view.View.VISIBLE);
            v.setTextViewText(R.id.nr_hd, stepsHead == null ? "" : stepsHead); 
            android.text.SpannableStringBuilder dots = new android.text.SpannableStringBuilder();
            for (int r = 1; r <= BREATHE_ROUNDS; r++) { int st = dots.length(); dots.append("\u25CF"); dots.setSpan(new android.text.style.ForegroundColorSpan(r <= stepsRound ? tint : 0x66888888), st, dots.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); if (r < BREATHE_ROUNDS) dots.append(" "); }
            v.setTextViewText(R.id.nr_dots, dots);
            long cbase = android.os.SystemClock.elapsedRealtime() + stepsMs;
            for (int q = 0; q < 5; q++) {
                boolean has = stepsNow[q] != null;
                if (q == 4) v.setViewVisibility(R.id.nr_rest_row, has ? android.view.View.VISIBLE : android.view.View.GONE);
                if (!has) continue;
                v.setTextViewText(sid[q], stepsNow[q]);
                boolean cur = q == stepsCur;
                v.setViewVisibility(cid[q], cur ? android.view.View.VISIBLE : android.view.View.GONE);
                if (cur) { v.setTextColor(cid[q], tint); v.setChronometerCountDown(cid[q], true); v.setChronometer(cid[q], cbase, "%s", true); }
            }
            {   // heading and Rest in a light tone of the section colour (no box); Rest lines up with the rows above, with a gap before it
                int light = NotificationArt.night(c) ? android.graphics.Color.rgb((android.graphics.Color.red(tint) + 255) / 2, (android.graphics.Color.green(tint) + 255) / 2, (android.graphics.Color.blue(tint) + 255) / 2) : tint;
                v.setTextColor(R.id.nr_hd, light); v.setTextColor(R.id.nr_s5, light);
            }
            countMs = 0;   // no separate countdown row underneath
        }
        boolean counting = countMs > 0;   // Eyes (20-20-20) after Start: the countdown sits where the Start button was
        boolean row = start != null || counting || done != null;   // the buttons sit under the title, closed or open
        v.setViewVisibility(R.id.nr_row, row ? android.view.View.VISIBLE : android.view.View.GONE);
        if (open) v.setViewPadding(R.id.nr_row, 0, (int) (8 * c.getResources().getDisplayMetrics().density), 0, 0);   // closed keeps the row close under the title so the note stays within the phone's height
        breakArt(c, v, R.id.nr_art, R.id.nr_content, th, tint, !row && start != null && !counting, !open);   // collapsed with a Start button beside the text: no festival picture, so the title and text keep their room
        v.setViewVisibility(R.id.nr_off_side, android.view.View.GONE);
        v.setViewVisibility(R.id.nr_off, android.view.View.GONE);
        v.setViewVisibility(R.id.nr_start, start != null && !counting ? android.view.View.VISIBLE : android.view.View.GONE);
        v.setViewVisibility(R.id.nr_count, counting ? android.view.View.VISIBLE : android.view.View.GONE);
        if (counting) {
            long base = android.os.SystemClock.elapsedRealtime() + countMs;
            v.setChronometerCountDown(R.id.nr_count, true); v.setChronometer(R.id.nr_count, base, "%s", true);
        }
        // Day Plan: Done and Not yet are drawn here so that Done can be in the section colour
        v.setViewVisibility(R.id.nr_done, row && done != null ? android.view.View.VISIBLE : android.view.View.GONE);
        v.setViewVisibility(R.id.nr_notyet, row && notYet != null ? android.view.View.VISIBLE : android.view.View.GONE);
        if (done != null) v.setOnClickPendingIntent(R.id.nr_done, done);
        if (notYet != null) v.setOnClickPendingIntent(R.id.nr_notyet, notYet);
        // Start, the countdown and Done in the section colour
        for (int id : new int[]{R.id.nr_start, R.id.nr_count, R.id.nr_done, R.id.nr_notyet}) v.setTextColor(id, tint);
        if (start != null) { v.setOnClickPendingIntent(R.id.nr_start, start); }
        // The buttons look like the alarm's Snooze / Stop: the main one solid in the section colour with white text, the other a light tint with dark text
        if (th != null) {
            // A festival picture takes 56 dp at the right, so the buttons get a little narrower (a label never wraps)
            boolean fest = false; try { fest = false;   /* no festival picture in reminder notifications */ } catch (Throwable ignored) { }
            int sp = fest ? 8 : 16;
            for (int id : new int[]{R.id.nr_start, R.id.nr_done, R.id.nr_notyet}) v.setBoolean(id, "setSingleLine", true);
            if (fest) for (int id : new int[]{R.id.nr_start, R.id.nr_done, R.id.nr_notyet}) v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
            pillButton(c, v, R.id.nr_start, th, true, sp);
            pillButton(c, v, R.id.nr_done, th, true, sp);
            pillButton(c, v, R.id.nr_notyet, th, false, sp);
            if (notYet != null) v.setTextViewText(R.id.nr_notyet, boldLabel("Not yet"));
            if (row && start != null && !counting && done != null && notYet != null) {   // Rub palms: Start, Done and Not yet all fit on one line, in smaller, shorter buttons
                for (int id : new int[]{R.id.nr_start, R.id.nr_done, R.id.nr_notyet}) {
                    v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
                    if (android.os.Build.VERSION.SDK_INT >= 31) v.setViewLayoutHeight(id, 34f, android.util.TypedValue.COMPLEX_UNIT_DIP);
                    pillButton(c, v, id, th, id != R.id.nr_notyet, 12);
                }
            }
        }
        if (row) { int nb = (start != null && !counting ? 1 : 0) + (done != null ? 1 : 0) + (notYet != null ? 1 : 0); if (nb >= 2) artPlace(c, v, true); else if (nb == 1) artPlace(c, v, false); }   // the festival picture: bottom right beside a lone button; with two or more, at the right of the last line above them
        return v;
    }
    /** A notification button drawn like the alarm's Snooze / Stop: {@code main} = solid section colour, white text; otherwise a light tint of it with dark text. Android 12+ tints the pill; older phones get the soft pill. */
    static void pillButton(Context c, RemoteViews v, int id, NotificationArt.Theme t, boolean main, int sidePadDp) {
        float dn = c.getResources().getDisplayMetrics().density;
        int light = t == NotificationArt.REMINDERS ? 0xFFD8EFF9 : t == NotificationArt.ROUTINES ? 0xFFDDF0D2 : t == NotificationArt.BREAKS ? 0xFFD8EFF9 : t.g1;
        int dark = t == NotificationArt.REMINDERS ? 0xFF0F4A63 : t == NotificationArt.ROUTINES ? 0xFF244F10 : t == NotificationArt.BREAKS ? 0xFF0F4A63 : t.title;
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            v.setInt(id, "setBackgroundResource", R.drawable.btn_fill);
            v.setColorStateList(id, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(main ? t.ic1 : light));
            v.setTextColor(id, main ? 0xFFFFFFFF : dark);
        } else {
            v.setInt(id, "setBackgroundResource", NotificationArt.night(c) ? R.drawable.notif_pill_night : R.drawable.notif_pill_day);
            v.setTextColor(id, NotificationArt.titleColor(c, t));
        }
        // A roomy pill so the label is never cropped: a lone button gets 13 dp at the sides, buttons that share a line 9 dp (the right side a little more, for the bold letters' overhang)
        // measured on a phone: the letters are drawn about 4 dp further right than the left padding suggests and run about 7 dp into the right padding, so the left is trimmed and the right added to make the gap before and after the label look the same
        int pad = (int) ((sidePadDp >= 16 ? 15 : 10) * dn);
        v.setViewPadding(id, pad - (int) (4 * dn), (int) (2 * dn), pad + (int) (7 * dn), (int) (3 * dn));
    }
    /** The small icon beside the app name: the lotus, which Android fills with the notification's section colour. */
    static androidx.core.graphics.drawable.IconCompat smallIcon(Context c) {
        try { return androidx.core.graphics.drawable.IconCompat.createWithBitmap(art("mark", NotificationArt::mark)); }
        catch (Exception e) { return androidx.core.graphics.drawable.IconCompat.createWithResource(c, R.drawable.ic_stat_lotus); }
    }

    static void show(Context c, String tag, String title, String body, boolean silent, NotificationArt.Theme theme, String section, String tapKey, String[] actions, boolean vibrate, String sound) {
        show(c, tag, title, body, silent, theme, section, tapKey, actions, vibrate, sound, 0L);
    }

    // Breathing, after Start: the steps drawn as rows with the countdown on the current one (set just before show(), cleared right after)
    static String[] stepsNow = null; static int stepsCur = 0, stepsRound = 1; static String stepsHead = ""; static long stepsMs = 0;
    private static long nextTimeoutMs = 0;   // set just before show(): that one notification removes itself after this many ms
    /** Which Health Break icon the notification being built carries (null for every other notification). */
    private static final ThreadLocal<String> ART_KEY = new ThreadLocal<>();
    /** True while the notification being built shows both the Health Break icon (behind) and the festival picture (top right). */
    private static final ThreadLocal<Boolean> ART_BOTH = new ThreadLocal<>();
    /** Two or more buttons: the festival picture moves from the bottom right (beside the buttons) to the top right, so the buttons keep the full width. */
    private static void artTop(Context c, RemoteViews v) {
        try {
            if (Boolean.TRUE.equals(ART_BOTH.get())) return;   // a Health Break: the icon stays behind and the picture is already at the top right
            Bitmap fest = null;   // no festival picture in reminder notifications
            if (fest == null) return;
            float dn = c.getResources().getDisplayMetrics().density;
            v.setViewVisibility(R.id.nr_art, android.view.View.GONE);
            v.setViewPadding(R.id.nr_content, 0, 0, 0, 0);
            v.setImageViewBitmap(R.id.nr_art_top, fest);
            v.setViewVisibility(R.id.nr_art_top, android.view.View.VISIBLE);
            v.setViewPadding(R.id.nr_top, 0, 0, (int) (56 * dn), 0);   // the title and text stop before the picture; the button row below is not padded
        } catch (Throwable ignored) { }
    }
    /** The festival picture beside the buttons. One button: bottom right, level with it. Two or more: at the right of the last line of text, just above them. (Posture keeps its own old placement.) */
    private static void artPlace(Context c, RemoteViews v, boolean above) {
        try {
            if ("posture".equals(ART_KEY.get())) { if (above) artTop(c, v); return; }
            Bitmap fest = null;   // no festival picture in reminder notifications
            if (fest == null) return;
            if (!Boolean.TRUE.equals(ART_BOTH.get())) v.setViewVisibility(R.id.nr_art, android.view.View.GONE);   // without a Health Break icon, nr_art held the picture itself
            v.setViewPadding(R.id.nr_content, 0, 0, 0, 0);
            v.setViewPadding(R.id.nr_top, 0, 0, 0, 0);
            v.setViewVisibility(R.id.nr_art_top, android.view.View.GONE);
            v.setViewVisibility(above ? R.id.nr_art_row : R.id.nr_art_mid, android.view.View.GONE);
            v.setImageViewBitmap(above ? R.id.nr_art_mid : R.id.nr_art_row, fest);
            v.setViewVisibility(above ? R.id.nr_art_mid : R.id.nr_art_row, android.view.View.VISIBLE);
        } catch (Throwable ignored) { }
    }
    private static void breakArt(Context c, RemoteViews v, int viewId, int contentId, NotificationArt.Theme theme, int color) { breakArt(c, v, viewId, contentId, theme, color, false); }
    private static void breakArt(Context c, RemoteViews v, int viewId, int contentId, NotificationArt.Theme theme, int color, boolean noFest) { breakArt(c, v, viewId, contentId, theme, color, noFest, false); }
    /** collapsed: the closed note is short, so the icon is as small as the text and the usual crop at the edge would cut half of it; it moves in by the crop so the whole figure shows */
    private static void breakArt(Context c, RemoteViews v, int viewId, int contentId, NotificationArt.Theme theme, int color, boolean noFest, boolean collapsed) {
        try {
            // A festival on (occasions/ in GitHub): its picture takes the place of the faint Health Break icon, in the empty space at the right
            Bitmap fest = null;   // no festival picture in reminder notifications
            if (fest != null) {
                float dn = c.getResources().getDisplayMetrics().density;
                // Health Breaks (every section): the section's own icon stays faint behind the text, as without a festival; the festival picture sits small at the top right
                String bk = theme == NotificationArt.BREAKS ? ART_KEY.get() : null;
                Bitmap bi = bk == null ? null : BreakArt.icon(bk, color);
                if (bi != null) {
                    v.setImageViewBitmap(viewId, bi);
                    v.setViewVisibility(viewId, android.view.View.VISIBLE);
                    v.setImageViewBitmap(R.id.nr_art_top, fest);
                    v.setViewVisibility(R.id.nr_art_top, android.view.View.VISIBLE);
                    v.setViewPadding(contentId, 0, 0, 0, 0);
                    v.setViewPadding(R.id.nr_top, 0, 0, (int) (56 * dn), 0);   // the title and text stop before the picture; the button row below is not padded
                    ART_BOTH.set(true);
                    return;
                }
                v.setImageViewBitmap(viewId, fest);
                v.setViewPadding(viewId, (int) (68 * dn), (int) (2 * dn), 0, (int) (2 * dn));   // a 52 dp picture at the far right (the view is 120 dp wide and ends at the edge)
                v.setViewPadding(contentId, 0, 0, (int) (56 * dn), 0);   // the text stops before the picture
                v.setViewVisibility(viewId, android.view.View.VISIBLE);
                return;
            }
            String k = theme == NotificationArt.BREAKS ? ART_KEY.get() : null;
            Bitmap b = k == null ? null : BreakArt.icon(k, color);
            if (b == null) { v.setViewVisibility(viewId, android.view.View.GONE); return; }
            v.setImageViewBitmap(viewId, b);
            v.setViewVisibility(viewId, android.view.View.VISIBLE);
        } catch (Throwable ignored) { }
    }

    static void show(Context c, String tag, String title, String body, boolean silent, NotificationArt.Theme theme, String section, String tapKey, String[] actions, boolean vibrate, String sound, long countMs) {
        OccasionArt.next();   // each notification gets its own random festival picture
        BREAK_NOTE.set(theme == NotificationArt.BREAKS);   // only a Health Break note gets the short detail (not a personal reminder that happens to be named Walk or Water)
        ART_BOTH.set(false); { String bk0 = theme == NotificationArt.BREAKS ? BreakArt.norm(tapKey) : null; if (bk0 == null && theme == NotificationArt.BREAKS) bk0 = "stretch"; ART_KEY.set(bk0); }   // every Health Break gets its faint icon; one with no icon of its own gets the stretch figure
        ensureChannels(c);
        NotificationManagerCompat nm = NotificationManagerCompat.from(c);
        if (!nm.areNotificationsEnabled()) return;
        Intent open = new Intent(c, MainActivity.class)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_KEY, tapKey == null ? "" : tapKey)
            .putExtra(EXTRA_SECTION, section == null ? "" : section);
        PendingIntent pi = PendingIntent.getActivity(c, idFor(tag), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if ("break".equals(tapKey) && sound != null && !sound.isEmpty()) prefs(c).edit().putString("eyesSound", sound).apply();   // the end-of-timer sound follows the Eyes sound
        // Vibrate switch off: the same sound, without vibration (Android 8+ keeps vibration per channel)
        String channel = silent ? CHANNEL_UPDATES : (sound != null && !sound.isEmpty()) ? toneChannel(c, sound, vibrate) : (vibrate ? CHANNEL_REMINDERS : CHANNEL_REMINDERS_QUIET);
        NotificationCompat.Builder b = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, channel))
            .setSmallIcon(smallIcon(c))
            .setContentTitle(title)
            .setContentText(body)
            // No big logo at the top right: the section shows in the small icon, the title and the buttons
            .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
            .setColor(NotificationArt.accentColor(c, theme))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(silent)
            .setSilent(silent)
            .setCategory(silent ? NotificationCompat.CATEGORY_PROGRESS : NotificationCompat.CATEGORY_REMINDER)
            .setPriority(silent ? NotificationCompat.PRIORITY_LOW : NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(groupKey(theme))   // one stack per section, so Care and Reminders do not merge
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN);
        if (!silent && !vibrate) b.setVibrate(new long[]{0});   // Android 7 and older
        boolean checks = tapKey != null && (tapKey.startsWith("routine-") || tapKey.startsWith("alarm-"));
        if (checks) { b.setShowWhen(false); b.setContentTitle(noTime(title)); }   // the time is not repeated on the notification
        java.util.LinkedHashMap<String, PendingIntent> acts = new java.util.LinkedHashMap<>();
        boolean noDayPlanButtons = false;   // Care → "Just remind me": the Day Plan notification has no Done / Not yet
        try { JSONObject rr = loadRules(c); noDayPlanButtons = rr != null && !rr.optBoolean("routineButtons", true); } catch (Throwable ignored) { }
        for (String a : actions) {
            if (noDayPlanButtons && (A_DONE.equals(a) || A_NOT_YET.equals(a))) continue;
            Intent ai = new Intent(c, ActionReceiver.class).setAction("com.ayubase6.app.ACTION." + a)
                .putExtra(EXTRA_KEY, tapKey).putExtra(ActionReceiver.EXTRA_ACTION, a).putExtra(ActionReceiver.EXTRA_TAG, tag)
                .putExtra(ActionReceiver.EXTRA_TITLE, title).putExtra(ActionReceiver.EXTRA_BODY, body);
            acts.put(a, PendingIntent.getBroadcast(c, (tag + "|" + a).hashCode(), ai, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        // Care (My Day Plan and Health Breaks): closes by itself after the chosen minutes, when that is switched on
        long sweepMs = 0;   // when this notification removes itself, its section header is checked a moment later
        try { if ((theme == NotificationArt.ROUTINES || theme == NotificationArt.BREAKS) && !silent) { JSONObject ar = loadRules(c); int am = ar == null ? 0 : ar.optInt("autoDismissMin", 0); if (am > 0 && am <= 240) { b.setTimeoutAfter(am * 60000L); sweepMs = am * 60000L; } } } catch (Throwable ignored) { }
        if (nextTimeoutMs > 0) { b.setTimeoutAfter(nextTimeoutMs); sweepMs = nextTimeoutMs; nextTimeoutMs = 0; }
        sweepHooks(c, b, tag, sweepMs);
        // Posture check: the sitting picture opens under the text (the standard picture style, so its own buttons are normal buttons)
        boolean pic = false;
        if (tapKey != null && tapKey.endsWith("posture")) {
            try {
                android.graphics.BitmapFactory.Options bo = new android.graphics.BitmapFactory.Options(); bo.inSampleSize = 2; bo.inPreferredConfig = Bitmap.Config.RGB_565;   // 480x240: a full-size picture can be too large for the notification and made posting fail
                Bitmap bp = android.graphics.BitmapFactory.decodeResource(c.getResources(), R.drawable.posture_pic, bo);
                if (bp != null) {
                    int col = NotificationArt.titleColor(c, theme);
                    RemoteViews ps = stdView(c, col, title, body, 2, theme), pb = stdView(c, col, title, body, 8, theme);   // the text is drawn by the app, so none of it is cut; the picture sits under the text when opened
                    pb.setImageViewBitmap(R.id.ns_pic, bp); pb.setViewVisibility(R.id.ns_pic, android.view.View.VISIBLE);
                    b.setStyle(new NotificationCompat.DecoratedCustomViewStyle()).setCustomContentView(ps).setCustomBigContentView(pb).setCustomHeadsUpContentView(ps);
                    b.setLargeIcon((Bitmap) null);
                    pic = true;
                }
            } catch (Exception | OutOfMemoryError e) { pic = false; }
        }
        if (acts.containsKey(A_BREATHE_START)) breatheReset(c);   // a fresh Breathing card with Start: any earlier run stops here
        boolean own = false;
        if (!pic && (acts.containsKey(A_TAKEN) || acts.containsKey(A_EYES_START) || acts.containsKey(A_BREATHE_START) || acts.containsKey(A_DONE) || countMs > 0 || (tapKey != null && (tapKey.endsWith("break") || tapKey.endsWith("breathe"))))) {   // the app's own drawing: Start, the countdown, Done / Not yet
            try {
                PendingIntent start = acts.containsKey(A_EYES_START) ? acts.get(A_EYES_START) : acts.containsKey(A_PALMS_START) ? acts.get(A_PALMS_START) : acts.get(A_BREATHE_START), dn = acts.get(A_DONE), ny = acts.get(A_NOT_YET);
                int tint = NotificationArt.titleColor(c, theme);
                String viewBody = acts.containsKey(A_BREATHE_START) ? "" : body;   // Breathing, before Start: only the title and Start (the steps appear once it is started)
                android.widget.RemoteViews small = offView(c, title, viewBody, start, false, countMs, dn, ny, tint, theme), big = offView(c, title, viewBody, start, true, countMs, dn, ny, tint, theme);
                if (acts.containsKey(A_TAKEN)) for (android.widget.RemoteViews rv : new android.widget.RemoteViews[]{small, big}) {   // Medicine: Taken, Snooze, Skip as three tints of the section colour
                    rv.setViewVisibility(R.id.nr_med, android.view.View.VISIBLE);
                    rv.setOnClickPendingIntent(R.id.nr_taken, acts.get(A_TAKEN));
                    if (acts.containsKey(A_SNOOZE10)) rv.setOnClickPendingIntent(R.id.nr_snooze, acts.get(A_SNOOZE10)); else rv.setViewVisibility(R.id.nr_snooze, android.view.View.GONE);
                    if (acts.containsKey(A_SKIP)) rv.setOnClickPendingIntent(R.id.nr_skip, acts.get(A_SKIP)); else rv.setViewVisibility(R.id.nr_skip, android.view.View.GONE);
                }
                small.setTextColor(R.id.nr_title, NotificationArt.titleColor(c, theme)); big.setTextColor(R.id.nr_title, NotificationArt.titleColor(c, theme));
                b.setStyle(new NotificationCompat.DecoratedCustomViewStyle()).setCustomContentView(small).setCustomBigContentView(big).setCustomHeadsUpContentView(small);
                b.setLargeIcon((android.graphics.Bitmap) null);   // no picture at the top right: the text uses the full width
                own = true;
            } catch (Exception e) { own = false; }
        }
        if (!own && !pic) {
            if ("mind".equals(tapKey) || "preview:mind".equals(tapKey)) {   // Mind: the thought as a quote, in the chosen notification look
                String thought = (body == null || body.isEmpty()) ? (title == null ? "" : title) : body;
                b.setContentTitle("Mind").setContentText(thought);
                sectionTitle(c, b, theme, "Mind", "\u201C" + thought + "\u201D");
            } else sectionTitle(c, b, theme, checks ? noTime(title) : title, body);
        }
        if (!own && !pic && tag != null && tag.endsWith("test")) b.setLargeIcon((android.graphics.Bitmap) null);   // the test notification: no big logo, as in the newer notifications
        // Medicine with a prescription attached: its small picture shows on the notification
        if (tapKey != null && tapKey.matches("^(preview[-:]|nudge-)*med[A-Za-z0-9]+$")) {
            try {
                Bitmap rx = rxThumb(c, tapKey);
                if (rx != null) b.setLargeIcon(rx);
            } catch (Throwable ignored) { }
        }
        for (java.util.Map.Entry<String, PendingIntent> e : acts.entrySet()) {
            if (own && (A_EYES_START.equals(e.getKey()) || A_PALMS_START.equals(e.getKey()) || A_BREATHE_START.equals(e.getKey()) || A_DONE.equals(e.getKey()) || A_NOT_YET.equals(e.getKey()) || A_TAKEN.equals(e.getKey()) || A_SNOOZE10.equals(e.getKey()) || A_SKIP.equals(e.getKey()))) continue;   // already in the app's own drawing
            b.addAction(new NotificationCompat.Action.Builder(0, tinted(c, theme, actionLabel(e.getKey())), e.getValue()).setAuthenticationRequired(false).build());   // works from the lock screen without unlocking
        }
        try {
            nm.notify(idFor(tag), b.build());
            postSummary(c, theme);
        } catch (SecurityException e) {
            Log.w(TAG, "notification permission missing");
        } catch (Throwable t) {
            // Anything else (for example a picture too large for the notification) must not stop the reminders after it:
            // post the plain version and go on.
            AlarmLog.add(c, "notify-failed:" + tag + ":" + t.getClass().getSimpleName());
            try {
                b.setStyle(null).setCustomContentView(null).setCustomBigContentView(null).setCustomHeadsUpContentView(null);
                nm.notify(idFor(tag), b.build());
            } catch (Throwable ignored) { }
        }
    }

    /** The small prescription picture the app sent with the rules (rules.rx: medicine id → "data:image/jpeg;base64,…"). */
    static Bitmap rxThumb(Context c, String key) {
        try {
            JSONObject rr = loadRules(c); JSONObject rx = rr == null ? null : rr.optJSONObject("rx"); if (rx == null) return null;
            String k = key.replaceFirst("^(preview[-:]|nudge-)*med", "");
            // the medicine's own photo (key = id + "d" + dose) wins over the prescription picture (key = id)
            for (int pass = 0; pass < 2; pass++) {
            java.util.Iterator<String> it = rx.keys();
            while (it.hasNext()) {
                String mid = it.next();
                String clean = mid.replaceAll("[^A-Za-z0-9]", "");
                if (pass == 0 ? k.equals(clean) : k.startsWith(clean + "d")) {
                    String d = rx.optString(mid, ""); int i = d.indexOf("base64,"); if (i < 0) return null;
                    byte[] raw = android.util.Base64.decode(d.substring(i + 7), android.util.Base64.DEFAULT);
                    return android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.length);
                }
            }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /** A note with one or two buttons drawn by the app in the section colour (title and buttons; the phone draws plain action buttons white).
     *  Returns false if the layout could not be built, so the caller keeps the standard buttons. */
    private static boolean colouredButtons(Context c, NotificationCompat.Builder b, NotificationArt.Theme theme, String title, String body, String label1, PendingIntent p1, String label2, PendingIntent p2) {
        try {
            int tint = NotificationArt.titleColor(c, theme);
            RemoteViews[] vs = new RemoteViews[2];
            for (int k = 0; k < 2; k++) {
                RemoteViews v = offView(c, title, body, p1, true, 0L, null, null, tint, theme);
                v.setViewVisibility(R.id.nr_row, android.view.View.VISIBLE);
                v.setViewVisibility(R.id.nr_start, android.view.View.VISIBLE);
                v.setTextViewText(R.id.nr_start, boldLabel(label1));
                v.setViewVisibility(R.id.nr_notyet, p2 != null ? android.view.View.VISIBLE : android.view.View.GONE);
                if (p2 != null) { v.setTextViewText(R.id.nr_notyet, boldLabel(label2 + "\u200A\u200A\u200A")); /* a little slack so the last letter is never cut off */ v.setOnClickPendingIntent(R.id.nr_notyet, p2); v.setTextColor(R.id.nr_notyet, tint); }
                v.setViewVisibility(R.id.nr_text, k == 0 || body == null || body.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);   // closed (k 0): the title and the buttons; the message shows when opened
                v.setTextColor(R.id.nr_title, NotificationArt.night(c) ? 0xFFFFFFFF : 0xFF111111);   // title and text white (dark phones) or black; only the buttons carry the section colour
                v.setBoolean(R.id.nr_start, "setSingleLine", true); v.setBoolean(R.id.nr_notyet, "setSingleLine", true);
                // Like the alarm's Snooze / Stop: the last button (Stop / Start my day, or a lone Dismiss) is solid in the section colour, the first of two a light tint
                boolean two = label2 != null;
                artPlace(c, v, two);   // Dismiss + Start my day: the festival picture just above the buttons; a lone Dismiss: bottom right beside it
                boolean small = two;   // two buttons share one narrow line (the phone keeps room at the left for the icon and at the right for the arrow): always the compact size, so no label is ever cut   // "Start my day": a little smaller so the last letter is not cut off on a narrow lock screen
                if (small) { v.setTextViewTextSize(R.id.nr_start, android.util.TypedValue.COMPLEX_UNIT_SP, 12f); v.setTextViewTextSize(R.id.nr_notyet, android.util.TypedValue.COMPLEX_UNIT_SP, 12f); }
                pillButton(c, v, R.id.nr_start, theme, !two, small ? 12 : 16);
                if (two) pillButton(c, v, R.id.nr_notyet, theme, true, small ? 12 : 16);
                if (k == 0) { fitTitle(c, v, R.id.nr_title, title, true); v.setViewPadding(R.id.nr_row, 0, 0, 0, 0); }   // closed: the whole title on one line, the buttons right under it
                else { v.setBoolean(R.id.nr_title, "setSingleLine", false); v.setInt(R.id.nr_title, "setMaxLines", 2); }   // opened: a long title wraps instead of being cut
                vs[k] = v;
            }
            b.setLargeIcon((android.graphics.Bitmap) null);   // the title and the buttons need the full width: no picture at the right (as in the other app notes)
            b.setStyle(new NotificationCompat.DecoratedCustomViewStyle()).setCustomContentView(vs[0]).setCustomBigContentView(vs[1]).setCustomHeadsUpContentView(vs[0]);
            return true;
        } catch (Exception e) { return false; }
    }

    /** Title in the section colour (light shade in dark mode), text in the system colour: the app draws the notification text. */
    static void sectionTitle(Context c, NotificationCompat.Builder b, NotificationArt.Theme t, String title, String body) {
        try {
            int col = NotificationArt.titleColor(c, t);
            RemoteViews small = stdView(c, col, title, body, 2, t), big = stdView(c, col, title, body, 8, t);
            b.setStyle(new NotificationCompat.DecoratedCustomViewStyle()).setCustomContentView(small).setCustomBigContentView(big).setCustomHeadsUpContentView(small);
        } catch (Exception e) { /* keep the standard notification */ }
    }
    /** The short detail a collapsed Health Break note shows under its title, longest wording first (the whole message shows when opened); null for any other note. */
    private static final ThreadLocal<Boolean> BREAK_NOTE = new ThreadLocal<>();
    static String[] shortVariants(String title) {
        if (title == null || !Boolean.TRUE.equals(BREAK_NOTE.get())) return null;
        String t = title.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.contains("exercise")) return new String[]{"Follow the dot for 30 seconds", "Follow the dot, 30 sec", "Follow the dot"};
        if (t.contains("left")) return null;   // the running Eyes timer
        if (t.startsWith("eyes")) return new String[]{"Look 20 ft away for 20 sec", "Look 20 ft away", "Look far away"};
        if (t.equals("walk")) return new String[]{"Walk or stretch for 2\u20135 min", "Walk or stretch 2\u20135 min", "Walk 2\u20135 min"};
        if (t.equals("water")) return new String[]{"Drink 200\u2013300 ml of water", "Drink 200\u2013300 ml", "Drink water"};
        if (t.startsWith("posture")) return new String[]{"Sit tall, shoulders relaxed", "Sit tall, relax", "Sit tall"};
        if (t.equals("stretch")) return new String[]{"Neck, shoulders and wrists", "Neck, shoulders, wrists", "Stretch 1\u20132 min"};
        if (t.equals("breathing")) return new String[]{"Box breathing, 4 rounds", "Box breathing", "Breathe slowly"};
        return null;
    }
    /** The wording of the short detail that fits {room} dp of this phone's width and text size, and the text size to draw it at (13 sp, else 12 sp); null when none fits (then no detail is shown, never a cut one). */
    static Object[] fitShort(Context c, String title, float reservedDp) {
        String[] vs = shortVariants(title);
        if (vs == null) return null;
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float fs = c.getResources().getConfiguration().fontScale; if (fs < 0.8f) fs = 1f;
        float avail = dm.widthPixels / dm.density - 124f - reservedDp;   // the icon at the left and the arrow at the right keep about 124 dp
        for (float sp : new float[]{13f, 12f}) for (String v : vs) if (v.length() * sp * fs * 0.58f <= avail) return new Object[]{v, sp};
        return null;
    }
    private static RemoteViews stdView(Context c, int col, String title, String body, int lines, NotificationArt.Theme t) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.notif_std);
        breakArt(c, v, R.id.ns_art, R.id.ns_content, t, col, true, lines <= 2);   // the standard notes (Walk, Water, Eyes...) carry no festival picture
        v.setTextViewText(R.id.ns_title, title == null ? "" : title);
        v.setTextColor(R.id.ns_title, col);
        boolean has = body != null && !body.isEmpty();
        Object[] sh = lines <= 2 && has ? fitShort(c, title, 0f) : null;
        v.setViewVisibility(R.id.ns_text, (has && lines > 2) || sh != null ? android.view.View.VISIBLE : android.view.View.GONE);   // collapsed / lock screen / heads-up: the title and, for a Health Break, one short detail that fits; the whole message shows when opened
        if (sh != null) { v.setTextViewText(R.id.ns_text, (String) sh[0]); v.setTextViewTextSize(R.id.ns_text, android.util.TypedValue.COMPLEX_UNIT_SP, (Float) sh[1]); v.setInt(R.id.ns_text, "setMaxLines", 1); }
        if (lines <= 2) fitTitle(c, v, R.id.ns_title, title, false);
        else { if (has) v.setTextViewText(R.id.ns_text, body); v.setInt(R.id.ns_text, "setMaxLines", 10); if (body != null && body.length() > 240) v.setTextViewTextSize(R.id.ns_text, android.util.TypedValue.COMPLEX_UNIT_SP, 13f); }
        return v;
    }

    // Small pictures drawn once and kept (the alarm picture).
    private static final java.util.Map<String, Bitmap> ART = new java.util.HashMap<>();
    /** The picture at the top right of an alarm note (the one before it rings, the snoozed one, the ringing one): a festival picture while a festival is on, else the alarm clock. */
    static Bitmap alarmIcon(Context c, NotificationArt.Theme theme) {
        /* no festival picture in reminder notifications */
        return art("alarm" + theme.key(), () -> NotificationArt.alarm(theme));
    }
    private static synchronized Bitmap art(String k, java.util.function.Supplier<Bitmap> make) {
        Bitmap b = ART.get(k); if (b == null) { b = make.get(); ART.put(k, b); } return b;
    }

    // ── What a notification button does, on the phone, even with the app closed ──
    private static final String PREF_SNOOZE = "snoozes", PREF_PENDING = "pending";
    static synchronized org.json.JSONArray snoozes(Context c) {
        try { return new org.json.JSONArray(prefs(c).getString(PREF_SNOOZE, "[]")); } catch (Exception e) { return new org.json.JSONArray(); }
    }
    static synchronized void saveSnoozes(Context c, org.json.JSONArray a) { prefs(c).edit().putString(PREF_SNOOZE, a.toString()).apply(); }

    /** Actions the app itself must also apply (tick the activity, turn its switch off) when it is next open. */
    static synchronized org.json.JSONArray takePending(Context c) {
        org.json.JSONArray a;
        try { a = new org.json.JSONArray(prefs(c).getString(PREF_PENDING, "[]")); } catch (Exception e) { a = new org.json.JSONArray(); }
        prefs(c).edit().remove(PREF_PENDING).apply();
        return a;
    }
    private static synchronized void addPending(Context c, String key, String action) {
        org.json.JSONArray a;
        try { a = new org.json.JSONArray(prefs(c).getString(PREF_PENDING, "[]")); } catch (Exception e) { a = new org.json.JSONArray(); }
        try {
            long now = System.currentTimeMillis();
            a.put(new JSONObject().put("key", key).put("action", action).put("at", now).put("day", local(now / 60000L).day));
        } catch (Exception ignored) {}
        org.json.JSONArray keep = new org.json.JSONArray();   // the last 50 are plenty
        for (int i = Math.max(0, a.length() - 50); i < a.length(); i++) keep.put(a.opt(i));
        prefs(c).edit().putString(PREF_PENDING, keep.toString()).apply();
    }

    static void applyAction(Context c, String key, String action, String tag, String title, String body) {
        if (key == null) key = "";
        JSONObject rules = loadRules(c);
        long now = System.currentTimeMillis() / 60000L;
        String today = local(now).day;
        try {
            if (A_DONE.equals(action) && key.startsWith("routine-")) {
                mutate(rules, key, action, today);
                dropSnooze(c, "routine-" + key.replaceFirst("^routine-(end-|again-)?", ""));
                addPending(c, key, action);
            } else if (A_NOT_YET.equals(action) && key.startsWith("routine-")) {
                String item = key.replaceFirst("^routine-(end-|again-)?", "");
                org.json.JSONArray sn = snoozes(c), keep = new org.json.JSONArray();
                for (int i = 0; i < sn.length(); i++) { JSONObject o = sn.optJSONObject(i); if (o != null && !("routine-" + item).equals(o.optString("key"))) keep.put(o); }
                String b = body == null ? "" : body;
                keep.put(new JSONObject().put("t", now + 15).put("key", "routine-" + item)
                    .put("title", title == null ? "" : title).put("body", b.startsWith("Still to do: ") ? b : "Still to do: " + b));
                saveSnoozes(c, keep);
            } else if ((A_TAKEN.equals(action) || A_SKIP.equals(action)) && key.startsWith("med")) {
                addPending(c, key, action);   // the app writes it into the Medicine history
            } else if (A_SNOOZE10.equals(action) && key.startsWith("med")) {
                org.json.JSONArray sn = snoozes(c), keep = new org.json.JSONArray();
                for (int i = 0; i < sn.length(); i++) { JSONObject o = sn.optJSONObject(i); if (o != null && !key.equals(o.optString("key"))) keep.put(o); }
                keep.put(new JSONObject().put("t", now + 10).put("key", key).put("title", title == null ? "" : title).put("body", body == null ? "" : body));
                saveSnoozes(c, keep);
            }
        } catch (Exception e) { Log.w(TAG, "action " + action + " failed", e); }
        if (rules != null) saveRules(c, rules);
        if (tag != null) cancel(c, tag);
        reschedule(c);
    }
    /** The change a button makes to the stored rules (Done: ticked for today). */
    private static void mutate(JSONObject rules, String key, String action, String today) throws org.json.JSONException {
        if (rules == null) return;
        if (A_DONE.equals(action) && key.startsWith("routine-")) {
            String item = key.replaceFirst("^routine-(end-|again-)?", "");
            JSONObject ck = rules.optJSONObject("checks");
            if (ck == null) return;
            if (!today.equals(ck.optString("doneDay"))) { ck.put("doneDay", today); ck.put("done", new org.json.JSONArray()); }
            org.json.JSONArray done = ck.optJSONArray("done");
            if (done == null) { done = new org.json.JSONArray(); ck.put("done", done); }
            for (int i = 0; i < done.length(); i++) if (item.equals(done.optString(i))) return;
            done.put(item);
        }
    }

    /**
     * New rules from the app while button actions are still waiting for it: keep those actions in force,
     * so the app's older state cannot switch a reminder back on before it has applied them.
     */
    static synchronized void keepPendingInForce(Context c, JSONObject rules) {
        if (rules == null) return;
        org.json.JSONArray a;
        try { a = new org.json.JSONArray(prefs(c).getString(PREF_PENDING, "[]")); } catch (Exception e) { return; }
        String today = local(System.currentTimeMillis() / 60000L).day;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i); if (o == null) continue;
            if (A_DONE.equals(o.optString("action")) && !today.equals(o.optString("day"))) continue;
            try { mutate(rules, o.optString("key"), o.optString("action"), today); } catch (Exception ignored) {}
        }
    }

    /** Snooze on a ringing alarm: ring again after `minutes`; `count` snoozes used so far. A quiet note says when it rings next. */
    static final String SNOOZE_TAG = "snz-", A_SNOOZE_OFF = "snooze-off", A_SNOOZE_START = "snooze-start";
    static void addAlarmSnooze(Context c, String key, String title, String body, int count, int minutes, JSONObject cfg, String section) {
        long at = System.currentTimeMillis() / 60000L + minutes;
        try {
            org.json.JSONArray sn = snoozes(c), keep = new org.json.JSONArray();
            for (int i = 0; i < sn.length(); i++) { JSONObject o = sn.optJSONObject(i); if (o != null && !key.equals(o.optString("key"))) keep.put(o); }
            JSONObject e = new JSONObject().put("t", at).put("key", key)
                .put("title", title).put("body", body).put("alarm", true).put("count", count);
            if (cfg != null && cfg.length() > 0) e.put("cfg", cfg.toString());
            keep.put(e);
            saveSnoozes(c, keep);
        } catch (Exception ignored) {}
        if ("alarm-wake".equals(key)) { addWakeShift(c, minutes); wakeSnoozed(c); }   // the day starts later: today's checks move with it
        reschedule(c);
        showSnoozed(c, key, title, at * 60000L, section);
    }

    /** "Snoozed · rings at 7:10 AM", with a countdown; stays until it rings or the alarm is stopped. Tapping it opens that alarm. */
    static void showSnoozed(Context c, String key, String title, long atMs, String section) {
        OccasionArt.next();
        ensureChannels(c);
        NotificationManagerCompat nm = NotificationManagerCompat.from(c);
        if (!nm.areNotificationsEnabled()) return;
        String tag = SNOOZE_TAG + key;
        NotificationArt.Theme theme = NotificationArt.forSection(section);
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_KEY, key).putExtra(EXTRA_SECTION, section == null ? "" : section);
        PendingIntent pi = PendingIntent.getActivity(c, idFor(tag), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent off = new Intent(c, ActionReceiver.class).setAction("com.ayubase6.app.ACTION." + A_SNOOZE_OFF)
            .putExtra(EXTRA_KEY, key).putExtra(ActionReceiver.EXTRA_ACTION, A_SNOOZE_OFF).putExtra(ActionReceiver.EXTRA_TAG, tag);
        PendingIntent offPi = PendingIntent.getBroadcast(c, (tag + "|off").hashCode(), off, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String when = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new java.util.Date(atMs));
        NotificationCompat.Builder b = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, CHANNEL_UPDATES))
            .setSmallIcon(smallIcon(c))
            .setContentTitle(noTime(title))
            .setContentText("Snoozed · rings at " + when)
            .setLargeIcon(alarmIcon(c, theme))   // an alarm clock in the section's colour; a festival picture instead while a festival is on
            .setColor(NotificationArt.accentColor(c, theme))
            .setContentIntent(pi)
            .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true).setSilent(true)
            .setUsesChronometer(true).setChronometerCountDown(true).setWhen(atMs).setShowWhen(true)
            .setTimeoutAfter(Math.max(1000L, atMs - System.currentTimeMillis()))   // gone at the ring time: the countdown never runs below 0:00
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDeleteIntent(PendingIntent.getBroadcast(c, (tag + "|back").hashCode(), new Intent(c, ActionReceiver.class).setAction(A_REPOST).putExtra(ActionReceiver.EXTRA_ACTION, A_REPOST)
                .putExtra(EXTRA_KEY, key).putExtra(ActionReceiver.EXTRA_TITLE, title).putExtra(EXTRA_RING_MS, atMs).putExtra(EXTRA_SECTION, section == null ? "" : section),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));   // swiped away: it comes back; only Dismiss / Stop removes it
        // "Dismiss" (the snoozed ring is dropped; a repeating alarm rings tomorrow), and on the Wake-up alarm also "Start my day" (I am up now)
        boolean wake = "alarm-wake".equals(key);
        PendingIntent stPi = null;
        if (wake) {
            Intent st = new Intent(c, ActionReceiver.class).setAction("com.ayubase6.app.ACTION." + A_SNOOZE_START)
                .putExtra(EXTRA_KEY, key).putExtra(ActionReceiver.EXTRA_ACTION, A_SNOOZE_START).putExtra(ActionReceiver.EXTRA_TAG, tag);
            stPi = PendingIntent.getBroadcast(c, (tag + "|start").hashCode(), st, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        if (!colouredButtons(c, b, theme, noTime(title), "Snoozed · rings at " + when, "Dismiss", offPi, wake ? "I\u2019m up" : null, stPi)) {
            b.addAction(0, tinted(c, theme, "Dismiss"), offPi);
            if (wake) b.addAction(0, tinted(c, theme, "I\u2019m up"), stPi);
            sectionTitle(c, b, theme, noTime(title), "Snoozed · rings at " + when);
        }
        try { nm.notify(idFor(tag), b.build()); } catch (SecurityException ignored) {}
    }

    /** The alarm was switched off or deleted in the app, or "Stop" was tapped on its note: it does not ring again. */
    static void cancelAlarmSnooze(Context c, String key) {
        org.json.JSONArray sn = snoozes(c), keep = new org.json.JSONArray();
        boolean had = false;
        for (int i = 0; i < sn.length(); i++) {
            JSONObject o = sn.optJSONObject(i); if (o == null) continue;
            if (o.optBoolean("alarm", false) && key.equals(o.optString("key"))) { had = true; continue; }
            keep.put(o);
        }
        cancel(c, SNOOZE_TAG + key);
        if (had) { saveSnoozes(c, keep); reschedule(c); }
    }

    /** Snoozed alarms and the time each rings next: {"alarm-<id>": ms}. */
    static JSONObject snoozedAlarms(Context c) {
        JSONObject r = new JSONObject();
        long now = System.currentTimeMillis() / 60000L;
        org.json.JSONArray sn = snoozes(c);
        for (int i = 0; i < sn.length(); i++) {
            JSONObject o = sn.optJSONObject(i);
            if (o == null || !o.optBoolean("alarm", false) || o.optLong("t") <= now) continue;
            try { r.put(o.optString("key"), o.optLong("t") * 60000L); } catch (Exception ignored) {}
        }
        return r;
    }

    /** "Gym · 7:15 AM" → "Gym": the notification itself says when. */
    static String noTime(String title) {
        return title == null ? "" : title.replaceFirst("\\s*·\\s*\\d{1,2}:\\d{2}(\\s*[AaPp][Mm])?\\s*$", "");
    }

    private static void dropSnooze(Context c, String key) {
        org.json.JSONArray sn = snoozes(c), keep = new org.json.JSONArray();
        for (int i = 0; i < sn.length(); i++) { JSONObject o = sn.optJSONObject(i); if (o != null && !key.equals(o.optString("key"))) keep.put(o); }
        saveSnoozes(c, keep);
    }

    static void cancel(Context c, String tag) { NotificationManagerCompat.from(c).cancel(idFor(tag)); dropEmptySummaries(c, idFor(tag)); }   // the one just cancelled may still be listed for a moment: it does not count, so its section header goes with it at once

    // ── One stack per section: Care (sky blue), Reminders (lime), Mind ──
    private static String groupKey(NotificationArt.Theme t) { return t == NotificationArt.ROUTINES ? "ayu-care" : t == NotificationArt.BREAKS ? "ayu-breaks" : t == NotificationArt.MIND ? "ayu-mind" : "ayu-reminders"; }
    private static int summaryId(String g) { return "ayu-care".equals(g) ? 9101 : "ayu-mind".equals(g) ? 9102 : "ayu-breaks".equals(g) ? 9104 : 9103; }
    private static String groupName(String g) { return "ayu-care".equals(g) ? "Day" : "ayu-breaks".equals(g) ? "Breaks" : "ayu-mind".equals(g) ? "Mind" : "Reminders"; }
    /** The quiet header of a section's stack: the section colour and name. Android keeps it only while the stack has notifications. */
    private static void postSummary(Context c, NotificationArt.Theme theme) {
        try {
            String g = groupKey(theme);
            android.app.Notification n = ReminderScheduler.keepSmall(new NotificationCompat.Builder(c, CHANNEL_UPDATES))
                .setSmallIcon(smallIcon(c)).setContentTitle(groupName(g)).setContentText(groupName(g))
                .setColor(NotificationArt.accentColor(c, theme))
                .setGroup(g).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setSilent(true).setOnlyAlertOnce(true).setAutoCancel(true).build();
            NotificationManagerCompat.from(c).notify(summaryId(g), n);
        } catch (RuntimeException ignored) { }
    }
    /** The section header (the quiet "Care" line) must not stay behind: it is checked when a reminder is swiped away and when one removes itself. */
    static final String A_SWEEP = "com.ayubase6.app.SWEEP";
    private static void sweepHooks(Context c, NotificationCompat.Builder b, String tag, long afterMs) {
        try {
            Intent si = new Intent(c, ActionReceiver.class).setAction(A_SWEEP);
            b.setDeleteIntent(PendingIntent.getBroadcast(c, 7052, si, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            if (afterMs > 0) {
                AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                if (am != null) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + afterMs + 1500L,
                    PendingIntent.getBroadcast(c, (String.valueOf(tag) + "|sweep").hashCode(), si, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            }
        } catch (RuntimeException ignored) { }
    }
    /** Takes a section's header away when none of its notifications is left. */
    static void dropEmptySummaries(Context c) { dropEmptySummaries(c, -1); }
    static void dropEmptySummaries(Context c, int ignoreId) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || android.os.Build.VERSION.SDK_INT < 23) return;
            java.util.Set<String> live = new java.util.HashSet<>();
            for (android.service.notification.StatusBarNotification sb : nm.getActiveNotifications()) {
                if ((sb.getId() >= 9101 && sb.getId() <= 9104) || sb.getId() == ignoreId) continue;
                String g = sb.getNotification().getGroup();
                if (g != null) live.add(g);
            }
            for (String g : new String[]{"ayu-care", "ayu-breaks", "ayu-mind", "ayu-reminders"}) if (!live.contains(g)) nm.cancel(summaryId(g));
        } catch (RuntimeException ignored) { }
    }

    // ── Eyes (20-20-20): when the 20 seconds are over the same notification says so, quietly ──
    static final String A_EYES_DONE = "com.ayubase6.app.EYES_DONE", A_EYES_START = "eyes-start";
    /** Start was tapped: the same notification now counts the 20 seconds down, quietly, then says they are done. */
    static void eyesStart(Context c, String tag, String title) {
        final long startedAt = System.currentTimeMillis();   // the countdown starts now; the "done" alarm is counted from here, not from after the notification is drawn
        ensureChannels(c);
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) return;
        NotificationArt.Theme theme = NotificationArt.BREAKS;   // Eyes belongs to Breaks
        // The same notification as before (title, text, the bell) with the countdown where Start was
        final String t = title == null || title.isEmpty() ? "Eyes (20-20-20)" : title;
        nextTimeoutMs = 24000L;   // if the "done" alarm is ever late, the notification still goes by itself instead of counting below zero
        show(c, tag, t, "Look 20 feet away until the time runs out.", true, theme, "alerts", "break",
            new String[0], false, "", 20000L);
        eyesDone(c, tag, t, theme, "alerts", startedAt);
    }
    private static void eyesDone(Context c, String tag, String title, NotificationArt.Theme theme, String section, long startedAt) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, ActionReceiver.class).setAction(A_EYES_DONE)
                .putExtra(ActionReceiver.EXTRA_TAG, tag).putExtra(ActionReceiver.EXTRA_TITLE, title).putExtra(EXTRA_SECTION, section == null ? "" : section);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7050, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long at = startedAt + 18700L;   // about a second before the countdown reaches 0 (the phone takes a moment to redraw), so it never shows -1
            if (canExact(c)) am.setExact(AlarmManager.RTC_WAKEUP, at, pi); else am.set(AlarmManager.RTC_WAKEUP, at, pi);   // a plain exact alarm: the "while idle" kind is rationed per hour and arrives late after a few tests
        } catch (Exception ignored) {}
    }
    /** The 20 seconds are over (only if the notification is still there). */
    static void eyesFinished(Context c, String tag, String title, String section) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            boolean there = false;
            for (android.service.notification.StatusBarNotification s : nm.getActiveNotifications()) if (s.getId() == idFor(tag)) there = true;
            if (!there) return;
            nextTimeoutMs = 6000L;   // the alarm below takes the "done" message and its Breaks header away together after 2 seconds; the system removing it is only the backup
            show(c, tag, title == null || title.isEmpty() ? "Eyes (20-20-20)" : title, "✓ 20 seconds done. Back to your screen.", true, NotificationArt.BREAKS, section, "break");
            chime(c);
            eyesClearSoon(c, tag, title, section);
        } catch (Exception ignored) {}
    }
    /** Two seconds after the "done" message the notification goes away by itself. */
    static final String A_EYES_CLEAR = "com.ayubase6.app.EYES_CLEAR";
    private static void eyesClearSoon(Context c, String tag, String title, String section) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, ActionReceiver.class).setAction(A_EYES_CLEAR)
                .putExtra(ActionReceiver.EXTRA_TAG, tag).putExtra(ActionReceiver.EXTRA_TITLE, title).putExtra(EXTRA_SECTION, section == null ? "" : section);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7051, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long at = System.currentTimeMillis() + 2000L;
            if (canExact(c)) am.setExact(AlarmManager.RTC_WAKEUP, at, pi); else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception ignored) {}
    }
    // ── Rub palms (Care checklist): Start begins a 10 second rub, a sound, 30 seconds with the warm palms over closed eyes, a sound, then the notification goes ──
    static final String A_PALMS_START = "palms-start", A_PALMS_STEP = "com.ayubase6.app.PALMS_STEP";
    private static final long PALMS_RUB_MS = 10000L, PALMS_REST_MS = 30000L;
    static void palmsStart(Context c, String tag, String title) { palmsStep(c, tag, title, 0, System.currentTimeMillis()); }
    /** step 0: rub (10 s countdown); 1: palms over the closed eyes (30 s countdown); 2: done, the message goes after 2 s. */
    static void palmsStep(Context c, String tag, String title, int step, long stageStart) {
        try {
            ensureChannels(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || !NotificationManagerCompat.from(c).areNotificationsEnabled()) return;
            if (step > 0) {   // swiped away in between: the exercise stops
                boolean there = false;
                for (android.service.notification.StatusBarNotification s : nm.getActiveNotifications()) if (s.getId() == idFor(tag)) there = true;
                if (!there) return;
                chime(c, false);   // the sound that ends the rub, and the one that ends the rest
            }
            final String t = title == null || title.isEmpty() ? "Relax Your Eyes" : title;
            if (step >= 2) {
                nextTimeoutMs = 6000L;   // the clear alarm below takes the message and its Day header away together after 2 seconds; the system removing it is only the backup
                show(c, tag, t, "\u2713 Done. Open your eyes slowly.", true, NotificationArt.ROUTINES, "routines", "routine-palms", new String[0]);
                eyesClearSoon(c, tag, t, "routines");
                return;
            }
            long len = step == 0 ? PALMS_RUB_MS : PALMS_REST_MS;
            String text = step == 0 ? "1 of 2 \u00B7 Rub your palms together" : "2 of 2 \u00B7 Palms over your closed eyes";   // short enough for one line
            long ms = Math.max(1000L, stageStart + len + 600L - System.currentTimeMillis());   // the countdown ends a little after the stage, so a late redraw never shows a minus
            nextTimeoutMs = ms + 1500L;
            show(c, tag, t, text, true, NotificationArt.ROUTINES, "routines", "routine-palms", new String[0], false, "", ms);
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, ActionReceiver.class).setAction(A_PALMS_STEP)
                .putExtra(ActionReceiver.EXTRA_TAG, tag).putExtra(ActionReceiver.EXTRA_TITLE, t).putExtra("ayu_step", step + 1).putExtra("ayu_started", stageStart + len);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7070, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long at = stageStart + len - 300L;
            if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception ignored) {}
    }

    // ── Breathing: Start begins 4 rounds of breathe in 4, hold 4, breathe out 4, hold 4; the same notification shows the stage and counts it down ──
    static final String A_BREATHE_START = "breathe-start", A_BREATHE_STEP = "com.ayubase6.app.BREATHE_STEP";
    private static final String[] BREATHE_STAGES = {"Breathe in", "Hold", "Breathe out", "Hold"};
    private static final int BREATHE_SECS = 4, BREATHE_REST_SECS = 3, BREATHE_ROUNDS = 4;
    /** The exercise is a list of phases: in each round the four steps (4 s each), and after every round but the last a rest (3 s). BREATHE_STEPS is the index of "all done". */
    private static final int BREATHE_STEPS = BREATHE_STAGES.length * BREATHE_ROUNDS + (BREATHE_ROUNDS - 1);
    private static boolean bIsRest(int p) { return p % (BREATHE_STAGES.length + 1) == BREATHE_STAGES.length; }
    private static long bDur(int p) { return (bIsRest(p) ? BREATHE_REST_SECS : BREATHE_SECS) * 1000L; }
    /** When phase p starts, in ms after the start. */
    private static long bOff(int p) { long t = 0; for (int i = 0; i < p; i++) t += bDur(i); return t; }
    /** Start was tapped: stage 1 of 16 begins now; each following stage is drawn by an alarm at the right second. */
    static void breatheStart(Context c, String tag, String title) {
        long started = System.currentTimeMillis();
        breatheCancelAlarms(c);
        breatheSetCur(c, started);   // this run is the current one; alarms of any earlier run are ignored
        brLastStarted = started; brLastStep = 0;
        if (canExact(c)) {
            breatheScheduleAll(c, tag, title, started);   // every stage change is set up front, so one late alarm cannot stop the exercise
            // the app itself also changes the stage on time (the phone delivered the first alarm about a second late); whichever comes first draws it, the other is ignored
            final Context ac = c.getApplicationContext();
            final String ft = tag, ftt = title; final long fs = started;
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            for (int k = 1; k <= BREATHE_STEPS; k++) {
                final int fk = k;
                h.postDelayed(new Runnable() { public void run() { breatheStep(ac, ft, ftt, fk, fs); } }, Math.max(0L, started + bOff(k) - 300L - System.currentTimeMillis()));
            }
        }
        breatheStep(c, tag, title, 0, started);
    }
    private static long brLastStarted = 0; private static int brLastStep = -1;
    private static long breatheCur(Context c) { try { return c.getSharedPreferences("ayu_breathe", Context.MODE_PRIVATE).getLong("cur", 0L); } catch (Exception e) { return 0L; } }
    private static void breatheSetCur(Context c, long v) { try { c.getSharedPreferences("ayu_breathe", Context.MODE_PRIVATE).edit().putLong("cur", v).apply(); } catch (Exception ignored) { } }
    /** A new Breathing card (Preview or a reminder) is on screen: nothing of an earlier run may carry on and change it. */
    static void breatheReset(Context c) { breatheCancelAlarms(c); breatheSetCur(c, 0L); brLastStarted = 0; brLastStep = -1; }
    private static final int BREATHE_REQ = 7100;
    private static void breatheCancelAlarms(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            for (int k = 1; k <= BREATHE_STEPS; k++) {
                PendingIntent old = PendingIntent.getBroadcast(c, BREATHE_REQ + k, new Intent(c, ActionReceiver.class).setAction(A_BREATHE_STEP), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
                if (old != null) { am.cancel(old); old.cancel(); }
            }
        } catch (Exception ignored) {}
    }
    private static void breatheScheduleAll(Context c, String tag, String title, long startedAt) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            final String t = title == null || title.isEmpty() ? "Breathing" : title;
            for (int k = 1; k <= BREATHE_STEPS; k++) {
                Intent i = new Intent(c, ActionReceiver.class).setAction(A_BREATHE_STEP)
                    .putExtra(ActionReceiver.EXTRA_TAG, tag).putExtra(ActionReceiver.EXTRA_TITLE, t).putExtra("ayu_step", k).putExtra("ayu_started", startedAt);
                PendingIntent pi = PendingIntent.getBroadcast(c, BREATHE_REQ + k, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setExact(AlarmManager.RTC_WAKEUP, startedAt + bOff(k) - 300L, pi);   // a plain exact alarm: the "while idle" kind is rationed per hour and arrives late after a few tests
            }
        } catch (Exception ignored) {}
    }
    static void breatheStep(Context c, String tag, String title, int step, long startedAt) {
        try {
            ensureChannels(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || !NotificationManagerCompat.from(c).areNotificationsEnabled()) return;
            if (step > 0 && breatheCur(c) != startedAt) return;   // an older run (swiped away, started again, or a new Preview): it never draws over the new one
            if (step > 0) {   // swiped away in between: the exercise stops
                boolean there = false;
                for (android.service.notification.StatusBarNotification s : nm.getActiveNotifications()) if (s.getId() == idFor(tag)) there = true;
                if (!there) return;
            }
            final String t = title == null || title.isEmpty() ? "Breathing" : title;
            if (step >= BREATHE_STEPS) {   // done: the message stays 2 seconds, then goes
                if (brLastStarted == startedAt && brLastStep >= BREATHE_STEPS) return;
                brLastStarted = startedAt; brLastStep = BREATHE_STEPS; breatheSetCur(c, 0L);
                nextTimeoutMs = 6000L;   // the clear alarm below removes the message and its Breaks header together; this is only the backup
                show(c, tag, t, "✓ " + BREATHE_ROUNDS + " rounds complete. Breathe normally.", true, NotificationArt.BREAKS, "alerts", "breathe", new String[0]);
                chime(c);
                eyesClearSoon(c, tag, t, "alerts");
                return;
            }
            boolean exact = canExact(c);
            if (!exact && step > 0) return;   // without exact alarms the stages cannot change on time: handled below as one countdown
            if (exact && step > 0) {   // an alarm that came late: draw the stage that is running now, never an old one
                int real = 0; while (real < BREATHE_STEPS && startedAt + bOff(real + 1) <= System.currentTimeMillis() + 400L) real++;
                if (real > step) step = real;
                if (step >= BREATHE_STEPS) { breatheStep(c, tag, title, BREATHE_STEPS, startedAt); return; }
                if (brLastStarted == startedAt && step <= brLastStep) return;   // this stage is already on screen (the other of the two triggers came first)
                brLastStarted = startedAt; brLastStep = step;
            }
            // All four stages are listed; the finished ones have a tick, the current one an arrow (its countdown sits where Start was), the next ones a circle.
            final int per = BREATHE_STAGES.length + 1;   // phases in a round with its rest
            int round = step / per + 1, k = step % per; boolean resting = k == BREATHE_STAGES.length; int cur = resting ? BREATHE_STAGES.length : k;
            // closed: one short line; opened: the bold round heading with a dot per round, the four steps as rows (time in brackets, countdown on the current one), and Rest in its own box
            String text = exact ? (resting ? "Rest" : BREATHE_STAGES[cur]) + " \u00B7 " + (resting ? BREATHE_REST_SECS : BREATHE_SECS) + " s \u00B7 round " + round + " of " + BREATHE_ROUNDS : "Breathe in 4, hold 4, out 4, hold 4. " + BREATHE_ROUNDS + " rounds.";
            String[] rowsNow = new String[BREATHE_STAGES.length + 1];
            for (int q = 0; q < BREATHE_STAGES.length; q++) rowsNow[q] = (resting || q < cur ? "\u2713 " : q == cur ? "\u25B6 " : "\u25CF ") + BREATHE_STAGES[q] + " \u00B7 " + BREATHE_SECS + " s";
            rowsNow[BREATHE_STAGES.length] = round >= BREATHE_ROUNDS ? null : (resting ? "\u25B6 " : "\u25CF ") + "Rest \u00B7 " + BREATHE_REST_SECS + " s";
            // The countdown ends a little after the stage really ends (600 ms), counted from the stage's own start, so a late redraw never shows a minus
            long stageEnd = startedAt + bOff(step + 1);
            long ms = exact ? Math.max(1000L, stageEnd + 600L - System.currentTimeMillis()) : bOff(BREATHE_STEPS);
            // the notification goes by itself only after the whole exercise (and a few seconds), so one late redraw never ends it halfway
            nextTimeoutMs = exact ? Math.max(2000L, startedAt + bOff(BREATHE_STEPS) - System.currentTimeMillis()) + 4000L : ms + 1500L;
            if (exact) { stepsNow = rowsNow; stepsCur = cur; stepsHead = "Round " + round + " of " + BREATHE_ROUNDS; stepsRound = round; stepsMs = ms; }
            try { show(c, tag, t, text, true, NotificationArt.BREAKS, "alerts", "breathe", new String[0], false, "", ms); } finally { stepsNow = null; }
            if (exact) return;   // the next stage is already set up (breatheScheduleAll)
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, ActionReceiver.class).setAction(A_BREATHE_STEP)
                .putExtra(ActionReceiver.EXTRA_TAG, tag).putExtra(ActionReceiver.EXTRA_TITLE, t).putExtra("ayu_step", exact ? step + 1 : BREATHE_STEPS).putExtra("ayu_started", startedAt);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7060, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long at = exact ? startedAt + bOff(step + 1) - 300L : startedAt + bOff(BREATHE_STEPS) - 1300L;   // a moment early, so the countdown never shows a minus
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception ignored) {}
    }
    /** A short sound when the 20 seconds are over (follows the phone's sound mode: silent stays silent). */
    private static void chime(Context c) { chime(c, true); }
    private static void chime(Context c, boolean followEyes) {
        try {
            String tone = prefs(c).getString("eyesSound", "");
            if (followEyes && "none".equals(tone)) return;   // muted in the app (only Eyes follows that choice)
            android.net.Uri u = AlarmService.rawTone(c, "chime");   // always the app's Chime
            android.media.Ringtone r = android.media.RingtoneManager.getRingtone(c, u);
            if (r == null) return;
            r.setAudioAttributes(new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            r.play();
        } catch (Exception ignored) {}
    }
}
