package com.jarvis.assistant.data.repo;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.dao.ChatDao;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.entity.ChatEntity;

import java.util.List;
import java.util.concurrent.Executor;

/** Local, append-only chat history. */
public class ChatRepository {

    public interface Callback<T> {
        void onResult(T result);
    }

    private final ChatDao dao;
    private final Executor executor;

    public ChatRepository(AppDatabase db, Executor executor) {
        this.dao = db.chatDao();
        this.executor = executor;
    }

    public void save(final String role, final String content) {
        if (content == null || content.trim().isEmpty()) {
            return;
        }
        final ChatEntity entity = new ChatEntity(role, content);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                dao.insert(entity);
            }
        });
    }

    public void recent(final int limit, final Callback<List<ChatEntity>> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                callback.onResult(dao.getRecent(limit));
            }
        });
    }

    public void all(final Callback<List<ChatEntity>> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                callback.onResult(dao.getAll());
            }
        });
    }

    public void search(final String query, final Callback<List<ChatEntity>> callback) {
        final String q = query == null ? "" : query.trim();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                callback.onResult(q.isEmpty() ? dao.getAll() : dao.search(q));
            }
        });
    }

    public void delete(final long id, @Nullable final Runnable after) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                dao.delete(id);
                if (after != null) {
                    after.run();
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
                    after.run();
                }
            }
        });
    }
}
