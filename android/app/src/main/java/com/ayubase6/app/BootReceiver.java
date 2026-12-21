package com.ayubase6.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Sets the reminder alarm again after a restart, an app update, a clock or time-zone change,
 * and when "Alarms & reminders" is allowed (so the alarm becomes exact).
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final PendingResult done = goAsync();
        new Thread(() -> {
            try { LauncherIcon.apply(app); LauncherIcon.scheduleDaily(app); } catch (Throwable ignored) {} try { ReminderScheduler.reschedule(app); try { ClockNotifier.refresh(app); } catch (Exception ignored) {} try { AnnouncementCheck.schedule(app); } catch (Exception ignored) {} try { MessageCheck.schedule(app); } catch (Exception ignored) {} try { UpdateCheck.schedule(app); } catch (Exception ignored) {} try { OccasionArt.scheduleWishes(app); } catch (Exception ignored) {} try { TrialNotice.rearm(app); } catch (Exception ignored) {} try { SubNotice.rearm(app); } catch (Exception ignored) {} if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) PermWatch.afterUpdate(app); }
            finally { done.finish(); }
        }, "ayu-boot").start();
    }
}
