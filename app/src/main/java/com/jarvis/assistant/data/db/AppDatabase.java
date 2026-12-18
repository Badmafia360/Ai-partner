package com.jarvis.assistant.data.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Ignore;
import androidx.room.Room;
import androidx.room.RoomDatabase;

import com.jarvis.assistant.data.dao.ChatDao;
import com.jarvis.assistant.data.dao.MemoryDao;
import com.jarvis.assistant.data.dao.NoteDao;
import com.jarvis.assistant.data.dao.NotificationLogDao;
import com.jarvis.assistant.data.dao.ProfileDao;
import com.jarvis.assistant.data.dao.ReminderDao;
import com.jarvis.assistant.data.entity.ChatEntity;
import com.jarvis.assistant.data.entity.MemoryEntity;
import com.jarvis.assistant.data.entity.NoteEntity;
import com.jarvis.assistant.data.entity.NotificationLogEntity;
import com.jarvis.assistant.data.entity.ProfileEntity;
import com.jarvis.assistant.data.entity.ReminderEntity;

/**
 * The single local database. Everything Jarvis knows lives here — nothing is
 * ever sent to a backend of ours, and there is no cloud sync of any kind.
 *
 * <p>Built with javac's {@code annotationProcessor} (not KAPT/KSP), because
 * those would require the Kotlin Gradle plugin.
 */
@Database(
        entities = {
                ProfileEntity.class,
                MemoryEntity.class,
                ChatEntity.class,
                NoteEntity.class,
                ReminderEntity.class,
                NotificationLogEntity.class
        },
        version = 1,
        exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {

    private static final String NAME = "jarvis.db";
    private static volatile AppDatabase instance;

    public abstract ProfileDao profileDao();

    public abstract MemoryDao memoryDao();

    public abstract ChatDao chatDao();

    public abstract NoteDao noteDao();

    public abstract ReminderDao reminderDao();

    public abstract NotificationLogDao notificationLogDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    NAME)
                            // Every write already happens on a background
                            // executor, so main-thread queries stay off.
                            .fallbackToDestructiveMigration()
                            .build();
                }
            }
        }
        return instance;
    }

    /** Closes the singleton (used by "delete all data" and by tests). */
    public static void shutdown() {
        synchronized (AppDatabase.class) {
            if (instance != null) {
                instance.close();
                instance = null;
            }
        }
    }
}
