package com.ayubase6.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The launcher icon (home screen, app drawer, app switcher) follows the festival. The manifest holds the normal icon (IconDefault) and one
 * icon per festival (Icon + folder name); exactly one is enabled. The festival comes from the saved occasions list (works offline).
 * It is switched while the app is in the background (and by a daily check), never while the app is in use. Any failure leaves the icon as it is.
 */
final class LauncherIcon {
    private LauncherIcon() {}
    private static final String[] FOLDERS = {"bakrid", "christmas", "dasara", "diwali", "easter", "holi", "krishnashtami", "newyear", "onam", "rakhi", "ramzan", "sankranti", "ugadi", "vinayaka"};
    private static final String PKG = "com.ayubase6.app.";

    /** Settings → Setup → App look → "Festival app icon" (on unless the person turned it off). */
    static boolean userOn(Context c) { try { return c.getSharedPreferences("ayu_festicon", Context.MODE_PRIVATE).getBoolean("on", true); } catch (Throwable t) { return true; } }
    static void setUserOn(Context c, boolean on) { try { c.getSharedPreferences("ayu_festicon", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply(); } catch (Throwable ignored) { } }

    /** Settings → Setup → App look → "Dark-plate launcher": uses the same icons on a transparent background (for launchers that put every icon on a dark plate). Off by default. */
    static boolean darkOn(Context c) { try { return c.getSharedPreferences("ayu_festicon", Context.MODE_PRIVATE).getBoolean("dark", false); } catch (Throwable t) { return false; } }
    static void setDarkOn(Context c, boolean on) { try { c.getSharedPreferences("ayu_festicon", Context.MODE_PRIVATE).edit().putBoolean("dark", on).apply(); } catch (Throwable ignored) { } }

    private static String alias(String folder, boolean dark) {
        String p = PKG + (dark ? "IconDark" : "Icon");
        if (folder == null) return p + (dark ? "Default" : "Default");
        String f = folder.toLowerCase(java.util.Locale.ROOT);
        for (String k : FOLDERS) if (k.equals(f)) return p + Character.toUpperCase(f.charAt(0)) + f.substring(1);
        return p + "Default";   // a festival with no bundled icon: the normal icon
    }

    private static boolean enabled(PackageManager pm, String name, boolean manifestDefault) {
        int st = pm.getComponentEnabledSetting(new ComponentName("com.ayubase6.app", name));
        if (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return true;
        if (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return manifestDefault;
        return false;
    }

    /** Makes the icon of today's festival (or the normal one) the only enabled one. */
    static synchronized void apply(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            boolean dark = darkOn(c);
            String want = userOn(c) ? alias(OccasionArt.iconFolder(c), dark) : alias(null, dark);   // today's festival icon, or the normal icon when no festival is on
            String def = PKG + "IconDefault";
            // enable the wanted one first, so there is never a moment with no icon
            if (!enabled(pm, want, want.equals(def)))
                pm.setComponentEnabledSetting(new ComponentName("com.ayubase6.app", want), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            java.util.List<String> all = new java.util.ArrayList<>(); all.add(def);
            all.add(PKG + "IconDarkDefault");
            for (String k : FOLDERS) { all.add(PKG + "Icon" + Character.toUpperCase(k.charAt(0)) + k.substring(1)); all.add(PKG + "IconDark" + Character.toUpperCase(k.charAt(0)) + k.substring(1)); }
            for (String n : all) {
                if (n.equals(want)) continue;
                if (enabled(pm, n, n.equals(def)))
                    pm.setComponentEnabledSetting(new ComponentName("com.ayubase6.app", n), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            }
        } catch (Throwable ignored) { }
    }

    /** One quiet check a day (a little after midnight, India time), so the icon changes on the festival's first day even if the app is not opened. */
    static void scheduleDaily(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE); if (am == null) return;
            PendingIntent pi = PendingIntent.getBroadcast(c, 7312, new Intent(c, IconDayReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long at = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1).atTime(0, 10).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli();
            am.setInexactRepeating(AlarmManager.RTC, at, AlarmManager.INTERVAL_DAY, pi);
        } catch (Throwable ignored) { }
    }
}
