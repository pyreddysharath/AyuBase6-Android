package com.ayubase6.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Coming back to the app after a short time away (a link opened in Chrome, another app, the recent-apps screen).
 * Android has dropped the page's drawn pieces by then, so for a few frames the page shows white with only some small parts of it.
 * The screen as it was when the person left is kept, shown over the page for those frames, and faded away as soon as the page has drawn again.
 * Nothing here changes what the page is: if the picture cannot be taken or shown, the app behaves exactly as before.
 */
final class ReturnSnap {
    private static Bitmap snap;                 // the screen as it was when the app was left
    private static View shown;                  // the picture currently over the page
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Runnable DROP = new Runnable() { @Override public void run() { snap = null; } };

    private ReturnSnap() {}

    /** The app is leaving the screen: keep a picture of it. */
    static void take(final Activity a) {
        try {
            H.removeCallbacks(DROP);
            snap = null;
            final View decor = a.getWindow().getDecorView();
            final int w = decor.getWidth(), h = decor.getHeight();
            if (w <= 0 || h <= 0 || shown != null) return;
            final Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            PixelCopy.request(a.getWindow(), bmp, new PixelCopy.OnPixelCopyFinishedListener() {
                @Override public void onPixelCopyFinished(int result) {
                    if (result == PixelCopy.SUCCESS) { snap = bmp; H.postDelayed(DROP, 240000L); }   // not kept for more than 4 minutes
                    else bmp.recycle();
                }
            }, H);
        } catch (Throwable ignored) { snap = null; }
    }

    /** The app is back on screen: cover the page with that picture until the page has drawn again. */
    static void show(final Activity a, final WebView wv) {
        try {
            final Bitmap bmp = snap;
            snap = null;
            if (bmp == null || wv == null || shown != null) return;
            final ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            if (bmp.getWidth() != decor.getWidth() || bmp.getHeight() != decor.getHeight()) return;   // the screen turned or resized: the old picture no longer fits
            final ImageView iv = new ImageView(a);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            decor.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            shown = iv;
            final long t0 = SystemClock.uptimeMillis();
            final boolean[] done = { false };
            final Runnable gone = new Runnable() { @Override public void run() {
                if (done[0]) return;
                done[0] = true;
                iv.animate().alpha(0f).setDuration(160).withEndAction(new Runnable() { @Override public void run() {
                    try { decor.removeView(iv); } catch (Throwable ignored) {}
                    if (shown == iv) shown = null;
                    bmp.recycle();
                } }).start();
            } };
            H.postDelayed(gone, 1200);   // never stays longer than this
            wv.postVisualStateCallback(SystemClock.uptimeMillis(), new WebView.VisualStateCallback() {
                @Override public void onComplete(long id) {
                    // the page has drawn again; a short hold so its first full frame is really on screen
                    long wait = Math.max(0, 120 - (SystemClock.uptimeMillis() - t0));
                    H.postDelayed(gone, wait);
                }
            });
        } catch (Throwable ignored) { shown = null; }
    }
}
