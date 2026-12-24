package com.ayubase6.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/**
 * The launcher icon. The manifest holds two aliases of the same icon: IconMain (colour logo on white, with a one-colour layer) and IconDark
 * (the colour logo on a transparent background, for launchers that put every icon on a dark plate). Exactly one is enabled.
 * Settings → Tabs → App look → "Dark-plate launcher" chooses; off by default.
 */
final class LauncherIcon {
    private LauncherIcon() {}
    private static final String PKG = "com.ayubase6.app.";

    static boolean darkOn(Context c) { try { return c.getSharedPreferences("ayu_festicon", Context.MODE_PRIVATE).getBoolean("dark", false); } catch (Throwable t) { return false; } }
    static void setDarkOn(Context c, boolean on) { try { c.getSharedPreferences("ayu_festicon", Context.MODE_PRIVATE).edit().putBoolean("dark", on).apply(); } catch (Throwable ignored) { } }

    private static boolean enabled(PackageManager pm, String name, boolean manifestDefault) {
        int st = pm.getComponentEnabledSetting(new ComponentName("com.ayubase6.app", name));
        if (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return true;
        if (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return manifestDefault;
        return false;
    }

    /** Makes the wanted alias the only enabled one (the wanted one is enabled first, so there is never a moment with no icon). */
    static synchronized void apply(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            boolean dark = darkOn(c);
            String want = PKG + (dark ? "IconDark" : "IconMain"), other = PKG + (dark ? "IconMain" : "IconDark");
            if (!enabled(pm, want, !dark))
                pm.setComponentEnabledSetting(new ComponentName("com.ayubase6.app", want), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            if (enabled(pm, other, dark))
                pm.setComponentEnabledSetting(new ComponentName("com.ayubase6.app", other), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        } catch (Throwable ignored) { }
    }
}
