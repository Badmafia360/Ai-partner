package com.jarvis.assistant.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.jarvis.assistant.data.entity.ReminderEntity;

import java.util.Calendar;
import java.util.List;

/**
 * Everything AlarmManager-related: one-shot reminders, the daily briefing
 * alarm and re-scheduling after a reboot.
 *
 * <p>Exact alarms need {@code SCHEDULE_EXACT_ALARM} on Android 12+ and the
 * user can revoke it. We therefore <b>always</b> fall back to the inexact
 * {@link AlarmManager#setAndAllowWhileIdle} when an exact alarm is refused —
 * a slightly late reminder beats no reminder.
 */
public final class AlarmScheduler {

    /** Hour of the automatic daily briefing (device local time). */
    public static final int BRIEFING_HOUR = 8;
    public static final int BRIEFING_MINUTE = 0;

    private static final String ACTION_REMINDER = "com.jarvis.assistant.REMINDER";
    private static final String ACTION_BRIEFING = "com.jarvis.assistant.DAILY_BRIEFING";

    private static final int REQUEST_BRIEFING = 900_000;

    private AlarmScheduler() {
    }

    // ------------------------------------------------------------ reminders

    /** Schedules (or re-schedules) one stored reminder. */
    public static void scheduleReminder(Context context, ReminderEntity reminder) {
        if (reminder == null || reminder.fired != 0) {
            return;
        }
        AlarmManager manager = alarmManager(context);
        if (manager == null) {
            return;
        }
        // A time in the past would fire instantly — skip it; the receiver
        // path handles anything already overdue.
        if (reminder.triggerAt <= System.currentTimeMillis()) {
            return;
        }

        PendingIntent pending = reminderPending(context, reminder);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, reminder.triggerAt, pending);
            } else {
                manager.set(AlarmManager.RTC_WAKEUP, reminder.triggerAt, pending);
            }
        } catch (SecurityException exactNotAllowed) {
            // No exact-alarm grant: fall back to an inexact one.
            try {
                manager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, reminder.triggerAt, pending);
            } catch (Exception ignored) {
                // Give up quietly; the reminder still exists in the list.
            }
        }
    }

    public static void cancelReminder(Context context, long reminderId) {
        AlarmManager manager = alarmManager(context);
        if (manager == null) {
            return;
        }
        manager.cancel(reminderPendingIntent(context, reminderId, "cancel", 0L));
    }

    /** Re-arms every not-yet-fired reminder (boot, app update, time change). */
    public static void rescheduleAll(Context context, List<ReminderEntity> pending) {
        if (pending == null) {
            return;
        }
        for (ReminderEntity reminder : pending) {
            scheduleReminder(context, reminder);
        }
    }

    // ------------------------------------------------------------- briefing

    /** One-shot daily briefing at {@link #BRIEFING_HOUR}:{@link #BRIEFING_MINUTE}. */
    public static void scheduleDailyBriefing(Context context) {
        AlarmManager manager = alarmManager(context);
        if (manager == null) {
            return;
        }
        long next = nextBriefingTime();
        PendingIntent pending = briefingPending(context);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
            } else {
                manager.set(AlarmManager.RTC_WAKEUP, next, pending);
            }
        } catch (SecurityException exactNotAllowed) {
            try {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
            } catch (Exception ignored) {
                // Inexact is fine — the briefing just drifts a little.
            }
        }
    }

    public static void cancelDailyBriefing(Context context) {
        AlarmManager manager = alarmManager(context);
        if (manager == null) {
            return;
        }
        manager.cancel(briefingPending(context));
    }

    /** The next 08:00 in the device's timezone (tomorrow if 08:00 passed). */
    public static long nextBriefingTime() {
        Calendar now = Calendar.getInstance();
        Calendar next = (Calendar) now.clone();
        next.set(Calendar.HOUR_OF_DAY, BRIEFING_HOUR);
        next.set(Calendar.MINUTE, BRIEFING_MINUTE);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) {
            next.add(Calendar.DAY_OF_YEAR, 1);
        }
        return next.getTimeInMillis();
    }

    // ------------------------------------------------------------- plumbing

    private static AlarmManager alarmManager(Context context) {
        return (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
    }

    private static PendingIntent reminderPending(Context context, ReminderEntity reminder) {
        return reminderPendingIntent(context, reminder.id, reminder.title, reminder.triggerAt);
    }

    /**
     * One PendingIntent per reminder id (request code = the row id), so
     * different reminders never overwrite each other's extras.
     */
    private static PendingIntent reminderPendingIntent(Context context,
                                                       long id,
                                                       String title,
                                                       long triggerAt) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .setAction(ACTION_REMINDER)
                .putExtra(ReminderReceiver.EXTRA_ID, id)
                .putExtra(ReminderReceiver.EXTRA_TITLE, title == null ? "" : title)
                .putExtra(ReminderReceiver.EXTRA_TRIGGER_AT, triggerAt);
        return PendingIntent.getBroadcast(context, (int) (id + 100), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent briefingPending(Context context) {
        Intent intent = new Intent(context, BriefingReceiver.class)
                .setAction(ACTION_BRIEFING);
        return PendingIntent.getBroadcast(context, REQUEST_BRIEFING, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
