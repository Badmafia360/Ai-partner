package com.jarvis.assistant.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.jarvis.assistant.R;
import com.jarvis.assistant.data.repo.ProfileRepository;
import com.jarvis.assistant.di.ServiceLocator;

/**
 * The 08:00 daily briefing alarm. Posts a tappable notification; the actual
 * content (weather + reminders + calendar) is assembled by
 * {@code BriefingActivity} so it is always fresh when opened.
 *
 * <p>Re-arms itself for tomorrow immediately, so a missed day can't stop the
 * chain.
 */
public class BriefingReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        // Chain first — if this process dies mid-way we still get tomorrow's.
        AlarmScheduler.scheduleDailyBriefing(context);

        ProfileRepository profile = ServiceLocator.get().profile();
        String name = profile.getUserName();
        String who = name.isEmpty()
                ? context.getString(R.string.app_name)
                : name;

        String text = context.getString(R.string.notif_briefing_text, who);
        NotificationHelper.postBriefing(context, text);
    }
}
