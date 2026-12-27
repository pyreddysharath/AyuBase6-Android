package com.ayubase6.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.util.Date;

/**
 * The ringing alarm, full screen (also over the lock screen): Snooze, Stop and I’m up (or ✓ Done).
 * The phone's buttons do what the alarm's Button controls say.
 */
public class AlarmActivity extends Activity {
    private TextView titleView, bodyView;
    private LinearLayout snoozeBtn, upBtn, doneBtn;
    private TextView snoozeTxt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        AlarmService.screen = new WeakReference<>(this);

        AlarmService s0 = AlarmService.current();
        NotificationArt.Theme t = s0 != null ? s0.theme() : NotificationArt.ROUTINES;   // Checks or Reminders colours
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding((int) (28 * dp), (int) (48 * dp), (int) (28 * dp), (int) (48 * dp));
        // A calm, muted tone of the section colour (not the near-white of the notifications): easy on the eyes first thing in the morning
        boolean care = t == NotificationArt.ROUTINES;   // Day (green); every other alarm is Clock blue
        final int ink = Color.parseColor(care ? "#1f4a10" : "#0f3d52"), btn = Color.parseColor(care ? "#4a8a2c" : "#2a7392");
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.parseColor(care ? "#bfe0a8" : "#a8d4e7"), Color.parseColor(care ? "#9ccb80" : "#7db8d2")}));

        ImageView logo = new ImageView(this);
        logo.setImageBitmap(NotificationArt.alarm(t));   // the alarm clock in the section's colour
        root.addView(logo, new LinearLayout.LayoutParams((int) (84 * dp), (int) (84 * dp)));

        TextView time = text(DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date()), 44, ink, true);
        root.addView(time, lp(18 * dp));
        titleView = text("", 26, ink, true);   // the alarm's name; blank when it has none
        root.addView(titleView, lp(10 * dp));
        bodyView = text("", 17, ink, false);
        root.addView(bodyView, lp(8 * dp));

        // Snooze, Stop, I'm up (or ✓ Done): the same order as the notification; each has its icon at the same place on the left
        snoozeBtn = pill("Snooze", R.drawable.ic_btn_snooze, btn, Color.WHITE);
        snoozeBtn.setOnClickListener(v -> { AlarmService s = AlarmService.current(); if (s != null) s.snooze(); finish(); });
        root.addView(snoozeBtn, lp(36 * dp));
        LinearLayout stop = pill("Stop", R.drawable.ic_btn_stop, Color.parseColor(care ? "#2f4a22" : "#22485a"), Color.WHITE);
        stop.setOnClickListener(v -> { AlarmService s = AlarmService.current(); if (s != null) s.userStop(); finish(); });
        root.addView(stop, lp(12 * dp));
        upBtn = pill("I\u2019m up", R.drawable.ic_btn_up, Color.parseColor("#f2c14e"), Color.parseColor("#4a3500"));
        upBtn.setOnClickListener(v -> { AlarmService s = AlarmService.current(); if (s != null) s.userUp(); finish(); });
        root.addView(upBtn, lp(12 * dp));
        doneBtn = pill("\u2713 Done", 0, Color.parseColor("#f2c14e"), Color.parseColor("#4a3500"));
        doneBtn.setOnClickListener(v -> { AlarmService s = AlarmService.current(); if (s != null) s.done(); finish(); });
        root.addView(doneBtn, lp(12 * dp));
        setContentView(root);
        refresh();
    }

    private LinearLayout.LayoutParams lp(float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = (int) top;
        return p;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(sp); v.setTextColor(color); v.setGravity(Gravity.CENTER);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    /** A full-width button: the icon sits at the same place on the left of every button, the words are centred. */
    private LinearLayout pill(String label, int icon, int bg, int fg) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL); b.setGravity(Gravity.CENTER_VERTICAL);
        b.setMinimumHeight((int) (56 * dp)); b.setClickable(true); b.setFocusable(true);
        GradientDrawable d = new GradientDrawable(); d.setCornerRadius(14 * dp); d.setColor(bg);
        b.setBackground(d);
        ImageView ic = new ImageView(this);
        if (icon != 0) { ic.setImageResource(icon); ic.setColorFilter(fg); }
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams((int) (28 * dp), (int) (28 * dp));
        ip.setMarginStart((int) (22 * dp));
        b.addView(ic, ip);
        TextView t = text(label, 18, fg, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginEnd((int) (50 * dp));   // balances the icon, so the words stay in the middle
        b.addView(t, tp);
        b.setTag(t);
        return b;
    }

    void refresh() {
        AlarmService s = AlarmService.current();
        if (s == null) { finish(); return; }
        String name = ReminderScheduler.noTime(s.title).trim();   // the time is already shown big: no "Alarm · 7:00 AM" under it
        if (name.equalsIgnoreCase("alarm")) name = "";
        titleView.setText(name);
        titleView.setVisibility(name.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        String msg = s.body == null ? "" : s.body.trim();
        if (msg.equalsIgnoreCase("Good morning! Time to start your day.") || msg.equalsIgnoreCase("Time to start your day.")) msg = "";   // the wake-up alarm shows no text
        if (msg.equalsIgnoreCase("Your alarm.") || msg.equalsIgnoreCase("Your alarm") || "alarm-wake".equals(s.key)) msg = "";   // the Day Plan alarm shows only the time
        bodyView.setText(msg);
        bodyView.setVisibility(msg.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        if (s.canSnooze()) { ((TextView) snoozeBtn.getTag()).setText("Snooze " + s.snoozeMin() + " min"); snoozeBtn.setVisibility(android.view.View.VISIBLE); }
        else snoozeBtn.setVisibility(android.view.View.GONE);
        upBtn.setVisibility("alarm-wake".equals(s.key) ? android.view.View.VISIBLE : android.view.View.GONE);
        doneBtn.setVisibility(s.key.startsWith("routine-") ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    @Override
    protected void onResume() { super.onResume(); if (AlarmService.current() == null) finish(); }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            AlarmService s = AlarmService.current();
            if (s != null && s.keyPressed(keyCode == KeyEvent.KEYCODE_VOLUME_UP)) { finish(); return true; }   // a button with no action does nothing (the volume stays)
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (AlarmService.screen.get() == this) AlarmService.screen = new WeakReference<>(null);
        super.onDestroy();
    }
}
