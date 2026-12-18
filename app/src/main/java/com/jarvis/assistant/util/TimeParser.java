package com.jarvis.assistant.util;

import androidx.annotation.Nullable;

import java.util.Calendar;
import java.util.Locale;

/**
 * Turns phrases like
 * <ul>
 *   <li>"tomorrow 7 am" / "kal sokal 7 tay"</li>
 *   <li>"tonight 9:30" / "rat 9 tar sathe"</li>
 *   <li>"আজ বিকাল ৫টা"</li>
 * </ul>
 * into a concrete date + time.
 *
 * <p>English and Bangla keywords are handled together, because the user is
 * expected to mix both ("Banglish"). Works with both ASCII and Bengali
 * digits — callers normalise first with {@link TextMatcher#normalize}.
 */
public final class TimeParser {

    private TimeParser() {
    }

    /** Resolved wall-clock date/time. */
    public static final class When {
        /** True when the phrase named a day (today/tomorrow/weekday/…). */
        public boolean dateSet;
        /** True when the phrase named a clock time. */
        public boolean timeSet;

        public int year;
        public int month;   // 0-based (Calendar.MONTH)
        public int day;

        public int hour;    // 0-23
        public int minute;

        /** Epoch millis for this date/time in the device's timezone, or 0. */
        public long toEpoch() {
            if (!timeSet) {
                return 0L;
            }
            Calendar c = Calendar.getInstance();
            if (dateSet) {
                c.set(year, month, day);
            }
            c.set(Calendar.HOUR_OF_DAY, hour);
            c.set(Calendar.MINUTE, minute);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long result = c.getTimeInMillis();
            // A date-less "7 am" means the next 7 am if it has already passed.
            if (!dateSet && result <= System.currentTimeMillis()) {
                c.add(Calendar.DAY_OF_YEAR, 1);
                result = c.getTimeInMillis();
            }
            return result;
        }
    }

