package com.jarvis.assistant.data.repo;

import androidx.annotation.Nullable;

import com.jarvis.assistant.data.dao.ProfileDao;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.entity.ProfileEntity;
import com.jarvis.assistant.settings.SettingsStore;

import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * Owns the single {@code profile} row (owner name, language, assistant name).
 *
 * <p>Room is the source of truth, but {@link #get()} returns an in-memory
 * cache so prompt building stays synchronous. The cache is primed as soon as
 * the repository is created (a few milliseconds after process start) and is
 * updated immediately on save, so callers never see stale data in practice.
 */
public class ProfileRepository {

    public interface Callback {
        void onSaved();
    }

    private final ProfileDao dao;
    private final Executor executor;

    private volatile ProfileEntity cache = new ProfileEntity();
    private volatile boolean loaded;

    public ProfileRepository(AppDatabase db, Executor executor) {
        this.dao = db.profileDao();
        this.executor = executor;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                ProfileEntity stored = dao.get();
                if (stored != null) {
                    cache = stored;
                }
                loaded = true;
            }
        });
    }

    /** Cached snapshot; safe to read from the main thread. */
    public ProfileEntity get() {
        return cache;
    }

    public boolean isLoaded() {
        return loaded;
    }

    public String getUserName() {
        return safe(cache.userName);
    }

    public String getAssistantName() {
        String n = safe(cache.assistantName);
        return n.isEmpty() ? "Jarvis" : n;
    }

    public String getLanguage() {
        String l = safe(cache.language);
        return l.isEmpty() ? SettingsStore.LANG_MIXED : l;
    }

    /**
     * BCP-47 tag for SpeechRecognizer / TextToSpeech, derived from the
     * language the owner chose in onboarding.
     */
    public String getSpeechLocaleTag() {
        String language = getLanguage();
        if (SettingsStore.LANG_BANGLA.equals(language)) {
            return "bn-BD";
        }
        if (SettingsStore.LANG_ENGLISH.equals(language)) {
            return "en-US";
        }
        return Locale.getDefault().toLanguageTag();
    }

    /** Clears the cached snapshot (used right after a full data wipe). */
    public void reset() {
        cache = new ProfileEntity();
    }

    /** Updates the cache first, then persists (so the UI reflects it at once). */
    public void save(ProfileEntity profile, @Nullable Callback callback) {
        if (profile == null) {
            return;
        }
        cache = profile;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                dao.upsert(profile);
                if (callback != null) {
                    callback.onSaved();
                }
            }
        });
    }

    private static String safe(@Nullable String value) {
        return value == null ? "" : value.trim();
    }
}
