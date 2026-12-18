package com.jarvis.assistant.command.handlers;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.data.repo.ReminderRepository;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.util.TextMatcher;
import com.jarvis.assistant.util.TimeParser;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "remind me to call mom at 7 pm", "10 minute por mone koro",
 * "আজ বিকাল ৫টায় মনে করিয়ে দাও".
 *
 * <p>Runs fully offline — the phrase is parsed on device, a row is written to
 * the local Room table and an {@code AlarmManager} alarm is armed. No API key
 * and no internet are involved.
 *
 * <p>The reply is composed from the parsed time <b>before</b> the database
 * write finishes (handlers must answer synchronously), so the write is fired
 * on the DB executor.
 */
public class ReminderHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "remind", "reminder", "মনে কর", "মনে করাও", "মনে করিয়ে", "খেয়াল রাখ"
    };

    /** "in 10 minutes", "5 hours later", "১০ মিনিট পর". */
    private static final Pattern RELATIVE = Pattern.compile(
            "(?:in|after)\\s+(\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern RELATIVE_BN = Pattern.compile(
            "(\\d{1,3})\\s*(সেকেন্ড|মিনিট|মিনিট|ঘণ্টা)\\s*(পর|পরে)?");

    /** Trailing time phrase so the reminder title stays clean. */
    private static final Pattern TIME_SUFFIX = Pattern.compile(
            "\\s+((at|on|by|for|তে|টায়|টা|সময়ে|সময়)\\s+)?"
                    + "((আজ|কাল|আগামী|tomorrow|today|tonight|kal|জোরা|রাত|ভোর|সকাল|"
                    + "দুপুর|বিকাল|সন্ধ্যা|night|morning|evening|afternoon|noon|tonight)\\s+)?"
                    + "(\\d{1,2}([:.]\\d{1,2})?\\s*(am|pm|টা|টায়)?)\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern LEADING = Pattern.compile(
            "^\\s*(please\\s+)?(remind\\s+me(\\s+to)?|reminder(\\s+to)?|remind)\\s*",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern LEADING_BN = Pattern.compile(
            "^\\s*(দয়া\\s+)?(মনে\\s+করিয়ে\\s+দাও|মনে\\s+করিয়ে|মনে\\s+করাও|"
                    + "মনে\\s+করে\\s+রাখো|মনে\\s+কর)\\s*");

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }

        // Reminders are useless if they can't pop a notification.
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(Manifest.permission.POST_NOTIFICATIONS,
                    "I need permission to show notifications, otherwise your "
                            + "reminders would fire silently in the background.");
        }

        long when = resolveTime(normalized);
        if (when <= 0) {
            return CommandResult.of("When should I remind you? Try "
                    + "\"remind me to call mom at 7 pm\" or "
                    + "\"remind me in 10 minutes\".");
        }

        String title = extractTitle(rawText);
        if (title.isEmpty()) {
            return CommandResult.of("What should I remind you about?");
        }

        // The reply is already known, so the write can happen in the
        // background without making the user wait for it.
        ServiceLocator.get().reminders().create(title, when, "voice", null);

        String description = TimeParser.describe(when);
        return CommandResult.of("I'll remind you to " + title + " at "
                + description + ".");
    }

    // ------------------------------------------------------------- parsing

    /** @return epoch millis for the phrase, or 0 when no time was given. */
    private static long resolveTime(String normalized) {
        long relative = relativeMillis(normalized);
        if (relative > 0) {
            return System.currentTimeMillis() + relative;
        }
        TimeParser.When when = TimeParser.parse(normalized);
        if (when == null || !when.timeSet) {
            return 0L;
        }
        long epoch = when.toEpoch();
        // A date already in the past (e.g. "today 7 am" at 9 am) — nudge it
        // forward a day rather than firing immediately.
        if (epoch <= System.currentTimeMillis()) {
            epoch += 24L * 60L * 60L * 1000L;
        }
        return epoch;
    }

    private static long relativeMillis(String normalized) {
        Matcher m = RELATIVE.matcher(normalized);
        if (m.find()) {
            return unitMillis(m.group(2), Long.parseLong(m.group(1)));
        }
        Matcher bn = RELATIVE_BN.matcher(normalized);
        if (bn.find()) {
            return unitMillis(bn.group(2), Long.parseLong(bn.group(1)));
        }
        return 0L;
    }

    private static long unitMillis(String unit, long amount) {
        String u = unit.toLowerCase(Locale.ROOT);
        if (u.startsWith("sec")) {
            return amount * 1000L;
        }
        if (u.startsWith("hour") || u.startsWith("hr") || u.contains("ঘণ্টা")) {
            return amount * 60L * 60L * 1000L;
        }
        return amount * 60L * 1000L;   // minutes (default)
    }

    /** Removes the "remind me …" prefix and the trailing time from the phrase. */
    private static String extractTitle(String raw) {
        String title = raw == null ? "" : raw.trim();
        title = LEADING.matcher(title).replaceAll("");
        title = LEADING_BN.matcher(title).replaceAll("");
        if (title.toLowerCase(Locale.ROOT).startsWith("to ")) {
            title = title.substring(3);
        }
        title = TIME_SUFFIX.matcher(title).replaceAll("").trim();
        if (title.isEmpty()) {
            return raw == null ? "" : raw.trim();
        }
        return title;
    }
}
