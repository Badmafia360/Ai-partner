package com.jarvis.assistant.service;

import android.app.Notification;
import android.content.pm.PackageManager.NameNotFoundException;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.jarvis.assistant.data.entity.NotificationLogEntity;
import com.jarvis.assistant.di.ServiceLocator;

/**
 * Reads the phone's notifications — but only because the owner turned this
 * on explicitly in the Permissions screen (Android shows its own
 * "Allow notification access?" confirmation for it).
 *
 * <p>Every posted notification is copied into the local Room log so the
 * "read my notifications" command can read it back. The log is capped and
 * wiped by "delete all data". Nothing is uploaded anywhere on its own; the
 * content is only sent to the Claude API when the owner asks a question
 * about it.
 */
public class JarvisNotificationListenerService extends NotificationListenerService {

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) {
            return;
        }
        // Ourselves: never log our own reminder/briefing notifications.
        if (getPackageName().equals(sbn.getPackageName())) {
            return;
        }

        CharSequence title = null;
        CharSequence text = null;
        Bundle extras = sbn.getNotification().extras;
        if (extras != null) {
            title = extras.getCharSequence(Notification.EXTRA_TITLE);
            text = extras.getCharSequence(Notification.EXTRA_TEXT);
        }
        if (title == null && text == null) {
            return;   // silent/ongoing progress notifications add no value
        }

        NotificationLogEntity entry = new NotificationLogEntity(
                sbn.getPackageName(),
                appName(sbn.getPackageName()),
                title == null ? "" : title.toString(),
                text == null ? "" : text.toString(),
                sbn.getPostTime());

        // The listener runs on its own binder thread — safe for Room.
        try {
            ServiceLocator.get().notificationLog().insertNow(entry);
        } catch (RuntimeException ignored) {
            // Database unavailable (e.g. mid-wipe) — drop the entry.
        }
    }

    private String appName(String packageName) {
        try {
            return String.valueOf(getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(packageName, 0)));
        } catch (NameNotFoundException | RuntimeException e) {
            return packageName;
        }
    }
}
