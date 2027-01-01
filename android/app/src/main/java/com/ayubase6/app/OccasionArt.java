package com.ayubase6.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Festival pictures for the notifications. occasions/occasions.json and the pictures in occasions/images/<folder>/notification/ live in GitHub
 * (not on ayubase6.com). The app saves them on the phone, so a notification can use one with no internet: it asks GitHub for the file list when
 * the app opens (at most every 6 hours) and downloads only new or changed files. While an enabled occasion is on (India date, both ends included)
 * every notification carries one of its pictures, chosen at random and never the same one twice in a row.
 */
final class OccasionArt {
    private OccasionArt() {}
    private static final String OWNER = "pyreddysharath/AyuBase6.com", PREFS = "ayu_occ";
    private static final String RAW = "https://raw.githubusercontent.com/" + OWNER + "/main/occasions/";
    private static final String API = "https://api.github.com/repos/" + OWNER + "/git/trees/main:occasions?recursive=1";
    private static final long EVERY = 6 * 3600 * 1000L;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Random RND = new Random();

    /** A show switch (launch, banner, notification, wish): the festival's own `show` wins, then the top-level `show`, then {@code def}. */
    private static boolean flag(JSONObject root, JSONObject o, String key, boolean def) {
        JSONObject s = o.optJSONObject("show");
        if (s != null && s.has(key)) return s.optBoolean(key, def);
        JSONObject t = root == null ? null : root.optJSONObject("show");
        return t != null && t.has(key) ? t.optBoolean(key, def) : def;
    }

    private static File launchDir(Context c) { return new File(c.getFilesDir(), "occasions-launch"); }
    private static File root(Context c) { return new File(c.getFilesDir(), "occasions"); }
    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static void checkAsync(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        new Thread(() -> { try { check(c); } catch (Throwable ignored) { } try { scheduleWishes(c); } catch (Throwable ignored) { } }, "ayu-occ").start();
    }

