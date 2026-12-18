package com.jarvis.assistant.reminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.R;
import com.jarvis.assistant.ui.briefing.BriefingActivity;
import com.jarvis.assistant.ui.chat.MainActivity;

/**
 * The two notification channels Jarvis posts to:
 * <ul>
 *   <li>{@code reminders} — fired by {@link ReminderReceiver}</li>
 *   <li>{@code briefing} — the daily "here's your day" summary</li>
 * </ul>
 *
 * <p>Channels are created once (idempotent) before every post, because
 * {@code notify()} silently does nothing on a missing channel.
 */
public final class NotificationHelper {

    public static final String CHANNEL_REMINDERS = "reminders";
    public static final String CHANNEL_BRIEFING = "briefing";

    private NotificationHelper() {
    }

    /** Creates both channels if they don't exist yet (API 26+). */
    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }

        NotificationChannel reminders = new NotificationChannel(CHANNEL_REMINDERS,
                context.getString(R.string.channel_reminders),
                NotificationManager.IMPORTANCE_HIGH);
        reminders.setDescription(context.getString(R.string.channel_reminders_desc));
        reminders.enableVibration(true);

        NotificationChannel briefing = new NotificationChannel(CHANNEL_BRIEFING,
                context.getString(R.string.channel_briefing),
                NotificationManager.IMPORTANCE_DEFAULT);
        briefing.setDescription(context.getString(R.string.channel_briefing_desc));

        manager.createNotificationChannel(reminders);
        manager.createNotificationChannel(briefing);
    }

    /**
     * @return false when the user has notifications turned off for this app
     *         (Android 13+ also needs the runtime {@code POST_NOTIFICATIONS}
     *         grant — callers check that separately and explain it nicely)
     */
    public static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(context,
                android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    /** A reminder that has just fired. */
    public static void postReminder(Context context, long id, String title) {
        if (!canPost(context)) {
            return;
        }
        ensureChannels(context);

        Intent open = new Intent(context, MainActivity.class)
                .putExtra("highlight_reminder", id);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, (int) id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.notif_reminder_title))
                .setContentText(title)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(title))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build();

        post(context, (int) id + 1000, notification);
    }

    /** The morning (or custom-time) briefing summary. */
    public static void postBriefing(Context context, String text) {
        if (!canPost(context)) {
            return;
        }
        ensureChannels(context);

        Intent open = new Intent(context, BriefingActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, 2000, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(context, CHANNEL_BRIEFING)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.notif_briefing_title))
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build();

        post(context, 2000, notification);
    }

    private static void post(Context context, int id, Notification notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification);
        } catch (SecurityException ignored) {
            // Notifications were revoked between the check and the post.
        }
    }
}
