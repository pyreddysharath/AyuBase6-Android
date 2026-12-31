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
 * Messages an admin sent (config/messages.json on GitHub: to = "all" or scrambled emails, start, title, body). Checked every hour,
 * day and night. While the app is open the page does the check itself and shows a banner; while the app is closed this shows a
 * notification instead, and hands the messages to the page the next time it opens (no banner for them then). The notification has
 * sound from 9:00 to 21:00 and is silent from 21:00 to 9:00. No Firebase reads: the file is public and the match is done on the phone.
 */
public class MessageCheck extends BroadcastReceiver {
    private static final String ACTION = "com.ayubase6.app.MSG_CHECK", PREFS = "ayu_msgchk", CFG = "ayu_msgcfg";
    static final String URL_JSON = "https://raw.githubusercontent.com/pyreddysharath/AyuBase6.com/main/config/messages.json";

    private static PendingIntent pi(Context c) {
        return PendingIntent.getBroadcast(c, 7701, new Intent(c, MessageCheck.class).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // The schedule comes from the "settings" of messages.json (Admin > GitHub): minutes between checks (15-1440) and the hours with sound.
    static int every(Context c) { int m = c.getSharedPreferences(CFG, Context.MODE_PRIVATE).getInt("every", 60); return m >= 15 && m <= 1440 ? m : 60; }
    /** The two times of day, in minutes after midnight (the file may also give whole hours only). */
    static int soundFrom(Context c) { int m = c.getSharedPreferences(CFG, Context.MODE_PRIVATE).getInt("fromM", 540); return m >= 0 && m <= 1439 ? m : 540; }
    static int soundTo(Context c) { int m = c.getSharedPreferences(CFG, Context.MODE_PRIVATE).getInt("toM", 1260); return m >= 0 && m <= 1439 ? m : 1260; }
    /** Notifications made now have sound only between the two times (a window that wraps past midnight works too). */
    static boolean soundNow(Context c) {
        Calendar n = Calendar.getInstance();
        int h = n.get(Calendar.HOUR_OF_DAY) * 60 + n.get(Calendar.MINUTE), a = soundFrom(c), b = soundTo(c);
        return a == b ? true : (a < b ? (h >= a && h < b) : (h >= a || h < b));
    }
    static int minutesOf(JSONObject se, String minKey, String hourKey, int def) {
        if (se == null) return def;
        int m = se.optInt(minKey, -1);
        if (m >= 0 && m <= 1439) return m;
        int h = se.optInt(hourKey, -1);
        return h >= 0 && h <= 23 ? h * 60 : def;
    }

    /** The next check time: the next multiple of "every" minutes since midnight (so 60 means every full hour). */
    static long nextMs(Context c) {
        int ev = every(c);
        Calendar t = Calendar.getInstance();
        int m = t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE);
        t.set(Calendar.HOUR_OF_DAY, 0); t.set(Calendar.MINUTE, 0); t.set(Calendar.SECOND, 0); t.set(Calendar.MILLISECOND, 0);
        t.add(Calendar.MINUTE, (m / ev + 1) * ev);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 60000L) t.add(Calendar.MINUTE, ev);
        return t.getTimeInMillis();
    }

