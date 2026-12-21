package com.ayubase6.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The daily festival-icon check (see LauncherIcon.scheduleDaily). */
public class IconDayReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) { LauncherIcon.apply(context.getApplicationContext()); }
}
