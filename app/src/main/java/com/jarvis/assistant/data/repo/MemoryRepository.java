package com.jarvis.assistant.data.repo;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.dao.MemoryDao;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.entity.MemoryEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Long-term memory: what the owner has told Jarvis to remember.
 *
 * <p>{@link #relevantMemories(String)} does the simple, dependency-free
 * retrieval that gets injected into the system prompt — tokenize the current
 * message, rank memories by how many of those words they contain, and hand
 * back the best few. Good enough to feel like recall without pulling in an
 * embedding model or any remote service.
 */
public class MemoryRepository {

    public interface Callback<T> {
        void onResult(T result);
    }

    /** Words that shouldn't decide which memories are "relevant". */
    private static final Set<String> STOP_WORDS;

    static {
        Set<String> stop = new LinkedHashSet<>();
        Collections.addAll(stop,
                "the", "a", "an", "is", "are", "am", "was", "were", "be", "been",
                "do", "does", "did", "i", "you", "he", "she", "it", "we", "they",
                "my", "your", "his", "her", "its", "our", "their", "me", "him",
                "and", "or", "but", "to", "of", "in", "on", "at", "for", "with",
                "this", "that", "what", "when", "where", "how", "why", "who",
                "please", "tell", "what's", "can", "could", "would", "will",
                "amar", "amar", "tumi", "apni", "eta", "keno");
        STOP_WORDS = Collections.unmodifiableSet(stop);
    }

    private static final int MAX_RESULTS = 8;
    private static final int MIN_TOKEN_LENGTH = 3;

    private final MemoryDao dao;
    private final Executor executor;

    /**
     * In-memory mirror of the table. The system prompt is built on the main
     * thread (inside the API call setup), so it must never hit Room there —
     * the cache keeps prompt building allocation-only and instant.
     */
    private volatile List<MemoryEntity> cache = Collections.emptyList();

    public MemoryRepository(AppDatabase db, Executor executor) {
        this.dao = db.memoryDao();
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
            List<MemoryEntity> all = dao.getAll();
            cache = all == null ? Collections.emptyList() : all;
        } catch (Exception e) {
            cache = Collections.emptyList();
        }
    }

    /** Reloads the in-memory mirror (call after a bulk wipe). */
    public void refresh() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                refreshCache();
            }
        });
    }

    // ------------------------------------------------------------------ CRUD

    public void add(String content, String tag, @Nullable Runnable after) {
        if (content == null || content.trim().isEmpty()) {
            return;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                addNow(content, tag);
                if (after != null) {
                    after.run();
                }
            }
        });
    }

    /**
     * Blocking insert that also refreshes the prompt cache.
     * <b>Background threads only</b> (used by the AI tool loop).
     */
    public MemoryEntity addNow(String content, String tag) {
        MemoryEntity entity = new MemoryEntity(
                content == null ? "" : content.trim(), tag);
        if (entity.content.isEmpty()) {
            return entity;
        }
        dao.insert(entity);
        refreshCache();
        return entity;
    }

    public void listAll(final Callback<List<MemoryEntity>> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                callback.onResult(dao.getAll());
            }
        });
    }

    public void search(final String query, final Callback<List<MemoryEntity>> callback) {
        final String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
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
                refreshCache();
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
                refreshCache();
                if (after != null) {
                    after.run();
                }
            }
        });
    }

    /** Snapshot of everything remembered, on the executor thread. */
    public List<MemoryEntity> allNow() {
        return new ArrayList<>(cache);
    }

    // -------------------------------------------------------------- retrieval

    /**
     * The memories most likely to matter for {@code userText}, for the system
     * prompt. Runs synchronously on whatever thread calls it — callers use the
     * executors, not the main thread.
     */
    public List<String> relevantMemories(String userText) {
        List<MemoryEntity> all = cache;
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> tokens = tokenize(userText);
        if (tokens.isEmpty()) {
            // No usable keywords → share nothing rather than noise.
            return Collections.emptyList();
        }

        List<Scored> scored = new ArrayList<>(all.size());
        for (MemoryEntity m : all) {
            String haystack = m.contentLower == null
                    ? (m.content == null ? "" : m.content.toLowerCase(Locale.ROOT))
                    : m.contentLower;
            int hits = 0;
            for (String t : tokens) {
                if (haystack.contains(t)) {
                    hits++;
                }
            }
            if (hits > 0) {
                scored.add(new Scored(m.content, hits));
            }
        }
        if (scored.isEmpty()) {
            return Collections.emptyList();
        }

        Collections.sort(scored, (a, b) -> Integer.compare(b.hits, a.hits));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_RESULTS, scored.size()); i++) {
            out.add(scored.get(i).text);
        }
        return out;
    }

    /** Splits text into lowercase word tokens, dropping stop words. */
    static List<String> tokenize(String text) {
        if (text == null) {
            return Collections.emptyList();
        }
        String[] parts = text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        List<String> out = new ArrayList<>(parts.length);
        for (String raw : parts) {
            String word = raw.trim();
            if (word.length() < MIN_TOKEN_LENGTH) {
                continue;
            }
            if (STOP_WORDS.contains(word)) {
                continue;
            }
            out.add(word);
        }
        return out;
    }

    private static final class Scored {
        final String text;
        final int hits;

        Scored(String text, int hits) {
            this.text = text;
            this.hits = hits;
        }
    }
}