    /** Arms the next check, day and night. */
    static void schedule(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            if (ReminderScheduler.canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMs(c), pi(c));   // on the hour, not late
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMs(c), pi(c));
            try {   // the old separate banner check is gone: drop its alarm if an earlier version left one
                PendingIntent old = PendingIntent.getBroadcast(c, 7501, new Intent().setComponent(new android.content.ComponentName(c, "com.ayubase6.app.AnnouncementCheck")).setAction("com.ayubase6.app.ANN_CHECK"), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
                if (old != null) { am.cancel(old); old.cancel(); }
            } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context c = context.getApplicationContext();
        schedule(c);                                   // tomorrow's check first, whatever happens now
        if (Notice.appVisible) return;      // the app is open: the page checks by itself (a night-time check shows its notification silently)
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { handle(c, fetchMine(c)); schedule(c); } catch (Throwable ignored) { }
            try { OccasionArt.checkBackground(c); } catch (Throwable ignored) { }   // festival list: about once a day, in the background
            try { pr.finish(); } catch (Exception ignored) { }
        }, "ayu-msg").start();
    }

    /** First 16 hex characters of SHA-256 of the lower-case email: how the admin lists a person in messages.json. */
    static String hash(String email) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(email.trim().toLowerCase(java.util.Locale.ROOT).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    static long startMs(String s) {
        try { return java.time.OffsetDateTime.parse(s.trim()).toInstant().toEpochMilli(); } catch (Exception e) { return 0; }
    }

    /** The messages in the public file that are for everyone or for this signed-in person. */
    static JSONArray fetchMine(Context c) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(URL_JSON + "?t=" + (System.currentTimeMillis() / 300000L)).openConnection();
        h.setConnectTimeout(10000); h.setReadTimeout(10000); h.setUseCaches(false);
        if (h.getResponseCode() != 200) throw new Exception("http");
        String body;
        try (java.io.InputStream in = h.getInputStream(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0 && out.size() < 400000) out.write(b, 0, n); body = out.toString("UTF-8");
        }
        String me = "";
        try {
            com.google.firebase.auth.FirebaseUser u = AyuAuth.available(c) ? com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() : null;
            if (u != null && u.getEmail() != null) me = hash(u.getEmail());
        } catch (Throwable ignored) { }
        JSONObject root = new JSONObject(body);
        JSONObject se = root.optJSONObject("settings");
        c.getSharedPreferences(CFG, Context.MODE_PRIVATE).edit()
            .putInt("every", se == null ? 60 : se.optInt("everyMinutes", 60)).putInt("fromM", minutesOf(se, "soundFromMin", "soundFrom", 540)).putInt("toM", minutesOf(se, "soundToMin", "soundTo", 1260)).apply();
        JSONArray all = root.optJSONArray("messages"), rows = new JSONArray();
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject m = all.optJSONObject(i);
            if (m == null) continue;
            Object to = m.opt("to");
            boolean mine = "all".equals(to);
            if (!mine && to instanceof JSONArray && !me.isEmpty()) for (int j = 0; j < ((JSONArray) to).length(); j++) if (me.equals(((JSONArray) to).optString(j))) { mine = true; break; }
            if (!mine) continue;
            JSONObject r = new JSONObject();
            r.put("id", m.optString("id", "")); r.put("title", m.optString("title", "")); r.put("body", m.optString("body", ""));
            String aud = m.optString("audience", "all");
            if ("desktop".equals(aud)) continue;                                   // this is a phone
            r.put("from", startMs(m.optString("start", ""))); r.put("until", startMs(m.optString("expires", "")));
            r.put("popup", m.optBoolean("popup", true));
            JSONObject lk = m.optJSONObject("link");
            if (lk != null && lk.optString("url", "").startsWith("https://")) r.put("link", lk);
            rows.put(r);
        }
        return rows;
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
            if (from > now) continue;                   // not started yet: a later hourly check picks it up
            if (from > 0 && from < now - 3 * 86400000L) { have.add(id); notified.put(id); continue; }   // old: listed in the Announcements tab by the page, no notification
            boolean popup = r.optBoolean("popup", true);
            if (popup) Notice.notify(c, "msg-" + id, title.isEmpty() ? body : title, "");   // only the title here: "Read message" opens the Alerts tab with the whole message
            have.add(id); notified.put(id);
            JSONObject p = new JSONObject();
            p.put("id", id); p.put("title", title); p.put("body", body); p.put("from", from); p.put("until", until); p.put("popup", popup);
            if (r.optJSONObject("link") != null) p.put("link", r.optJSONObject("link"));
            pending.put(p);
        }
        while (notified.length() > 200) notified.remove(0);
        sp.edit().putString("notified", notified.toString()).putString("pending", pending.toString()).putString("day", today()).apply();
    }

    static String day(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("day", ""); }

    static JSONArray pending(Context c) {
        try { return new JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("pending", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** A festival wish: keep it for the Alerts tab (the page picks it up from here like an admin message) for three days. */
    static void addPending(Context c, String id, String title) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray pending = new JSONArray(sp.getString("pending", "[]"));
            for (int i = 0; i < pending.length(); i++) if (id.equals(pending.getJSONObject(i).optString("id"))) return;
            long now = System.currentTimeMillis();
            JSONObject p = new JSONObject();
            p.put("id", id); p.put("title", title); p.put("body", ""); p.put("from", now); p.put("until", now + 3L * 86400000L); p.put("popup", true);
            pending.put(p);
            sp.edit().putString("pending", pending.toString()).apply();
        } catch (Exception ignored) { }
    }

    static void clearPending(Context c) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("pending", "[]").apply(); }
}
