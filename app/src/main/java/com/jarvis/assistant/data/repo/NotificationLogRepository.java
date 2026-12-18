package com.jarvis.assistant.data.repo;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.dao.NotificationLogDao;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.entity.NotificationLogEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The opt-in notification log. Rows are written by the
 * {@code NotificationListenerService} and read by the "read my notifications"
 * command — always on device, never synced anywhere.
 *
 * <p>Like {@link MemoryRepository}, it keeps an in-memory mirror: the read
 * command answers from the cache so it can run on the main thread without a
 * Room query (Room forbids those).
 */
public class NotificationLogRepository {

    /** Delivered on the main thread. */
    public interface Callback<T> {
        void onResult(T result);
    }

    /** Keep the log small: only the newest rows are ever useful. */
    private static final int MAX_ROWS = 120;

    private final NotificationLogDao dao;
    private final Executor executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /** Newest-first mirror of the table. */
    private volatile List<NotificationLogEntity> cache = Collections.emptyList();

    public NotificationLogRepository(AppDatabase db, Executor executor) {
        this.dao = db.notificationLogDao();
        this.executor = executor;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                refreshCache();
            }
        });
    }

    private void refreshCache() {
        try {
            List<NotificationLogEntity> all = dao.getRecent(MAX_ROWS);
            cache = all == null ? Collections.emptyList() : all;
        } catch (RuntimeException e) {
            cache = Collections.emptyList();
        }
    }

    /**
     * Insert (listener binder thread) + mirror update, so the next read is
     * instant. Also trims the table occasionally.
     */
    public void insertNow(NotificationLogEntity entry) {
        if (entry == null) {
            return;
        }
        try {
            dao.insert(entry);
        } catch (RuntimeException e) {
            return;
        }

        List<NotificationLogEntity> next = new ArrayList<>(cache.size() + 1);
        next.add(entry);
        for (NotificationLogEntity existing : cache) {
            if (next.size() < MAX_ROWS) {
                next.add(existing);
            }
        }
        cache = next;

        // Cheap trim so the table can't grow forever.
        List<NotificationLogEntity> all = dao.getRecent(MAX_ROWS + 1);
        if (all != null && all.size() > MAX_ROWS) {
            for (int i = MAX_ROWS; i < all.size(); i++) {
                try {
                    dao.delete(all.get(i).id);
                } catch (RuntimeException ignored) {
                    // Best effort only.
                }
            }
        }
    }

    /** Blocking database query (background threads only). */
    public void recent(final int limit, final Callback<List<NotificationLogEntity>> cb) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<NotificationLogEntity> list = dao.getRecent(limit);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(list);
                    }
                });
            }
        });
    }

    /**
     * Newest-first snapshot straight from the cache — safe on the main
     * thread, used by the read-back command.
     */
    public List<NotificationLogEntity> recentNow(int limit) {
        List<NotificationLogEntity> all = cache;
        if (all.size() <= limit) {
            return new ArrayList<>(all);
        }
        return new ArrayList<>(all.subList(0, limit));
    }

    public void deleteAll(@Nullable final Runnable after) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    dao.deleteAll();
                } catch (RuntimeException ignored) {
                    // Best effort.
                }
                cache = Collections.emptyList();
                if (after != null) {
                    mainHandler.post(after);
                }
            }
        });
    }
}
