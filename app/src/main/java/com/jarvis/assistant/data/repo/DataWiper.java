package com.jarvis.assistant.data.repo;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.localmodel.LocalModelManager;
import com.jarvis.assistant.reminder.AlarmScheduler;
import com.jarvis.assistant.settings.SettingsStore;

import java.util.concurrent.Executor;

/**
 * Implements the privacy promise: one call erases <em>everything</em> Jarvis
 * stores on the device — profile, memories, chats, notes, reminders,
 * notification log and all preferences (including the API key).
 */
public class DataWiper {

    public interface Callback {
        void onDone();
    }

    private final AppDatabase db;
    private final SettingsStore settings;
    private final Executor executor;
    private final android.content.Context appContext;

    public DataWiper(AppDatabase db, SettingsStore settings, Executor executor,
                     android.content.Context appContext) {
        this.db = db;
        this.settings = settings;
        this.executor = executor;
        this.appContext = appContext.getApplicationContext();
    }

    /** Blocking version — only ever called on the executor. */
    public void wipeAllNow() {
        try {
            // Disarm everything first: a notification for erased data would
            // be a nasty surprise.
            AlarmScheduler.cancelDailyBriefing(appContext);
            db.profileDao().clear();
            db.memoryDao().deleteAll();
            db.chatDao().deleteAll();
            db.noteDao().deleteAll();
            for (com.jarvis.assistant.data.entity.ReminderEntity r
                    : db.reminderDao().getAll()) {
                AlarmScheduler.cancelReminder(appContext, r.id);
            }
            db.reminderDao().deleteAll();
            db.notificationLogDao().deleteAll();
            // The downloaded model is user data too — "delete everything"
            // must not leave ~547 MB behind.
            LocalModelManager.deleteAll(appContext);
        } finally {
            settings.wipe();
        }
    }

    public void wipeAll(@Nullable final Callback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                wipeAllNow();
                if (callback != null) {
                    callback.onDone();
                }
            }
        });
    }
}
