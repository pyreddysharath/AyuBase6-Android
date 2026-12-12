package com.ayubase6.app;

import android.content.Context;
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

    private static File root(Context c) { return new File(c.getFilesDir(), "occasions"); }
    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static void checkAsync(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        new Thread(() -> { try { check(c); } catch (Throwable ignored) { } }, "ayu-occ").start();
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
            JSONArray list = new JSONObject(json).optJSONArray("occasions");
            LocalDate today = LocalDate.now(IST);
            Set<String> keep = new HashSet<>();
            SharedPreferences.Editor ed = sp.edit();
            if (list != null) for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                JSONObject show = o.optJSONObject("show");
                if (show != null && !show.optBoolean("notification", true)) continue;
                String f = o.optString("folder", "");
                if (!OccasionRules.folderOk(f) || !OccasionRules.notEnded(o.optString("end", ""), today)) continue;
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
            ed.putLong("t", now).apply();
            prune(root(c), keep);
        } catch (Throwable e) {
            sp.edit().putLong("t", now - EVERY + 30 * 60000L).apply();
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

    /** The occasion on today whose notifications carry a picture (latest start wins), or null. */
    private static String activeFolder(Context c) {
        try {
            String json = sp(c).getString("json", null); if (json == null) return null;
            JSONArray list = new JSONObject(json).optJSONArray("occasions"); if (list == null) return null;
            LocalDate today = LocalDate.now(IST), bestStart = null; String best = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || !o.optBoolean("enabled", false)) continue;
                JSONObject show = o.optJSONObject("show");
                if (show != null && !show.optBoolean("notification", true)) continue;
                String f = o.optString("folder", "");
                if (!OccasionRules.folderOk(f) || !OccasionRules.active(o.optString("start", ""), o.optString("end", ""), today)) continue;
                LocalDate s = OccasionRules.parse(o.optString("start", ""));
                if (bestStart == null || s.isAfter(bestStart)) { bestStart = s; best = f; }
            }
            return best;
        } catch (Throwable e) { return null; }
    }

    private static Bitmap lastBmp; private static long lastAt;
    /** One of today's festival pictures (random, not the one before), or null when no occasion is on. The collapsed and the opened notification
     *  are drawn a moment apart: asking again within a few seconds gives the same picture. */
    static synchronized Bitmap pick(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastAt < 4000) return lastBmp;
        Bitmap b = null;
        try {
            String f = activeFolder(c);
            File[] fs = f == null ? null : new File(root(c), f).listFiles((d, n) -> OccasionRules.imageName(n));
            if (fs != null && fs.length > 0) {
                List<File> opts = new ArrayList<>();
                String last = sp(c).getString("last", "");
                for (File x : fs) if (fs.length == 1 || !x.getPath().equals(last)) opts.add(x);
                File ch = opts.get(RND.nextInt(opts.size()));
                b = BitmapFactory.decodeFile(ch.getPath());
                if (b != null) sp(c).edit().putString("last", ch.getPath()).apply();
            }
        } catch (Throwable ignored) { b = null; }
        lastBmp = b; lastAt = now;
        return b;
    }
}
