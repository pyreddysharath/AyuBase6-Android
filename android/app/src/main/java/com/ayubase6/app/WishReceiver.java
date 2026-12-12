package com.ayubase6.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The festival-day wish alarm (see OccasionArt.scheduleWishes): shows the wish notification. */
public class WishReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context c = context.getApplicationContext();
        final Intent in = intent;
        final PendingResult pr = goAsync();
        new Thread(() -> { try { OccasionArt.showWish(c, in); } catch (Throwable ignored) { } finally { pr.finish(); } }, "ayu-wish").start();
    }
}
