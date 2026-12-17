package com.ayubase6.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

/**
 * Messages an admin sent to this person (Firestore messages/). Checked once a day at 10:00. While the app is open the page
 * does the check itself and shows a banner; while the app is closed this shows a notification instead, and hands the messages
 * to the page the next time it opens (no banner for them then). Only between 9:00 and 21:00; a check that fires later is skipped.
 */
public class MessageCheck extends BroadcastReceiver {
    private static final String ACTION = "com.ayubase6.app.MSG_CHECK", PREFS = "ayu_msgchk";
    private static final int HOUR = 10, FROM_H = 9, TO_H = 21;

    private static PendingIntent pi(Context c) {
        return PendingIntent.getBroadcast(c, 7701, new Intent(c, MessageCheck.class).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Arms the next 10:00 (today if it has not come yet, else tomorrow). */
    static void schedule(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Calendar t = Calendar.getInstance();
            t.set(Calendar.HOUR_OF_DAY, HOUR); t.set(Calendar.MINUTE, 0); t.set(Calendar.SECOND, 0); t.set(Calendar.MILLISECOND, 0);
            if (t.getTimeInMillis() <= System.currentTimeMillis() + 60000L) t.add(Calendar.DAY_OF_YEAR, 1);
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi(c));
        } catch (Exception ignored) { }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context c = context.getApplicationContext();
        schedule(c);                                   // tomorrow's check first, whatever happens now
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < FROM_H || h >= TO_H || AnnouncementCheck.appVisible) return;   // late (phone was off) or the app is open: the page checks by itself
        final PendingResult pr = goAsync();
        final android.os.Handler hd = new android.os.Handler(android.os.Looper.getMainLooper());
        final boolean[] done = {false};
        final Runnable fin = () -> { if (!done[0]) { done[0] = true; try { pr.finish(); } catch (Exception ignored) { } } };
        hd.postDelayed(fin, 20000L);
        try {
            AyuAuth.myMessages(c, (st, err) -> {
                try { if (err == null && st != null) handle(c, st.optJSONArray("rows")); } catch (Exception ignored) { }
                fin.run();
            });
        } catch (Throwable t) { fin.run(); }
    }

    static String today() {
        Calendar d = Calendar.getInstance();
        return d.get(Calendar.YEAR) + "-" + (d.get(Calendar.MONTH) + 1) + "-" + d.get(Calendar.DAY_OF_MONTH);
    }

    private static void handle(Context c, JSONArray rows) throws Exception {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONArray notified = new JSONArray(sp.getString("notified", "[]"));
        JSONArray pending = new JSONArray(sp.getString("pending", "[]"));
        java.util.Set<String> have = new java.util.HashSet<>();
        for (int i = 0; i < notified.length(); i++) have.add(notified.optString(i));
        long now = System.currentTimeMillis();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            String id = r.optString("id", ""), title = r.optString("title", "").trim(), body = r.optString("body", "").trim();
            long from = r.optLong("from", 0) > 0 ? r.optLong("from") : r.optLong("at", 0), until = r.optLong("until", 0);
            if (id.isEmpty() || (title.isEmpty() && body.isEmpty()) || have.contains(id)) continue;
            if (until > 0 && until < now) continue;
            if (from > now) continue;                   // not started yet: a later daily check picks it up
            AnnouncementCheck.notify(c, "msg-" + id, title.isEmpty() ? body : title, title.isEmpty() ? "" : body);
            have.add(id); notified.put(id);
            JSONObject p = new JSONObject();
            p.put("id", id); p.put("title", title); p.put("body", body); p.put("from", from); p.put("until", until);
            pending.put(p);
        }
        while (notified.length() > 200) notified.remove(0);
        sp.edit().putString("notified", notified.toString()).putString("pending", pending.toString()).putString("day", today()).apply();
    }

    static String day(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("day", ""); }

    static JSONArray pending(Context c) {
        try { return new JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("pending", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static void clearPending(Context c) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("pending", "[]").apply(); }
}