    private static String get(String u, int max) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(10000); h.setReadTimeout(15000); h.setUseCaches(false);
        h.setRequestProperty("User-Agent", "AyuBase6-app");
        if (h.getResponseCode() != 200) throw new java.io.IOException("http " + h.getResponseCode());
        try (InputStream in = h.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > max) throw new java.io.IOException("too big"); }
            return out.toString("UTF-8");
        }
    }

    private static void download(String u, File to) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(10000); h.setReadTimeout(20000); h.setUseCaches(false);
        h.setRequestProperty("User-Agent", "AyuBase6-app");
        if (h.getResponseCode() != 200) throw new java.io.IOException("http " + h.getResponseCode());
        File parent = to.getParentFile(); if (parent != null) parent.mkdirs();
        File tmp = new File(to.getPath() + ".part");
        try (InputStream in = h.getInputStream(); java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
            byte[] b = new byte[8192]; int n; long tot = 0;
            while ((n = in.read(b)) > 0) { tot += n; if (tot > 600000) { tmp.delete(); throw new java.io.IOException("too big"); } out.write(b, 0, n); }
        }
        if (!tmp.renameTo(to)) { to.delete(); if (!tmp.renameTo(to)) { tmp.delete(); throw new java.io.IOException("rename"); } }
    }

    /** Called from the hourly background alarm (app closed): asks GitHub about once a day, or at once when the last try failed, then sets the wish alarms again. */
    static void checkBackground(Context ctx) {
        try {
            Context c = ctx.getApplicationContext(); SharedPreferences sp = sp(c);
            if (!sp.getBoolean("fail", false) && System.currentTimeMillis() - sp.getLong("t", 0) < 20 * 3600 * 1000L) return;
            check(c); scheduleWishes(c);
        } catch (Throwable ignored) { }
    }

    /** Ask GitHub what changed and download only that. Quietly gives up (and tries again in about 30 minutes) when GitHub cannot be reached. */
    static synchronized void check(Context c) {
        SharedPreferences sp = sp(c);
        long now = System.currentTimeMillis();
        if (now - sp.getLong("t", 0) < EVERY) return;
        try {
            Map<String, String> shas = new HashMap<>();
            JSONArray tree = new JSONObject(get(API, 2000000)).optJSONArray("tree");
            if (tree == null) throw new java.io.IOException("no tree");
            for (int i = 0; i < tree.length(); i++) {
                JSONObject t = tree.optJSONObject(i);
                if (t != null && "blob".equals(t.optString("type"))) shas.put(t.optString("path"), t.optString("sha"));
            }
            String jsha = shas.get("occasions.json");
            if (jsha == null) throw new java.io.IOException("no json");
            String json = sp.getString("json", null);
            if (json == null || !jsha.equals(sp.getString("jsha", ""))) {
                json = get(RAW + "occasions.json?v=" + jsha, 200000);
                new JSONObject(json);   // must read
                sp.edit().putString("json", json).putString("jsha", jsha).apply();
            }
            JSONObject rootJ = new JSONObject(json);
            JSONArray list = rootJ.optJSONArray("occasions");
            LocalDate today = LocalDate.now(IST);
            Set<String> keep = new HashSet<>(), keepL = new HashSet<>();
            SharedPreferences.Editor ed = sp.edit();
            if (list != null) for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                String f = o.optString("folder", "");
                if (!OccasionRules.folderOk(f) || !OccasionRules.notEnded(o.optString("end", ""), today)) continue;
                String lk = "images/" + f + "/" + f + ".webp";   // the launch picture, kept for the phone's own start screen (a separate folder from the notification pictures)
                if (flag(rootJ, o, "launch", true) && shas.containsKey(lk)) {
                    File lf = new File(launchDir(c), f + ".webp"); keepL.add(lf.getPath());
                    String lsha = shas.get(lk);
                    if (!(lf.exists() && lsha.equals(sp.getString("f:" + lk, "")))) {
                        try { download(RAW + lk + "?v=" + lsha, lf); ed.putString("f:" + lk, lsha); }
                        catch (Exception ex) { keepL.remove(lf.getPath()); }
                    }
                }
                if (!flag(rootJ, o, "reminderNotification", true)) continue;
                String prefix = "images/" + f + "/notification/";
                for (Map.Entry<String, String> e : shas.entrySet()) {
                    String key = e.getKey();
                    if (!key.startsWith(prefix)) continue;
                    String name = key.substring(prefix.length());
                    if (!OccasionRules.imageName(name)) continue;
                    File local = new File(root(c), f + "/" + name);
                    keep.add(local.getPath());
                    if (local.exists() && e.getValue().equals(sp.getString("f:" + key, ""))) continue;
                    try { download(RAW + key + "?v=" + e.getValue(), local); ed.putString("f:" + key, e.getValue()); }
                    catch (Exception ex) { keep.remove(local.getPath()); }
                }
            }
            ed.putLong("t", now).putBoolean("fail", false).apply();
            prune(root(c), keep);
            prune(launchDir(c), keepL);
        } catch (Throwable e) {
            sp.edit().putLong("t", now - EVERY + 30 * 60000L).putBoolean("fail", true).apply();
        }
    }

    /** Remove saved pictures of occasions that have ended, were switched off, or no longer exist. */
    private static void prune(File dir, Set<String> keep) {
        File[] fs = dir.listFiles(); if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { prune(f, keep); String[] left = f.list(); if (left != null && left.length == 0) f.delete(); }
            else if (!keep.contains(f.getPath())) f.delete();
        }
    }

    private static String asset(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        } catch (Throwable e) { return null; }
    }

    /** The festival launch picture for the phone's own start screen, so the app's lotus is not shown before the page paints. The occasion on today with the
     *  launch switch on (latest start wins); the picture saved from GitHub, else the copy inside the app. Null when there is none. */
    static Bitmap launchPicture(Context c) {
        try {
            String json = sp(c).getString("json", null);
            if (json == null) json = asset(c, "public/occasions/occasions.json");
            if (json == null) return null;
            JSONObject rootJ = new JSONObject(json);
            JSONArray list = rootJ.optJSONArray("occasions"); if (list == null) return null;
            LocalDate today = LocalDate.now(IST), bestStart = null; String best = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                if (!flag(rootJ, o, "launch", true)) continue;
                String f = o.optString("folder", "");
                if (!OccasionRules.folderOk(f) || !OccasionRules.active(o.optString("start", ""), o.optString("end", ""), today)) continue;
                LocalDate s = OccasionRules.parse(o.optString("start", ""));
                if (bestStart == null || s.isAfter(bestStart)) { bestStart = s; best = f; }
            }
            if (best == null) return null;
            File lf = new File(launchDir(c), best + ".webp");
            Bitmap b = lf.exists() ? BitmapFactory.decodeFile(lf.getPath()) : null;
            if (b == null) {
                try (InputStream in = c.getAssets().open("public/occasions/images/" + best + "/" + best + ".webp")) { b = BitmapFactory.decodeStream(in); }
                catch (Throwable ignored) { }
            }
            return b;
        } catch (Throwable e) { return null; }
    }

    /** The festival whose launcher icon is on today (latest start wins), or null: from the saved occasions list, so it works offline. Switch: show.launcherIcon (a festival can override). */
    static String iconFolder(Context c) {
        try {
            String json = sp(c).getString("json", null); if (json == null) return null;
            JSONObject rootJ = new JSONObject(json);
            JSONArray list = rootJ.optJSONArray("occasions"); if (list == null) return null;
            LocalDate today = LocalDate.now(IST), bestStart = null; String best = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                if (!flag(rootJ, o, "launcherIcon", true)) continue;
                String f = o.optString("folder", "");
                if (!OccasionRules.folderOk(f) || !OccasionRules.active(o.optString("start", ""), o.optString("end", ""), today)) continue;
                LocalDate st = OccasionRules.parse(o.optString("start", ""));
                if (bestStart == null || st.isAfter(bestStart)) { bestStart = st; best = f; }
            }
            return best;
        } catch (Throwable e) { return null; }
    }

    /** The occasion on today whose notifications carry a picture (latest start wins), or null. */
    private static String activeFolder(Context c) {
        try {
            String json = sp(c).getString("json", null); if (json == null) return null;
            JSONObject rootJ = new JSONObject(json);
            JSONArray list = rootJ.optJSONArray("occasions"); if (list == null) return null;
            LocalDate today = LocalDate.now(IST), bestStart = null; String best = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                if (!flag(rootJ, o, "reminderNotification", true)) continue;
                String f = o.optString("folder", "");
                if (!OccasionRules.folderOk(f) || !OccasionRules.active(o.optString("start", ""), o.optString("end", ""), today)) continue;
                LocalDate s = OccasionRules.parse(o.optString("start", ""));
                if (bestStart == null || s.isAfter(bestStart)) { bestStart = s; best = f; }
            }
            return best;
        } catch (Throwable e) { return null; }
    }

    /** Removes the leftovers around a festival picture: small loose specks and half-cut pieces that sit apart from the main picture (they show as dots
     *  and bits beside it), then trims the empty edges. Pieces are joined when they are within a few pixels of each other. */
    static Bitmap tidy(Bitmap src) {
        if (src == null) return null;
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w * h > 1500000 || w < 8 || h < 8) return src;
            int[] px = new int[w * h]; src.getPixels(px, 0, w, 0, 0, w, h);
            boolean[] on = new boolean[w * h];
            for (int i = 0; i < px.length; i++) on[i] = (px[i] >>> 24) > 24;
            int r = Math.max(2, Math.min(w, h) / 60);   // pieces closer than this belong together
            boolean[] t = new boolean[w * h], d = new boolean[w * h];
            for (int y = 0; y < h; y++) { int run = -1000; for (int x = 0; x < w; x++) { if (on[y * w + x]) run = x; t[y * w + x] = x - run <= r; } for (int x = w - 1, run2 = 100000; x >= 0; x--) { if (on[y * w + x]) run2 = x; if (run2 - x <= r) t[y * w + x] = true; } }
            for (int x = 0; x < w; x++) { int run = -1000; for (int y = 0; y < h; y++) { if (t[y * w + x]) run = y; d[y * w + x] = y - run <= r; } for (int y = h - 1, run2 = 100000; y >= 0; y--) { if (t[y * w + x]) run2 = y; if (run2 - y <= r) d[y * w + x] = true; } }
            int[] lab = new int[w * h]; int n = 0; List<Integer> areas = new ArrayList<>(); int[] stack = new int[w * h];
            for (int i = 0; i < d.length; i++) {
                if (!d[i] || lab[i] != 0) continue;
                n++; int sp = 0, cnt = 0; stack[sp++] = i; lab[i] = n;
                while (sp > 0) {
                    int q = stack[--sp]; cnt++; int qx = q % w, qy = q / w;
                    for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                        int nx = qx + dx, ny = qy + dy; if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int k = ny * w + nx; if (d[k] && lab[k] == 0) { lab[k] = n; stack[sp++] = k; }
                    }
                }
                areas.add(cnt);
            }
            if (n <= 1) return src;
            int max = 0; for (int a : areas) if (a > max) max = a;
            Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true); if (out == null) return src;
            int x0 = w, y0 = h, x1 = -1, y1 = -1;
            for (int i = 0; i < px.length; i++) {
                if (!on[i]) continue;
                int l = lab[i]; boolean keep = l > 0 && areas.get(l - 1) >= max * 0.12;
                if (keep) { int x = i % w, y = i / w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
                else px[i] = 0;
            }
            if (x1 < x0) return src;
            Bitmap cleaned = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            x0 = Math.max(0, x0 - 2); y0 = Math.max(0, y0 - 2); x1 = Math.min(w - 1, x1 + 2); y1 = Math.min(h - 1, y1 + 2);
            return Bitmap.createBitmap(cleaned, x0, y0, x1 - x0 + 1, y1 - y0 + 1);
        } catch (Throwable e) { return src; }
    }

    private static Bitmap lastBmp; private static long lastAt;
    /** One of today's festival pictures (random, not the one before), or null when no occasion is on. The collapsed and the opened notification
     *  are drawn a moment apart: asking again within a moment gives the same picture; every new notification gets its own. */
    /** A new notification starts: its picture is chosen afresh, even when another notification was drawn a moment ago. */
    static synchronized void next() { lastAt = 0; }
    static synchronized Bitmap pick(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastAt < 400) return lastBmp;   // one notification's collapsed and opened views are drawn within a few milliseconds of each other
        Bitmap b = null;
        try {
            String f = activeFolder(c);
            File[] fs = f == null ? null : new File(root(c), f).listFiles((d, n) -> OccasionRules.imageName(n));
            if (fs != null && fs.length > 0) {
                List<File> opts = new ArrayList<>();
                String last = sp(c).getString("last", "");
                for (File x : fs) if (fs.length == 1 || !x.getPath().equals(last)) opts.add(x);
                File ch = opts.get(RND.nextInt(opts.size()));
                b = tidy(BitmapFactory.decodeFile(ch.getPath()));
                if (b != null) sp(c).edit().putString("last", ch.getPath()).apply();
            }
        } catch (Throwable ignored) { b = null; }
        lastBmp = b; lastAt = now;
        return b;
    }

    // ── The festival-day wish: one notification at 9 AM phone time on the festival's `occasionDay` (occasions.json), with a random picture of that festival ──
    static final String WISH_CH = "festival_wishes", WISH_ACTION = "com.ayubase6.app.FESTIVAL_WISH";

    /** Set (or re-set) the wish alarms for every enabled occasion that has an `occasionDay`. Safe to call often: the same alarm is replaced. */
    static void scheduleWishes(Context c) {
        try {
            String json = sp(c).getString("json", null); if (json == null) return;
            JSONObject rootJ = new JSONObject(json);
            JSONArray list = rootJ.optJSONArray("occasions"); if (list == null) return;
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE); if (am == null) return;
            long now = System.currentTimeMillis();
            Set<String> done = new HashSet<>(); try { JSONArray w = new JSONArray(sp(c).getString("wished", "[]")); for (int i = 0; i < w.length(); i++) done.add(w.optString(i)); } catch (Exception ignored) { }
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                if (!flag(rootJ, o, "occasionDayWish", true)) continue;
                String id = o.optString("id", o.optString("folder", "")), f = o.optString("folder", "");
                long at = OccasionRules.wishAt(o.optString("occasionDay", ""), ZoneId.systemDefault());
                if (at < 0 || !OccasionRules.folderOk(f) || !OccasionRules.wishStillOk(at, now) || done.contains(id)) continue;
                Intent in = new Intent(c, WishReceiver.class).setAction(WISH_ACTION)
                    .putExtra("id", id).putExtra("folder", f).putExtra("msg", o.optString("occasionDayNotificationMessage", "")).putExtra("wish", o.optString("occasionDayNotificationWish", "")).putExtra("emojis", o.optJSONArray("occasionDayEmojis") == null ? "" : o.optJSONArray("occasionDayEmojis").toString()).putExtra("at", at);
                PendingIntent pi = PendingIntent.getBroadcast(c, ("wish" + id).hashCode(), in, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, Math.max(at, now + 5000L), pi);
            }
        } catch (Throwable ignored) { }
    }

    /** The wish notification itself (channel, look, tap): the same for the real wish and for the Admin preview. False when notifications are off. */
    private static boolean postWish(Context c, String id, String wish, String line) {
        if (!androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled()) return false;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(WISH_CH) == null) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(WISH_CH, "Festival wishes", android.app.NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("A greeting on the day of a festival");
                nm.createNotificationChannel(ch);
            }
        }
        // tapping it always opens the Alerts tab (Info menu), where the wish is kept
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(ReminderScheduler.EXTRA_KEY, "ann").putExtra(ReminderScheduler.EXTRA_SECTION, "announcements");
        PendingIntent pi = PendingIntent.getActivity(c, ("wishtap" + id).hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        android.text.SpannableString title = new android.text.SpannableString(wish);   // the greeting: bold, in the sea teal used across the app
        title.setSpan(new android.text.style.ForegroundColorSpan(0xFF1D9A94), 0, title.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, title.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        androidx.core.app.NotificationCompat.Builder b = ReminderScheduler.keepSmall(new androidx.core.app.NotificationCompat.Builder(c, WISH_CH))
            .setSmallIcon(R.drawable.ic_stat_lotus)
            .setContentTitle(title).setColor(NotificationArt.BANNER)   // the greeting in the app's teal as the title, then one short line made for that festival (plain text): no picture, no emojis
            .setContentText(line.isEmpty() ? null : line)
            .setStyle(line.isEmpty() ? new androidx.core.app.NotificationCompat.BigTextStyle().bigText(wish).setBigContentTitle("")
                                     : new androidx.core.app.NotificationCompat.BigTextStyle().bigText(line).setBigContentTitle(title))   // opened out, the whole line shows: nothing cut with ...
            .setContentIntent(pi).setAutoCancel(true);
        try { androidx.core.app.NotificationManagerCompat.from(c).notify(("wish" + id).hashCode(), b.build()); } catch (SecurityException e) { return false; }
        return true;
    }

    /** The greeting with one emoji from the festival's `occasionDayEmojis` (picked at random) at its end; unchanged when the list is missing or empty. */
    private static String withEmoji(String greeting, String emojisJson) {
        try {
            JSONArray a = new JSONArray(emojisJson == null || emojisJson.isEmpty() ? "[]" : emojisJson);
            java.util.List<String> l = new java.util.ArrayList<>();
            for (int i = 0; i < a.length(); i++) { String e = a.optString(i, "").trim(); if (!e.isEmpty()) l.add(e); }
            return l.isEmpty() ? greeting : greeting + " " + l.get(new java.util.Random().nextInt(l.size()));
        } catch (Exception e) { return greeting; }
    }

    /** Admin > Preview: the wish as the phone really shows it, now. Not counted as shown and not kept in the Alerts tab. */
    static boolean previewWish(Context c, String msg, String line, String emojis) {
        try { return msg != null && !msg.trim().isEmpty() && postWish(c, "preview", withEmoji(msg.trim(), emojis), line == null ? "" : line.trim()); } catch (Throwable t) { return false; }
    }

    /** The alarm went off: show the wish once. */
    static void showWish(Context c, Intent in) {
        try {
            String id = in.getStringExtra("id"), f = in.getStringExtra("folder"), msg = in.getStringExtra("msg"), line = in.getStringExtra("wish");
            long at = in.getLongExtra("at", -1);
            if (id == null || msg == null || msg.trim().isEmpty() || !OccasionRules.folderOk(f) || !OccasionRules.wishStillOk(at, System.currentTimeMillis())) return;
            SharedPreferences sp = sp(c);
            JSONArray w; try { w = new JSONArray(sp.getString("wished", "[]")); } catch (Exception e) { w = new JSONArray(); }
            for (int i = 0; i < w.length(); i++) if (id.equals(w.optString(i))) return;   // already shown
            String wish = msg.trim(), more = line == null ? "" : line.trim();
            if (!postWish(c, id, withEmoji(wish, in.getStringExtra("emojis")), more)) return;
            MessageCheck.addPending(c, "wish-" + id, more.isEmpty() ? wish : wish + ". " + more);   // kept in the Alerts tab as well
            w.put(id); while (w.length() > 40) w.remove(0);
            sp.edit().putString("wished", w.toString()).apply();
        } catch (Throwable ignored) { }
    }
}
