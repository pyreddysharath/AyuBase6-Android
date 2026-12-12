package com.ayubase6.app;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Locale;

/** Date rules for occasions/occasions.json (same as the website): only DD-MMM-YYYY, e.g. 12-Dec-2026; both ends inclusive. */
final class OccasionRules {
    private OccasionRules() {}
    private static final DateTimeFormatter FMT = new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yyyy").toFormatter(Locale.ENGLISH);

    /** The date, or null when it is not written as DD-MMM-YYYY. */
    static LocalDate parse(String s) {
        if (s == null) return null;
        try { return LocalDate.parse(s.trim(), FMT); } catch (Exception e) { return null; }
    }

    /** True when start and end both read and {@code today} is from start to end, both included. */
    static boolean active(String start, String end, LocalDate today) {
        LocalDate a = parse(start), b = parse(end);
        return a != null && b != null && !today.isBefore(a) && !today.isAfter(b);
    }

    /** True when the end date has not passed (so its files are still worth keeping). */
    static boolean notEnded(String end, LocalDate today) {
        LocalDate b = parse(end);
        return b != null && !today.isAfter(b);
    }

    static boolean folderOk(String f) { return f != null && f.matches("[a-z0-9\\-]{1,40}"); }
    static boolean imageName(String n) { return n != null && n.matches("[A-Za-z0-9_\\-]{1,60}\\.(png|webp|jpg|jpeg)"); }

    /** When the festival-day wish is due: 9 AM on that day in the given zone (the phone's), or -1 when the day is not DD-MMM-YYYY. */
    static long wishAt(String day, java.time.ZoneId zone) {
        LocalDate d = parse(day);
        return d == null ? -1 : d.atTime(9, 0).atZone(zone).toInstant().toEpochMilli();
    }

    /** A wish that comes up late (phone off at 9 AM) is still shown within 3 hours; after that it is skipped. */
    static boolean wishStillOk(long at, long now) { return at >= 0 && now <= at + 3 * 3600 * 1000L; }
}
