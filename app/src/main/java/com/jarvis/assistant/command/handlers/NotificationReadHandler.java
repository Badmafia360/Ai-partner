package com.jarvis.assistant.command.handlers;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationManagerCompat;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.data.entity.NotificationLogEntity;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.util.TextMatcher;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * "read my notifications", "any new notifications?", "কোন কোন নোটিফিকেশন
 * এসেছে".
 *
 * <p>Reads the local log kept by the opt-in NotificationListenerService.
 * When the listener isn't enabled yet we open the system page that turns it
 * on — Android's own confirmation dialog is the consent, we never bypass it.
 */
public class NotificationReadHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "read my notifications", "read notifications", "my notifications",
            "new notifications", "any notifications", "latest notifications",
            "notification check", "নোটিফিকেশন", "নোটিফিকেশন পড়ে"
    };

    /** Only mention notifications from the last 12 hours. */
    private static final long FRESH_MS = 12L * 60L * 60L * 1000L;
    private static final int MAX_LINES = 5;

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }

        if (!isEnabled(context)) {
            try {
                android.content.Intent intent = new android.content.Intent(
                        android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            } catch (Exception ignored) {
                // Text-only explanation below.
            }
            return CommandResult.of("I need notification access to read them. "
                    + "I've opened the page — allow \"Jarvis\", then ask me again.");
        }

        List<NotificationLogEntity> recent =
                ServiceLocator.get().notificationLog().recentNow(30);
        if (recent == null || recent.isEmpty()) {
            return CommandResult.of("There's nothing in your notifications.");
        }

        long cutoff = System.currentTimeMillis() - FRESH_MS;
        SimpleDateFormat time = new SimpleDateFormat("h:mm a", Locale.US);
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (NotificationLogEntity entry : recent) {
            if (entry.postTime < cutoff || shown >= MAX_LINES) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(time.format(new Date(entry.postTime)))
              .append(' ').append(entry.appName).append(": ")
              .append(entry.title);
            if (!entry.text.isEmpty()) {
                sb.append(" — ").append(entry.text);
            }
            shown++;
        }

        if (shown == 0) {
            return CommandResult.of("No new notifications in the last 12 hours.");
        }
        return CommandResult.of("Your recent notifications:\n" + sb);
    }

    /** True when the owner has granted notification-listener access. */
    public static boolean isEnabled(Context context) {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.getPackageName());
    }
}
