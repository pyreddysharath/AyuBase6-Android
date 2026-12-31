package com.ayubase6.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    /** Google's Drive permission screen answers here (see AyuDrive). */
    @Override
    public void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        if (AyuDrive.onResult(this, requestCode, resultCode, data)) return;
        super.onActivityResult(requestCode, resultCode, data);
    }
    /** The launch screen (animated logo, corner shapes, sign-in) is drawn by the page. While it loads the phone shows only the page colour, so the logo and shapes are not shown twice. Set to false to bring the old logo splash back. */
    private static final boolean WEB_LAUNCH = true;

    // Start screen (logo + name + "Life Basics") stays over the page until the page has drawn its first screen
    // (the page tells us through the plugin), or 8 s at most, so there is no white screen.
    static volatile boolean bootReady = false;
    // Launch timing (shown once as a short note when the launch screen ends, so a slow start can be reported): ms since the app process started
    static volatile long tCreate = 0, tReady = 0;
    static long sinceStart(long t) { try { return t > 0 ? t - android.os.Process.getStartElapsedRealtime() : 0; } catch (Throwable e) { return 0; } }
    static String sec(long ms) { return ms > 0 ? String.format(java.util.Locale.US, "%.1f", ms / 1000.0) : "?"; }
    // The status-bar strip at the top is reserved by the app itself, from the very first frame (it never moves or fills in later), and painted in the section colour
    // (the page tells us the colour through the plugin). The bottom stays full screen under the gesture bar.
    static volatile int barColor = 0xFFF6F8FB;
    // While the launch screen shows, the page uses the whole screen (the launch picture also covers the strip behind the clock and icons)
    static volatile boolean launchFull = false;
    // The launch screen is over. The page needs its top strip back (the page moves down), and that move would show as a jerk. So the whole screen is copied into a picture first,
    // the picture covers the screen while the page settles under it, then it fades away to the home page.
    // True once the launch screen is over: only then does a colour sent by the page repaint the start background (before that it would wipe the corner circles for a moment)
    static volatile boolean launchDone = false;
    static android.webkit.WebView scrollWv;
    // The scroll bar is drawn only while the finger is scrolling the page (and for a moment after, for the fling). Content changes, like opening a tab, never make it flash.
    static volatile long lastTouchAt = 0;
    static boolean scrollArmed = false;
    static final Runnable scrollBarOff = () -> { try { if (scrollWv != null) scrollWv.setVerticalScrollBarEnabled(false); } catch (Throwable ignored) {} };
    static void scrollBarsBack() {
        try {
            if (scrollWv == null || scrollArmed) return;
            scrollArmed = true;
            final android.webkit.WebView w = scrollWv;
            w.setVerticalScrollBarEnabled(false);
            w.setOnTouchListener((v, ev) -> {
                int act = ev.getActionMasked();
                if (act == android.view.MotionEvent.ACTION_MOVE) {
                    lastTouchAt = android.os.SystemClock.uptimeMillis();
                    w.removeCallbacks(scrollBarOff);
                    w.setVerticalScrollBarEnabled(true);
                } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                    w.removeCallbacks(scrollBarOff);
                    w.postDelayed(scrollBarOff, 1800);
                }
                return false;
            });
            w.setOnScrollChangeListener((v, x, y, ox, oy) -> {
                if (android.os.SystemClock.uptimeMillis() - lastTouchAt > 2500) w.setVerticalScrollBarEnabled(false);
            });
        } catch (Throwable ignored) {}
    }
    static void finishLaunch(final android.app.Activity a, final com.getcapacitor.PluginCall call) {
        launchDone = true;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> scrollBarsBack(), 1500);
        final com.getcapacitor.JSObject res = new com.getcapacitor.JSObject();
        // the plain page colour comes back behind the page once the launch is over
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> applyBarColor(a), 900);
        try {
            // (timing box removed)
        } catch (Throwable ignored) {}
        try {
            final android.view.View decor = a.getWindow().getDecorView();
            final int w = decor.getWidth(), h = decor.getHeight();
            if (!launchFull || w <= 0 || h <= 0 || !a.hasWindowFocus()) { launchFull = false; applyInsetsAgain(a); res.put("snap", false); call.resolve(res); return; }
            final android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            final android.os.Handler hd = new android.os.Handler(android.os.Looper.getMainLooper());
            android.view.PixelCopy.request(a.getWindow(), bmp, new android.view.PixelCopy.OnPixelCopyFinishedListener() {
                @Override public void onPixelCopyFinished(int copyResult) {
                    try {
                        if (copyResult != android.view.PixelCopy.SUCCESS) { launchFull = false; applyInsetsAgain(a); res.put("snap", false); call.resolve(res); return; }
                        final android.widget.ImageView iv = new android.widget.ImageView(a);
                        iv.setImageBitmap(bmp); iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
                        ((android.view.ViewGroup) decor).addView(iv, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                        applyBarColor(a);   // the corner circles under the page go away now, hidden behind the picture, so they are not seen lingering while it fades
                        launchFull = false; applyInsetsAgain(a);
                        res.put("snap", true); call.resolve(res);
                        hd.postDelayed(new Runnable() { @Override public void run() {
                            iv.animate().alpha(0f).setDuration(350).setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).withEndAction(new Runnable() { @Override public void run() {
                                try { ((android.view.ViewGroup) decor).removeView(iv); } catch (Throwable ignored) {}
                            } }).start();
                        } }, 380);
                    } catch (Throwable t) { launchFull = false; applyInsetsAgain(a); res.put("snap", false); call.resolve(res); }
                }
            }, hd);
        } catch (Throwable t) { launchFull = false; applyInsetsAgain(a); res.put("snap", false); call.resolve(res); }
    }
    static void applyInsetsAgain(android.app.Activity a) {
        try { android.view.View v = a.findViewById(android.R.id.content); if (v != null) androidx.core.view.ViewCompat.requestApplyInsets(v); } catch (Throwable ignored) {}
    }
    // The start window: the page colour with the two soft corner circles, drawn natively from the very first frame (no logo), so there is no blank screen before the page paints
    static class LaunchBg extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float dens;
        // After the launch the circles are no longer drawn and the page colour comes through; this is done by repainting, never by swapping the background (swapping it made the page dip for a moment)
        volatile boolean plain = false;
        volatile android.graphics.Bitmap art;   // a festival's launch picture, drawn instead of the lotus and circles while a festival is on
        private final android.graphics.Bitmap lotus;   // the same picture the phone's own start screen shows (864 px = 288 dp, lotus 132 dp wide, 48 dp above the centre), so the lotus does not move when the start screen lifts
        private long fadeT0 = 0;   // the corner circles fade in over 350 ms from the first frame the window is drawn (the lotus is already there)
        LaunchBg(float d, android.graphics.Bitmap lotusBmp) { dens = d; lotus = lotusBmp; }
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            p.setColor(plain ? barColor : 0xFFF6F8FB); p.setAlpha(255); c.drawRect(b, p);
            if (plain) return;
            float s = Math.min(0.8f * b.width(), 420f * dens), r = s / 2f, o = s * 0.143f;
            long now = android.os.SystemClock.uptimeMillis(); if (fadeT0 == 0) fadeT0 = now;
            float f = Math.min(1f, (now - fadeT0) / 350f); if (f < 1f) invalidateSelf();
            if (art == null) {   // no corner circles while a festival picture is on: they flashed for a moment before the picture covered them
                p.setColor(0xFFA9D58C); p.setAlpha(Math.round(230 * f)); c.drawCircle(b.left + o, b.top + o, r, p);
                p.setColor(0xFF93BFE8); p.setAlpha(Math.round(217 * f)); c.drawCircle(b.right - o, b.bottom - o, r, p);
            }
            if (lotus != null) { p.setAlpha(255); float h = 144f * dens; c.drawBitmap(lotus, null, new android.graphics.RectF(b.exactCenterX() - h, b.exactCenterY() - h, b.exactCenterX() + h, b.exactCenterY() + h), p); }   // 288 dp square, centred, as the start screen draws it
            android.graphics.Bitmap a = art;   // a festival: the lotus first, then the festival picture fades in over it
            if (a != null) {
                float g = Math.min(1f, Math.max(0f, (now - fadeT0 - 300) / 800f)); if (g < 1f) invalidateSelf();
                if (g > 0f) { float kk = Math.max(b.width() / (float) a.getWidth(), b.height() / (float) a.getHeight()), aw = a.getWidth() * kk, ah = a.getHeight() * kk; p.setFilterBitmap(true); p.setAlpha(Math.round(255 * g)); c.drawBitmap(a, null, new android.graphics.RectF(b.exactCenterX() - aw / 2f, b.exactCenterY() - ah / 2f, b.exactCenterX() + aw / 2f, b.exactCenterY() + ah / 2f), p); p.setAlpha(255); }
            }
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
    }
    static void applyBarColor(android.app.Activity a) {
        try {
            android.view.View v = a.findViewById(android.R.id.content);
            if (v == null) return;
            android.graphics.drawable.Drawable d = v.getBackground();
            if (d instanceof LaunchBg) { ((LaunchBg) d).plain = true; d.invalidateSelf(); } else v.setBackgroundColor(barColor);
        } catch (Throwable ignored) {}
    }

    static volatile int statusTopPx = 0;
    static float statusTopCss(android.content.Context c) { return statusTopPx / c.getResources().getDisplayMetrics().density; }
    // Gives the page the status bar's height and, on its own, the one CSS rule that makes the header grow by it (so it works even if the page copy
    // in the phone is an older one). Sent a few times, because the page may not be drawn yet the first time.
    private void pushStatusTop() {
        try {
            if (getBridge() == null || getBridge().getWebView() == null) return;
            final android.webkit.WebView wv = getBridge().getWebView();
            final float px = statusTopCss(this);
            if (px <= 0) return;   // never push a 0: it took the header's top room away for a moment (the page dipped after the launch)
            final String js = "(function(){try{var r=document.documentElement,px=" + px + ";"
                + "r.style.setProperty('--ayu-t',px+'px');if(window.ayuSetStatusTop){window.ayuSetStatusTop(px);return}"
                + "if(!document.getElementById('ayu-sb-native')){var st=document.createElement('style');st.id='ayu-sb-native';"
                + "st.textContent='html[data-ayu-sb] #app-nav{padding-top:calc(var(--ayu-pt,12px) + var(--ayu-sb,0px))!important}';(document.head||r).appendChild(st)}"
                + "r.style.setProperty('--ayu-t',px+'px');r.removeAttribute('data-ayu-sb');var n=document.getElementById('app-nav');if(px>0&&n){var pt=parseFloat(getComputedStyle(n).paddingTop);"
                + "r.style.setProperty('--ayu-pt',(isNaN(pt)?12:pt)+'px');r.style.setProperty('--ayu-sb',px+'px');r.setAttribute('data-ayu-sb','1')}}catch(e){}})()";
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            for (long d : new long[]{0, 700, 1800, 4000}) h.postDelayed(new Runnable() { @Override public void run() { try { wv.evaluateJavascript(js, null); } catch (Throwable ignored) {} } }, d);
        } catch (Throwable ignored) {}
    }

    private void showStartScreen() {
        // With the web launch screen the page draws everything itself from its first paint (the lotus, the petals, the drop). A plain page-coloured cover over the
        // page would hide the start of that animation, so no cover is added: the window already has the same colour until the page paints.
        if (WEB_LAUNCH) return;
        try {
            // Everything is placed from the start screen's own real size (as fractions of its width and height), so nothing changes size or moves if the window settles (system bars, density) while it is showing
            final android.view.View[] kids = new android.view.View[4];   // 0 green, 1 blue, 2 logo, 3 tip
            final android.widget.FrameLayout ov = new android.widget.FrameLayout(this) {
                @Override protected void onMeasure(int ws, int hs) {
                    int W = android.view.View.MeasureSpec.getSize(ws), H = android.view.View.MeasureSpec.getSize(hs);
                    setMeasuredDimension(W, H);
                    int cs = Math.round(150f * W / 180f), lw = Math.round(.78f * W);
                    int ex = android.view.View.MeasureSpec.EXACTLY;
                    if (kids[0] != null) kids[0].measure(android.view.View.MeasureSpec.makeMeasureSpec(cs, ex), android.view.View.MeasureSpec.makeMeasureSpec(cs, ex));
                    if (kids[1] != null) kids[1].measure(android.view.View.MeasureSpec.makeMeasureSpec(cs, ex), android.view.View.MeasureSpec.makeMeasureSpec(cs, ex));
                    if (kids[2] != null) kids[2].measure(android.view.View.MeasureSpec.makeMeasureSpec(lw, ex), android.view.View.MeasureSpec.makeMeasureSpec(Math.round(lw * 900f / 1020f), ex));
                    if (kids[3] != null) kids[3].measure(android.view.View.MeasureSpec.makeMeasureSpec(W, ex), android.view.View.MeasureSpec.makeMeasureSpec(H, android.view.View.MeasureSpec.AT_MOST));
                }
                @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
                    int W = r - l, H = b - t, cs = Math.round(150f * W / 180f), o1 = Math.round(55f * W / 180f), o2 = Math.round(60f * W / 180f);
                    int lw = Math.round(.78f * W), lh = Math.round(lw * 900f / 1020f), lt = (H - lh) / 2;
                    if (kids[0] != null) kids[0].layout(-o1, -o2, -o1 + cs, -o2 + cs);
                    if (kids[1] != null) kids[1].layout(W + o1 - cs, H + o2 - cs, W + o1, H + o2);
                    if (kids[2] != null) kids[2].layout((W - lw) / 2, lt, (W - lw) / 2 + lw, lt + lh);
                    if (kids[3] != null) { int tt = lt + Math.round(lh * 1.2f); kids[3].layout(0, tt, W, tt + kids[3].getMeasuredHeight()); }
                }
            };
            ov.setBackgroundColor(0xFFF6F8FB);   // the app's page colour, as the start screen before it
            // Two soft corner shapes in the logo's colours: green top-left, blue bottom-right (one big circle each; the earlier version with a smaller second circle is commit 37231e4)
            final int[][] sh = { {0xFFA9D58C, 230}, {0xFF93BFE8, 217} };
            for (int k = 0; k < 2 && !WEB_LAUNCH; k++) {
                int[] d = sh[k];
                android.view.View v = new android.view.View(this);
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(d[0]);
                v.setBackground(g); v.setAlpha(d[1] / 255f);
                kids[k] = v; ov.addView(v);
            }
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageResource(R.drawable.splash_brand);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            // A soft breathing pulse while the app loads (no progress implied)
            try {
                android.animation.ObjectAnimator pulse = android.animation.ObjectAnimator.ofPropertyValuesHolder(iv,
                    android.animation.PropertyValuesHolder.ofFloat(android.view.View.SCALE_X, 1f, 1.04f),
                    android.animation.PropertyValuesHolder.ofFloat(android.view.View.SCALE_Y, 1f, 1.04f),
                    android.animation.PropertyValuesHolder.ofFloat(android.view.View.ALPHA, 1f, 0.82f));
                pulse.setDuration(750); pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE); pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                pulse.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                pulse.start();
                iv.setTag(pulse);
            } catch (Throwable ignored) {}
            if (!WEB_LAUNCH) { kids[2] = iv; ov.addView(iv); }   // with the web launch screen the phone shows only the page colour: the page draws the logo and the corner shapes itself
            // One short tip under the logo (from the kept copy; nothing when there is none)
            final String tip = WEB_LAUNCH ? null : StartTips.pick(this);
            if (tip != null) {
                android.widget.TextView tv = new android.widget.TextView(this);
                tv.setText("\u201C" + tip + "\u201D"); tv.setTextColor(0xFF334155); tv.setTextSize(13f); tv.setGravity(android.view.Gravity.CENTER);
                try { android.graphics.Typeface lf = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.lora_italic); tv.setTypeface(lf != null ? lf : android.graphics.Typeface.defaultFromStyle(android.graphics.Typeface.ITALIC)); }
                catch (Throwable t) { tv.setTypeface(null, android.graphics.Typeface.ITALIC); }   // Lora italic; the system italic if it cannot load
                int pad = Math.round(28 * getResources().getDisplayMetrics().density);
                tv.setPadding(pad, 0, pad, 0);
                kids[3] = tv; ov.addView(tv);
            }
            final long minShow = tip != null ? 1500 : 0;
            // Added to the window itself (not the inset content area), so it always covers the whole screen, whatever the bars are doing
            try { ((android.view.ViewGroup) getWindow().getDecorView()).addView(ov, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)); }
            catch (Throwable t) { addContentView(ov, new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)); }
            final long t0 = android.os.SystemClock.uptimeMillis();
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.post(new Runnable() { @Override public void run() {
                long el = android.os.SystemClock.uptimeMillis() - t0;
                if ((bootReady && el >= minShow) || el > 8000) {
                    try { Object pa = iv.getTag(); if (pa instanceof android.animation.Animator) ((android.animation.Animator) pa).cancel(); } catch (Throwable ignored) {}
                    // Two steps so the logo never shows over the app: the logo, tip and corner shapes fade out first, then the plain page-coloured background fades to the app
                    for (android.view.View kv : kids) if (kv != null) kv.animate().alpha(0f).setDuration(320).setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
                    ov.animate().alpha(0f).setStartDelay(300).setDuration(450).setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).withEndAction(() -> {
                        try { ((android.view.ViewGroup) ov.getParent()).removeView(ov); } catch (Throwable ignored) {}
                    }).start();
                } else h.postDelayed(this, 40);
            } });
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        tCreate = android.os.SystemClock.elapsedRealtime();
        registerPlugin(AyuRemindersPlugin.class);
        registerPlugin(PlayUpdatePlugin.class);
        try {
            // The start screen (lotus + name) stays until the page has drawn its first screen (the page tells us through bootReady), 5 s at most, so there is no blank screen in between
            final long splashT0 = android.os.SystemClock.uptimeMillis();
            androidx.core.splashscreen.SplashScreen sp = androidx.core.splashscreen.SplashScreen.installSplashScreen(this);
            // The lotus stays on screen until the page says its launch screen is painted (bootReady), 5 s at most; then it goes, with no blank screen in between
            // The start screen (the lotus) now goes at the first frame: the window under it already holds the same lotus with the two corner circles, so lotus and edges are there together
            // (Option A) the lotus start screen stays until the page has painted its launch picture (bootReady), 5 s at most, then it goes straight to that picture
            if (WEB_LAUNCH) sp.setKeepOnScreenCondition(() -> !bootReady && android.os.SystemClock.uptimeMillis() - splashT0 < 5000);
            // The start screen no longer vanishes at once: the plain lotus fades out slowly over the page's own launch screen (festival picture or the normal welcome), which is already painted underneath
            sp.setOnExitAnimationListener(p -> {
                try {
                    final android.view.View sv = p.getView();
                    sv.animate().alpha(0f).setDuration(650).setInterpolator(new android.view.animation.DecelerateInterpolator()).withEndAction(() -> { try { p.remove(); } catch (Throwable ignored2) {} }).start();
                } catch (Throwable t) { try { p.remove(); } catch (Throwable ignored3) {} }
            });
        } catch (Throwable ignored) {}
        // Full screen from the very first moment: the start screen is laid out over the whole screen (under the status and navigation bars) straight away,
        // so it does not shift when the page later switches the bars to transparent (that shift made the corner shapes look bigger, then smaller)
        try {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
            getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            if (android.os.Build.VERSION.SDK_INT >= 28) getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        } catch (Throwable ignored) {}
        super.onCreate(savedInstanceState);
        try {
            final android.view.View content = findViewById(android.R.id.content);
            android.graphics.Bitmap lb = null;
            try { android.graphics.BitmapFactory.Options bo = new android.graphics.BitmapFactory.Options(); bo.inScaled = false; lb = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.splash_lotus, bo); } catch (Throwable ignored) {}
            LaunchBg lbg = new LaunchBg(getResources().getDisplayMetrics().density, lb);
            try { lbg.art = OccasionArt.launchPicture(this); } catch (Throwable ignored) { }
            content.setBackground(lbg);
            if (android.os.Build.VERSION.SDK_INT >= 33) { try { getSplashScreen().setSplashScreenTheme(R.style.AppTheme_NoActionBarLaunch); } catch (Throwable ignored) { } }   // always the normal lotus start screen (the white festival one, AppTheme_NoActionBarLaunch_Festival, is kept in styles.xml but not used); this also resets an earlier white setting
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
                androidx.core.graphics.Insets sb = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars() | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                // 3-button navigation: its buttons are drawn over the bottom of the page (the cookie "Accept" button was under them), so the page
                // stops above them. With gesture navigation (a thin line) nothing is tappable there and the page stays full screen.
                androidx.core.graphics.Insets tap = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.tappableElement());
                int bar = Math.max(tap.bottom, 0);
                // The strip under the clock and icons is taller than they are (up to about 40% of the bar). The page starts a quarter of the bar higher,
                // so that empty gap is gone. Not done when a camera notch reaches below the bar.
                int barOnly = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top;
                int top = sb.top;
                if (barOnly > 0 && sb.top <= barOnly) top = sb.top - Math.round(sb.top * 0.25f);
                // The page now runs up behind the status bar (its header shows the sky there), so no strip is reserved here: the bar's height goes to the page
                // (--ayu-sb), which gives its header that much room at the top. The height is the same as before, so nothing below moves.
                // A 0 here is the same insets handed in a second time after this listener already took the bar's height out of them: keep the real value
                if (top > 0 || statusTopPx == 0) statusTopPx = top;
                v.setPadding(tap.left, 0, tap.right, bar);
                pushStatusTop();
                // The page is told there is no top bar to avoid (the strip above it is already taken), so the top is the same from the first frame
                androidx.core.view.WindowInsetsCompat.Builder nb = new androidx.core.view.WindowInsetsCompat.Builder(insets)
                    .setInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars(), androidx.core.graphics.Insets.NONE)
                    .setInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout(), androidx.core.graphics.Insets.NONE);
                if (bar > 0) nb.setInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars(), androidx.core.graphics.Insets.NONE);   // taken here: the page must not add it again
                return nb.build();
            });
            androidx.core.view.ViewCompat.requestApplyInsets(content);
        } catch (Throwable ignored) {}
        showStartScreen();
        StartTips.refresh(this);
        // Text at the same size as the website: the phone's font-size setting does not enlarge the app's text.
        // (Pinch-zoom still works.) To follow the phone again, remove this line.
        if (getBridge() != null && getBridge().getWebView() != null) {
            android.webkit.WebView wv = getBridge().getWebView();
            wv.getSettings().setTextZoom(100);
            wv.setBackgroundColor(android.graphics.Color.TRANSPARENT);   // the start circles show through until the page paints
            // No stretch or bounce at the top and bottom of the page: the locked header and the bottom banner stay still. To bring the bounce back, remove this line.
            wv.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
            // No scroll bar drawn over the launch picture: it is off while the app starts and comes back once the launch is over.
            scrollWv = wv;
            wv.setVerticalScrollBarEnabled(false);
            wv.setHorizontalScrollBarEnabled(false);
            wv.postDelayed(() -> scrollBarsBack(), 10000);
            // Ads: the website's AdSense runs in the app through Google's WebView API for Ads.
            wv.getSettings().setJavaScriptEnabled(true);
            wv.getSettings().setDomStorageEnabled(true);
            wv.getSettings().setMediaPlaybackRequiresUserGesture(false);
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
            installVideoFullscreen(wv);
        }
        // A new version of the app: the WebView's kept copies of the old pages are dropped, so every screen is the new one
        try {
            android.content.SharedPreferences sp = getSharedPreferences("ayu_app", MODE_PRIVATE);
            int was = sp.getInt("www_version", 0), now = BuildConfig.VERSION_CODE;
            if (was != now) {
                sp.edit().putInt("www_version", now).apply();
                if (getBridge() != null && getBridge().getWebView() != null) {
                    android.webkit.WebView wv = getBridge().getWebView();
                    wv.clearCache(true);
                    wv.postDelayed(wv::reload, 300);
                }
            }
        } catch (Exception ignored) {}
        try { MessageCheck.schedule(this); } catch (Exception ignored) {}
        try { UpdateCheck.schedule(this); } catch (Exception ignored) {}
        try { OccasionArt.checkAsync(this); } catch (Exception ignored) {}   // festival notification pictures (checked at most every 6 hours)
    }

    // Video full screen: Capacitor's own web client closes a video's full screen straight away, so the video only filled the page and the
    // status bar stayed. Here the video is shown over the whole window and the status and navigation bars are hidden while it plays.
    // (A swipe from the edge shows the bars for a moment.) Back closes it. To go back to the old behaviour, remove the installVideoFullscreen call.
    private android.view.View fsView;
    private android.webkit.WebChromeClient.CustomViewCallback fsCallback;
    private androidx.activity.OnBackPressedCallback fsBack;

    private void fsBars(boolean hide) {
        try {
            androidx.core.view.WindowInsetsControllerCompat c = new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
            if (hide) {
                c.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            } else c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        } catch (Throwable ignored) {}
    }

    private void fsClose() {
        try {
            if (fsView != null) {
                android.view.ViewGroup p = (android.view.ViewGroup) fsView.getParent();
                if (p != null) p.removeView(fsView);
            }
        } catch (Throwable ignored) {}
        android.webkit.WebChromeClient.CustomViewCallback cb = fsCallback;
        fsView = null; fsCallback = null;
        if (fsBack != null) fsBack.setEnabled(false);
        fsBars(false);
        try { if (cb != null) cb.onCustomViewHidden(); } catch (Throwable ignored) {}
    }

    private void installVideoFullscreen(android.webkit.WebView wv) {
        try {
            if (fsBack == null) {
                fsBack = new androidx.activity.OnBackPressedCallback(false) {
                    @Override public void handleOnBackPressed() { fsClose(); }
                };
                getOnBackPressedDispatcher().addCallback(this, fsBack);
            }
            wv.setWebChromeClient(new com.getcapacitor.BridgeWebChromeClient(getBridge()) {
                @Override public void onShowCustomView(android.view.View view, android.webkit.WebChromeClient.CustomViewCallback callback) {
                    if (fsView != null) { try { callback.onCustomViewHidden(); } catch (Throwable ignored) {} return; }
                    fsView = view; fsCallback = callback;
                    view.setBackgroundColor(android.graphics.Color.BLACK);
                    ((android.view.ViewGroup) getWindow().getDecorView()).addView(view,
                        new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                    if (fsBack != null) fsBack.setEnabled(true);
                    fsBars(true);
                }
                @Override public void onHideCustomView() { fsClose(); }
            });
        } catch (Throwable ignored) {}
    }

    // Right after an install (and when the app is opened from the installer) the phone can hand over the screen edges late, so the page
    // sat cropped for a while and then grew to full screen. The edges are asked for again when the window gets focus and a few times shortly after.
    private void reapplyInsets() {
        try {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
            getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            final android.view.View content = findViewById(android.R.id.content);
            if (content != null) { androidx.core.view.ViewCompat.requestApplyInsets(content); content.requestLayout(); }
            if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().requestLayout();
            pushStatusTop();
        } catch (Throwable ignored) {}
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        reapplyInsets();
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        for (long d : new long[]{120, 400, 900, 1800}) h.postDelayed(this::reapplyInsets, d);
    }

    // Announcements: no notification while the app is in use (the banner shows in the app)
    @Override public void onResume() {
        super.onResume(); Notice.appVisible = true; Notice.clearTray(this); reapplyInsets(); if (fsView != null) fsBars(true);
        // Google's update window (or any window over the app) only pauses the app, it does not stop it: the page was drawn behind it and can come back blank for a moment.
        // The picture taken when the window opened covers the page until it has drawn again (a real stop/start is handled in onStart).
        try { if (pausedOnly && launchDone && getBridge() != null) ReturnSnap.show(this, getBridge().getWebView()); } catch (Throwable ignored) {}
        pausedOnly = false;
        try { ReminderScheduler.cancel(this, AyuRemindersPlugin.BACK_TAG); } catch (Exception ignored) {}   // back in the app: the "Tap to return" note goes
        try { OccasionArt.checkAsync(this); } catch (Exception ignored) {}
        PermWatch.noteOpen(this);   // remember Alarms & reminders / full-screen alarms; the "allow alarms" note and its timer go
    }
    private boolean pausedOnly = false;
    @Override public void onPause() { Notice.appVisible = false; super.onPause(); pausedOnly = true; keepLaunchAlive(); if (launchDone && fsView == null) ReturnSnap.take(this); }
    // Leaving while the start-up screens are still up: the page keeps running in the background (for up to 12 s) so the launch finishes there, and coming back shows the finished app, not a launch screen carrying on from where it stopped
    private void keepLaunchAlive() {
        try {
            if (launchDone || getBridge() == null || getBridge().getWebView() == null) return;
            final android.webkit.WebView wv = getBridge().getWebView();
            final android.os.Handler hh = new android.os.Handler(android.os.Looper.getMainLooper());
            final long t0 = android.os.SystemClock.uptimeMillis();
            hh.post(new Runnable() { @Override public void run() {
                try {
                    if (launchDone || android.os.SystemClock.uptimeMillis() - t0 > 12000) return;
                    wv.onResume(); wv.resumeTimers();
                    hh.postDelayed(this, 400);
                } catch (Throwable ignored) {}
            } });
        } catch (Throwable ignored) {}
    }
    // The launcher icon follows the festival: switched here, with the app out of sight, and by a daily check
    @Override public void onStop() { super.onStop(); pausedOnly = false; leftAt = android.os.SystemClock.uptimeMillis(); AyuDrive.appLeft(); keepLaunchAlive(); }

    // Coming back from another app: the page can be empty for a moment (Android has dropped it from memory), so after a long time away (5 minutes or more) the lotus is shown on the page colour for about a second, until the page has drawn again, then it fades away; short switches go straight to the page with no cover
    private long leftAt = 0;
    private android.view.View resumeCover;
    @Override public void onStart() {
        super.onStart();
        try {
            if (leftAt != 0 && android.os.SystemClock.uptimeMillis() - leftAt < 300000L && resumeCover == null && getBridge() != null) { ReturnSnap.show(this, getBridge().getWebView()); return; }   // a short time away: the screen as it was covers the page until it has drawn again
            if (leftAt == 0 || android.os.SystemClock.uptimeMillis() - leftAt < 300000L || resumeCover != null) return;
            if (getBridge() == null || getBridge().getWebView() == null) return;
            final android.view.ViewGroup root = (android.view.ViewGroup) findViewById(android.R.id.content);
            final android.widget.FrameLayout cover = new android.widget.FrameLayout(this);
            cover.setBackgroundColor(0xFFF6F8FB);
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageResource(R.drawable.splash_lotus);
            int sz = Math.round(288f * getResources().getDisplayMetrics().density);
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(sz, sz, android.view.Gravity.CENTER);
            cover.addView(iv, lp);
            root.addView(cover, new android.view.ViewGroup.LayoutParams(-1, -1));
            resumeCover = cover;
            final Runnable gone = () -> {
                if (resumeCover != cover) return;
                resumeCover = null;
                cover.animate().alpha(0f).setDuration(300).withEndAction(() -> { try { root.removeView(cover); } catch (Throwable ignored) { } }).start();
            };
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final boolean[] drawn = { false, false };   // [0] the page has drawn again, [1] the one second is over
            h.postDelayed(gone, 2500);   // never stays longer than this
            h.postDelayed(() -> { drawn[1] = true; if (drawn[0]) gone.run(); }, 1000);   // shown for at least a second, so it never just blinks
            getBridge().getWebView().postVisualStateCallback(System.nanoTime(), new android.webkit.WebView.VisualStateCallback() {
                @Override public void onComplete(long id) { drawn[0] = true; if (drawn[1]) h.postDelayed(gone, 120); }   // the page has drawn again
            });
        } catch (Throwable ignored) { }
    }

    // An alarm (or its preview) is ringing while Ayu Base6 is on screen: the volume buttons snooze or stop it
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        if ((k == android.view.KeyEvent.KEYCODE_VOLUME_UP || k == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) && AlarmService.current() != null) {
            boolean used = true;
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) used = AlarmService.current().keyPressed(k == android.view.KeyEvent.KEYCODE_VOLUME_UP);
            if (used) return true;   // the press is used for the alarm, not for the volume
        }
        return super.dispatchKeyEvent(e);
    }
}
