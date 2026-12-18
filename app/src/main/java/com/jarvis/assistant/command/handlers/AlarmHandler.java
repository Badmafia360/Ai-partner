package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.Intent;
import android.provider.AlarmClock;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;
import com.jarvis.assistant.util.TimeParser;

/**
 * Hands alarm/timer phrasing to the system clock app:
 * "set alarm for 7 am", "start a 10 minute timer", "আলার্ম দাও ৭টায়".
 *
 * <p>This is the <em>clock app's</em> alarm. Jarvis' own speakable reminders
 * are a separate thing (AlarmManager + notification) — see phase 4.
 */
public class AlarmHandler implements CommandHandler {

    private static final String[] ALARM = {
            "alarm", "wake me", "আলার্ম", "জাগাবে", "জাগিয়ে"
    };

    private static final String[] TIMER = {
            "timer", "টাইমার", "stopwatch"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        boolean isTimer = TextMatcher.containsAny(normalized, TIMER);
        boolean isAlarm = TextMatcher.containsAny(normalized, ALARM);
        if (!isTimer && !isAlarm) {
            return null;
        }

        // "open alarm" / "show timer" just opens the clock app.
        if (TextMatcher.containsAny(normalized, new String[]{"open", "show", "খুল", "দেখ"})) {
            Intent intent = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return launch(context, intent, "Clock");
        }

        TimeParser.When when = TimeParser.parse(normalized);

        if (isTimer) {
            int amount = TextMatcher.extractNumber(normalized, -1);
            if (amount <= 0) {
                return CommandResult.of("Tell me how long — like \"start a 10 minute timer\".");
            }
            long seconds;
            if (TextMatcher.containsAny(normalized, new String[]{"hour", "ঘণ্টা"})) {
                seconds = amount * 3600L;
            } else if (TextMatcher.containsAny(normalized, new String[]{"second", "সেকেন্ড"})) {
                seconds = amount;
            } else {
                seconds = amount * 60L;   // default: minutes
            }
            Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis timer")
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            return launch(context, intent, "timer");
        }

        if (when == null || !when.timeSet) {
            return CommandResult.of("What time should I set the alarm for? "
                    + "Try \"set alarm for 7 am\".");
        }

        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
                .putExtra(AlarmClock.EXTRA_HOUR, when.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, when.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);

        // The clock app stores alarms as daily repeats, so the confirmation
        // says "daily" instead of promising a one-off date it can't honour.
        String reply = "Alarm set for " + TimeParser.describe(when.toEpoch())
                + " (daily, in your clock app).";
        return launch(context, intent, reply);
    }

    private static CommandResult launch(Context context, Intent intent, String reply) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return CommandResult.of(reply);
        } catch (Exception e) {
            return CommandResult.of("I couldn't open the clock app on this phone.");
        }
    }
}
