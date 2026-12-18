package com.jarvis.assistant.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.jarvis.assistant.di.ServiceLocator;

/**
 * Fired by {@link AlarmScheduler} when a reminder's moment arrives: shows the
 * notification and marks the row as fired so it stops appearing as pending.
 */
public class ReminderReceiver extends BroadcastReceiver {

    public static final String EXTRA_ID = "reminder_id";
    public static final String EXTRA_TITLE = "reminder_title";
    public static final String EXTRA_TRIGGER_AT = "reminder_trigger_at";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        long id = intent.getLongExtra(EXTRA_ID, -1L);
        String title = intent.getStringExtra(EXTRA_TITLE);
        if (title == null || title.trim().isEmpty()) {
            title = "Jarvis";
        }

        // Post first: a slow database must never swallow the notification.
        NotificationHelper.postReminder(context, id, title);

        if (id >= 0) {
            ServiceLocator.get().reminders().markFired(id);
        }
    }
}
