package com.jarvis.assistant.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.jarvis.assistant.di.ServiceLocator;

/**
 * Reminders live in {@code AlarmManager}, which forgets everything when the
 * phone reboots (or when the app is updated). This receiver re-arms every
 * pending reminder and the daily briefing after any of those events.
 *
 * <p>Note: alarms do <b>not</b> survive a force-stop of the app — that is an
 * Android rule, listed in the README's limitations section.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        // Reminders: read the pending rows and re-arm each one.
        ServiceLocator.get().reminders().pending(list ->
                AlarmScheduler.rescheduleAll(context, list));

        // Daily briefing: same idea, single alarm.
        AlarmScheduler.scheduleDailyBriefing(context);
    }
}
