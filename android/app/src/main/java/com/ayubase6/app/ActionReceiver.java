package com.ayubase6.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A button on a reminder was tapped (Done, Not yet, Start): carry it out without opening the app. */
public class ActionReceiver extends BroadcastReceiver {
    static final String EXTRA_ACTION = "ayu_action", EXTRA_TAG = "ayu_tag", EXTRA_TITLE = "ayu_title", EXTRA_BODY = "ayu_body";

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final String key = intent.getStringExtra(ReminderScheduler.EXTRA_KEY), action = intent.getStringExtra(EXTRA_ACTION);
        final String tag = intent.getStringExtra(EXTRA_TAG), title = intent.getStringExtra(EXTRA_TITLE), body = intent.getStringExtra(EXTRA_BODY);
        if (ReminderScheduler.A_SWEEP.equals(intent.getAction())) {   // a reminder was swiped away or removed itself: drop the section header if nothing is left under it
            final PendingResult pr = goAsync();
            new Thread(() -> { try { Thread.sleep(700); } catch (InterruptedException ignored) { } try { ReminderScheduler.dropEmptySummaries(app); } finally { pr.finish(); } }, "ayu-sweep").start();
            return;
        }
        if (ReminderScheduler.A_REPOST.equals(intent.getAction())) {   // an alarm note was swiped away: put it back
            ReminderScheduler.repostAlarmNote(app, key, title, intent.getLongExtra(ReminderScheduler.EXTRA_RING_MS, 0), intent.getStringExtra(ReminderScheduler.EXTRA_SECTION)); return;
        }
        if (ReminderScheduler.A_EYES_DONE.equals(intent.getAction())) {   // Eyes (20-20-20): the countdown is over
            ReminderScheduler.eyesFinished(app, tag, title, intent.getStringExtra(ReminderScheduler.EXTRA_SECTION)); return;
        }
        if (ReminderScheduler.A_BREATHE_STEP.equals(intent.getAction())) {   // Breathing: the next stage
            ReminderScheduler.breatheStep(app, tag, title, intent.getIntExtra("ayu_step", 0), intent.getLongExtra("ayu_started", System.currentTimeMillis())); return;
        }
        if (ReminderScheduler.A_PALMS_STEP.equals(intent.getAction())) {   // Rub palms: the next stage
            ReminderScheduler.palmsStep(app, tag, title, intent.getIntExtra("ayu_step", 0), intent.getLongExtra("ayu_started", System.currentTimeMillis())); return;
        }
        if (ReminderScheduler.A_EYES_CLEAR.equals(intent.getAction())) {   // Eyes (20-20-20): the "done" message has been up for 2 seconds
            if (tag != null) ReminderScheduler.cancel(app, tag); return;
        }
        if (ReminderScheduler.A_UP_START.equals(action)) {   // "Start my day" on the note before the Wake-up Alarm
            ReminderScheduler.startMyDay(app, intent.getLongExtra(ReminderScheduler.EXTRA_RING_MS, 0)); return;
        }
        if (ReminderScheduler.A_UP_DISMISS.equals(action)) {   // "Dismiss" on the note before an alarm
            ReminderScheduler.dismissUpcoming(app, intent.getLongExtra(ReminderScheduler.EXTRA_RING_MS, 0)); return;
        }
        if (ReminderScheduler.A_SNOOZE_START.equals(action) && key != null) {   // "Start my day" on the Snoozed note of the Wake-up Alarm
            ReminderScheduler.startMyDaySnoozed(app, key); return;
        }
        if (ReminderScheduler.A_SNOOZE_OFF.equals(action) && key != null) {   // "Stop alarm" on the Snoozed note
            ReminderScheduler.cancelAlarmSnooze(app, key); AyuRemindersPlugin.alarmChanged(); return;
        }
        if (ReminderScheduler.A_BREATHE_START.equals(action) && tag != null) {   // Breathing: Start begins the 4 rounds (also on a Preview)
            ReminderScheduler.breatheStart(app, tag, title); return;
        }
        if (ReminderScheduler.A_PALMS_START.equals(action) && tag != null) {   // Rub palms: Start begins the 10 s rub and the 30 s rest (also on a Preview)
            ReminderScheduler.palmsStart(app, tag, title); return;
        }
        if (ReminderScheduler.A_EYES_START.equals(action) && tag != null) {   // Eyes (20-20-20): Start begins the countdown (also on a Preview)
            ReminderScheduler.eyesStart(app, tag, title); return;
        }
        if (key != null && key.startsWith("preview:")) { ReminderScheduler.cancel(app, tag); return; }   // a button on a Preview notification: just close it
        final PendingResult done = goAsync();
        new Thread(() -> {
            try {
                ReminderScheduler.applyAction(app, key, action, tag, title, body);
                if ("done".equals(action) && key != null) AlarmService.stopIfKey(key);
                AyuRemindersPlugin.actionsWaiting();   // the app, if it is open, applies it at once
            } finally { done.finish(); }
        }, "ayu-action").start();
    }
}
