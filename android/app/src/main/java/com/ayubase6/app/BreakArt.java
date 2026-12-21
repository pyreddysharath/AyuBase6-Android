package com.ayubase6.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import androidx.core.graphics.PathParser;

import java.util.HashMap;
import java.util.Map;

/** The Health Breaks icons (the same shapes as the cards in the web app), drawn faint for the right side of a break notification. */
final class BreakArt {
    private BreakArt() { }

    private static final Map<String, String[]> PATHS = new HashMap<>();
    private static final Map<String, Bitmap> CACHE = new HashMap<>();
    static {
        String eye = "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5C21.27 7.61 17 4.5 12 4.5zm0 12.5a5 5 0 110-10 5 5 0 010 10zm0-8a3 3 0 100 6 3 3 0 000-6z";
        PATHS.put("break", new String[]{eye});
        PATHS.put("break-ex", new String[]{eye});
        PATHS.put("walk", new String[]{"M13.5 5.5a2 2 0 100-4 2 2 0 000 4zM9.8 8.9L7 23h2.1l1.8-8 2.1 2v6h2v-7.5l-2.1-2 .6-3C14.8 12 16.8 13 19 13v-2c-1.9 0-3.5-1-4.3-2.4l-1-1.6c-.4-.6-1-1-1.7-1-.3 0-.5.1-.8.1L6 8.3V13h2V9.6l1.8-.7z"});
        PATHS.put("stand", new String[]{"M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z"});
        PATHS.put("drink", new String[]{"M12 2C8 8 4 12.5 4 16a8 8 0 0016 0c0-3.5-4-8-8-14z"});
        PATHS.put("posture", new String[]{"M9 2.2a2.3 2.3 0 110 4.6 2.3 2.3 0 010-4.6z", "M7.5 8h3l.5 5h4.5l1.5 6h-2.2l-1.1-4H9.5L8 8.5z", "M5 21h6v-2H5z"});
        PATHS.put("stretch", new String[]{"M20.5 6c-2.61.7-5.67 1-8.5 1s-5.89-.3-8.5-1L3 8c1.86.5 4 .83 6 1v13h2v-6h2v6h2V9c2-.17 4.14-.5 6-1l-.5-2zM12 6c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2z"});
        PATHS.put("breathe", new String[]{"M14.5 17c0 1.65-1.35 3-3 3s-3-1.35-3-3h2c0 .55.45 1 1 1s1-.45 1-1-.45-1-1-1H2v-2h9.5c1.65 0 3 1.35 3 3zM19 6.5C19 4.57 17.43 3 15.5 3S12 4.57 12 6.5h2c0-.83.67-1.5 1.5-1.5s1.5.67 1.5 1.5S16.33 8 15.5 8H2v2h13.5c1.93 0 3.5-1.57 3.5-3.5zm-.5 4.5H2v2h16.5c.83 0 1.5.67 1.5 1.5s-.67 1.5-1.5 1.5v2c1.93 0 3.5-1.57 3.5-3.5S20.43 11 18.5 11z"});
    }

    /** The break a notification key stands for (a preview or scheduled prefix is ignored), or null when it is not one of the icons. */
    static String norm(String key) {
        if (key == null) return null;
        String k = key.replaceFirst("^(preview[-:]|nudge-)+", "");
        if (PATHS.containsKey(k)) return k;
        if (k.equals("eyeex")) return "break-ex";
        for (String t : new String[]{"break-ex", "posture", "stretch", "breathe", "stand", "drink", "walk", "break"}) if (k.endsWith(t)) return t;
        return null;
    }

    /** The icon in the given colour, faint (about 18%), as a square picture; null when the break has no icon. */
    static synchronized Bitmap icon(String key, int color) {
        String[] ps = key == null ? null : PATHS.get(key);
        if (ps == null) return null;
        String ck = key + "#" + color;
        Bitmap b = CACHE.get(ck);
        if (b != null) return b;
        try {
            int s = 192;
            b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.scale(s / 24f, s / 24f);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setAlpha(46);
            for (String d : ps) {
                Path path = PathParser.createPathFromPathData(spaceArcs(d));
                if (path != null) cv.drawPath(path, p);
            }
            CACHE.put(ck, b);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Writes every arc (a / A) with its seven numbers, and its two flags, apart: "a8 8 0 0016 0" becomes "a8 8 0 0 0 16 0". Compact flags are valid SVG but not every path reader accepts them. */
    static String spaceArcs(String d) {
        StringBuilder o = new StringBuilder();
        int n = d.length(), i = 0;
        char cmd = 0;
        while (i < n) {
            char ch = d.charAt(i);
            if (Character.isLetter(ch)) { cmd = ch; o.append(ch).append(' '); i++; continue; }
            if (cmd != 'a' && cmd != 'A') { o.append(ch); i++; continue; }
            for (int k = 0; k < 7; k++) {
                while (i < n && (d.charAt(i) == ' ' || d.charAt(i) == ',')) i++;
                if (i >= n) break;
                int st = i;
                if (k == 3 || k == 4) { i++; }                                    // a flag is one character: 0 or 1
                else {
                    if (d.charAt(i) == '-' || d.charAt(i) == '+') i++;
                    while (i < n && Character.isDigit(d.charAt(i))) i++;
                    if (i < n && d.charAt(i) == '.') { i++; while (i < n && Character.isDigit(d.charAt(i))) i++; }
                }
                o.append(d, st, i).append(' ');
            }
            while (i < n && (d.charAt(i) == ' ' || d.charAt(i) == ',')) i++;
            if (i < n && !Character.isLetter(d.charAt(i))) continue;               // another arc follows without a new letter
        }
        return o.toString();
    }
}
