package com.jarvis.assistant.data.repo;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.dao.ReminderDao;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.entity.ReminderEntity;
import com.jarvis.assistant.reminder.AlarmScheduler;

import java.util.List;
import java.util.concurrent.Executor;

/**
 * Reminders: Room row + AlarmManager alarm, kept in step.
 *
 * <p>Two flavours of every call — the <b>async</b> ones (for the UI, results
 * posted to the main thread) and the <b>sync</b> {@code …Now} ones (for the
 * AI tool loop, which already runs on a background thread and needs the
 * answer immediately).
 */
public class ReminderRepository {

    /** Delivered on the main thread. */
    public interface Callback<T> {
        void onResult(T result);
    }

    private final ReminderDao dao;
    private final Executor executor;
    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public ReminderRepository(AppDatabase db, Executor executor, Context appContext) {
        this.dao = db.reminderDao();
        this.executor = executor;
        this.appContext = appContext.getApplicationContext();
    }

    // ------------------------------------------------------------ async (UI)

    public void create(final String title, final long triggerAt, final String tag,
                       @Nullable final Callback<ReminderEntity> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                ReminderEntity created = createNow(title, triggerAt, tag);
                if (callback != null) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(created);
                        }
                    });
                }
            }
        });
    }

    /** Every reminder whose time has not passed yet. */
    public void pending(final Callback<List<ReminderEntity>> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<ReminderEntity> list = dao.getPending(System.currentTimeMillis());
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(list);
                    }
                });
            }
        });
    }

    /** The next {@code limit} upcoming reminders (used by the briefing). */
    public void upcoming(final int limit, final Callback<List<ReminderEntity>> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<ReminderEntity> list = dao.getUpcoming(limit);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(list);
                    }
                });
            }
        });
    }

    public void delete(final long id, @Nullable final Runnable after) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                AlarmScheduler.cancelReminder(appContext, id);
                dao.delete(id);
                if (after != null) {
                    mainHandler.post(after);
                }
            }
        });
    }

    public void deleteAll(@Nullable final Runnable after) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                for (ReminderEntity r : dao.getAll()) {
                    AlarmScheduler.cancelReminder(appContext, r.id);
                }
                dao.deleteAll();
                if (after != null) {
                    mainHandler.post(after);
                }
            }
        });
    }

    // ------------------------------------------------------- sync (AI tools)

    /**
     * Blocking insert + schedule. <b>Must not</b> be called on the main
     * thread — the tool loop and the executors are both background threads.
     */
    public ReminderEntity createNow(String title, long triggerAt, String tag) {
        ReminderEntity entity = new ReminderEntity(title, triggerAt, tag);
        long id = dao.insert(entity);
        entity.id = id;
        AlarmScheduler.scheduleReminder(appContext, entity);
        return entity;
    }

    public void markFired(final long id) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                dao.markFired(id);
            }
        });
    }

    /** Blocking snapshot for the daily briefing (background threads only). */
    public List<ReminderEntity> upcomingNow(int limit) {
        return dao.getUpcoming(limit);
    }
}
