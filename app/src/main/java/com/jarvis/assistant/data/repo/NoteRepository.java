package com.jarvis.assistant.data.repo;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.dao.NoteDao;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.entity.NoteEntity;

import java.util.List;
import java.util.concurrent.Executor;

/** Notes and to-dos captured by voice or by the AI's {@code create_note} tool. */
public class NoteRepository {

    /** Delivered on the main thread. */
    public interface Callback<T> {
        void onResult(T result);
    }

    private final NoteDao dao;
    private final Executor executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public NoteRepository(AppDatabase db, Executor executor) {
        this.dao = db.noteDao();
        this.executor = executor;
    }

    /** Async insert (UI path). */
    public void add(final String title, final String body, final String kind,
                    @Nullable final Callback<NoteEntity> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final NoteEntity created = insertNow(title, body, kind);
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

    /** Blocking insert (AI tool loop / offline command handlers). */
    public NoteEntity insertNow(String title, String body, String kind) {
        NoteEntity entity = new NoteEntity(title, body, kind);
        entity.id = dao.insert(entity);
        return entity;
    }

    public void all(final Callback<List<NoteEntity>> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<NoteEntity> list = dao.getAll();
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(list);
                    }
                });
            }
        });
    }

    /** Blocking snapshot for the briefing (background threads only). */
    public List<NoteEntity> openTodosNow() {
        return dao.getOpenTodos();
    }

    public void setDone(final long id, final boolean done, @Nullable final Runnable after) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                dao.setDone(id, done ? 1 : 0);
                if (after != null) {
                    mainHandler.post(after);
                }
            }
        });
    }

    public void delete(final long id, @Nullable final Runnable after) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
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
                dao.deleteAll();
                if (after != null) {
                    mainHandler.post(after);
                }
            }
        });
    }
}