    /** @return the resolved time, or {@code null} if the phrase named none. */
    @Nullable
    public static When parse(String normalized) {
        if (normalized == null || normalized.isEmpty()) {
            return null;
        }

        Calendar now = Calendar.getInstance();
        When when = new When();

        // ------------------------------------------------------------ date ---
        if (TextMatcher.containsAny(normalized,
                new String[]{"day after tomorrow", "পরশু"})) {
            applyOffset(when, now, 2);
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"tomorrow", "কালকে", "কাল ", " kal ", "kal ", "আগামী"})) {
            applyOffset(when, now, 1);
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"today", "আজ", "aj "})) {
            applyOffset(when, now, 0);
        } else {
            int weekday = weekdayOf(normalized);
            if (weekday >= 0) {
                Calendar target = (Calendar) now.clone();
                target.add(Calendar.DAY_OF_YEAR, 1);
                while (target.get(Calendar.DAY_OF_WEEK) != weekday) {
                    target.add(Calendar.DAY_OF_YEAR, 1);
                }
                setDate(when, target);
            }
        }

        // ------------------------------------------------------------ time ---
        int hour = -1;
        int minute = 0;

        int colon = normalized.indexOf(':');
        if (colon > 0) {
            int h = readNumber(normalized.substring(Math.max(0, colon - 3), colon));
            int m = readNumber(normalized.substring(colon + 1, Math.min(
                    normalized.length(), colon + 3)));
            if (h >= 0 && h <= 23 && m >= 0 && m <= 59) {
                hour = h;
                minute = m;
            }
        }
        if (hour < 0) {
            for (String token : normalized.split("[^0-9]+")) {
                if (token.isEmpty()) {
                    continue;
                }
                int value = readNumber(token);
                if (value >= 0 && value <= 23) {
                    hour = value;
                    break;
                }
            }
        }
        if (hour < 0) {
            // No explicit clock time — fall back to a time-of-day word.
            hour = impliedHour(normalized);
        }

        if (hour >= 0) {
            boolean pm = TextMatcher.containsAny(normalized, new String[]{
                    "pm", "রাত", "জোরা", "সন্ধ্যা", "বিকাল", "night", "evening",
                    "afternoon", "post meridiem"
            });
            boolean am = TextMatcher.containsAny(normalized, new String[]{
                    "am", "সকাল", "ভোর", "morning", "dawn"
            });

            if (pm && hour < 12) {
                hour += 12;
            } else if (am && hour == 12) {
                hour = 0;
            } else if (!pm && !am && hour >= 1 && hour <= 7
                    && TextMatcher.containsAny(normalized, new String[]{
                    "রাত", "night", "tonight", "জোরা"})) {
                hour += 12;
            }
            when.timeSet = true;
            when.hour = Math.max(0, Math.min(23, hour));
            when.minute = Math.max(0, Math.min(59, minute));
        }

        return (when.timeSet || when.dateSet) ? when : null;
    }

    private static void applyOffset(When when, Calendar now, int days) {
        Calendar target = (Calendar) now.clone();
        target.add(Calendar.DAY_OF_YEAR, days);
        setDate(when, target);
    }

    private static void setDate(When when, Calendar target) {
        when.dateSet = true;
        when.year = target.get(Calendar.YEAR);
        when.month = target.get(Calendar.MONTH);
        when.day = target.get(Calendar.DAY_OF_MONTH);
        if (!when.timeSet) {
            // A day without a clock time defaults to 9am (calendar alarms).
            when.timeSet = true;
            when.hour = 9;
            when.minute = 0;
        }
    }

    private static final String[] WEEKDAYS = {
            "sunday", "monday", "tuesday", "wednesday", "thursday", "friday",
            "saturday"
    };

    private static final String[] WEEKDAYS_BN = {
            "রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার", "বৃহস্পতিবার",
            "শুক্রবার", "শনিবার"
    };

    /** @return Calendar.DAY_OF_WEEK value, or -1. */
    private static int weekdayOf(String text) {
        for (int i = 0; i < WEEKDAYS.length; i++) {
            if (text.contains(WEEKDAYS[i]) || text.contains(WEEKDAYS_BN[i])) {
                // Calendar.SUNDAY == 1 … SATURDAY == 7
                return i + 1;
            }
        }
        // Short forms: "mon", "tue" … (and Bangla short names)
        String[] shortNames = {"sun", "mon", "tue", "wed", "thu", "fri", "sat"};
        for (int i = 0; i < shortNames.length; i++) {
            if ((" " + text).contains(" " + shortNames[i])) {
                return i + 1;
            }
        }
        return -1;
    }

    /** Fallback hour implied by a time-of-day word (no number given). */
    private static int impliedHour(String text) {
        if (TextMatcher.containsAny(text, new String[]{"ভোর", "dawn"})) {
            return 5;
        }
        if (TextMatcher.containsAny(text, new String[]{"দুপুর", "noon", "midday"})) {
            return 12;
        }
        if (TextMatcher.containsAny(text, new String[]{"বিকাল", "afternoon"})) {
            return 16;
        }
        if (TextMatcher.containsAny(text, new String[]{"সন্ধ্যা", "evening"})) {
            return 18;
        }
        if (TextMatcher.containsAny(text, new String[]{"রাত", "night"})) {
            return 21;
        }
        if (TextMatcher.containsAny(text, new String[]{"সকাল", "morning"})) {
            return 7;
        }
        return -1;
    }

    /** Reads the first integer in {@code s}, or -1. */
    private static int readNumber(String s) {
        if (s == null) {
            return -1;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        if (sb.length() == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(sb.toString());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Formats an epoch millis as "7:00 AM" for a spoken confirmation. */
    public static String describe(long epochMillis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(epochMillis);
        int h = c.get(Calendar.HOUR_OF_DAY);
        String suffix = h < 12 ? "AM" : "PM";
        int h12 = h % 12;
        if (h12 == 0) {
            h12 = 12;
        }
        return String.format(Locale.US, "%d:%02d %s", h12, c.get(Calendar.MINUTE), suffix);
    }
}
