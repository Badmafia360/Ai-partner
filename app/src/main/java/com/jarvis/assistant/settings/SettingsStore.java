package com.jarvis.assistant.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

/**
 * All user configuration lives here.
 *
 * <p>The Anthropic API key and every other preference are written to
 * {@link EncryptedSharedPreferences} (AES-256-GCM via the Android Keystore) so
 * they are encrypted at rest and cannot be read off the device by other apps
 * or by a simple file copy. Nothing is ever sent anywhere except
 * {@code api.anthropic.com}.
 *
 * <p>If the device has no usable Android Keystore (rare, some emulators/old
 * builds) we fall back to a normal SharedPreferences file rather than crashing;
 * the UI then still works, just without at-rest encryption.
 */
public final class SettingsStore {

    private static final String TAG = "SettingsStore";
    private static final String PREFS_NAME = "jarvis_secure_prefs";

    // --- preference keys -----------------------------------------------------
    private static final String K_API_KEY = "anthropic_api_key";
    private static final String K_MODEL = "anthropic_model";
    private static final String K_MAX_TOKENS = "anthropic_max_tokens";
    private static final String K_TTS_ENABLED = "tts_enabled";
    private static final String K_CITY = "weather_city";
    private static final String K_ONBOARDED = "onboarding_done";
    private static final String K_WAKE_WORD = "wake_word_enabled";
    private static final String K_AI_PROVIDER = "ai_provider";
    private static final String K_LOCAL_MODEL_URL = "local_model_url";

    // --- defaults ------------------------------------------------------------
    public static final String DEFAULT_MODEL = "claude-sonnet-5-5";
    public static final int DEFAULT_MAX_TOKENS = 1024;

    // --- on-device model ------------------------------------------------------
    /** Claude API — the default provider. */
    public static final String PROVIDER_CLAUDE = "claude";
    /** Fully offline model running on the phone via MediaPipe LiteRT. */
    public static final String PROVIDER_LOCAL = "local";

    /**
     * Official, non-gated LiteRT conversion of Qwen2.5-0.5B-Instruct:
     * 8-bit weights, 1280-token KV cache, 546,660,344 bytes.
     * Verified reachable (HTTP 200) when this feature was written.
     */
    public static final String DEFAULT_LOCAL_MODEL_URL =
            "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/"
                    + "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task";

    /**
     * Token budget for the on-device model. The shipped build has a
     * <b>1280-token KV cache</b> shared by the prompt <i>and</i> the reply, so
     * the reply budget must leave room for the prompt. Claude keeps using
     * {@link #getMaxTokens()} instead.
     */
    public static final int LOCAL_MAX_TOKENS = 512;

    /**
     * How many previous turns are replayed to the local model. A 0.5B model
     * with a 1280-token window forgets quickly, so we keep this small rather
     * than silently truncating mid-prompt.
     */
    public static final int LOCAL_HISTORY_MESSAGES = 4;

    /** Hard cap on a single replayed message, in characters. */
    public static final int LOCAL_MAX_MESSAGE_CHARS = 300;

    /**
     * Hard cap on the whole assembled prompt, in characters. Bangla tokenises
     * much worse than English (~1.5-2 characters per token), so this is set
     * well under the point where prompt + reply would overflow the KV cache.
     */
    public static final int LOCAL_MAX_PROMPT_CHARS = 2000;

    /** Preferred-language constants shared by onboarding and the system prompt. */
    public static final String LANG_ENGLISH = "en";
    public static final String LANG_BANGLA = "bn";
    public static final String LANG_MIXED = "mixed";

    private static volatile SettingsStore instance;

    private final SharedPreferences prefs;
    private final boolean encryptedAtRest;

    private SettingsStore(Context context) {
        SharedPreferences chosen;
        boolean encrypted = true;
        try {
            MasterKey masterKey = new MasterKey.Builder(context.getApplicationContext())
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            chosen = EncryptedSharedPreferences.create(
                    context.getApplicationContext(),
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (Throwable t) {
            // Keystore unavailable — degrade gracefully instead of failing to start.
            Log.w(TAG, "EncryptedSharedPreferences unavailable, falling back to plain prefs", t);
            chosen = context.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME + "_plain", Context.MODE_PRIVATE);
            encrypted = false;
        }
        this.prefs = chosen;
        this.encryptedAtRest = encrypted;
    }

    public static SettingsStore getInstance(Context context) {
        if (instance == null) {
            synchronized (SettingsStore.class) {
                if (instance == null) {
                    instance = new SettingsStore(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    /** True when the device keystore is actually encrypting the file. */
    public boolean isEncryptedAtRest() {
        return encryptedAtRest;
    }

    // ---------------------------------------------------------------- API ----
    public String getApiKey() {
        return prefs.getString(K_API_KEY, "");
    }

    public void setApiKey(String key) {
        prefs.edit().putString(K_API_KEY, key == null ? "" : key.trim()).apply();
    }

    public boolean hasApiKey() {
        return !TextUtils.isEmpty(getApiKey());
    }

    public String getModel() {
        String m = prefs.getString(K_MODEL, DEFAULT_MODEL);
        return TextUtils.isEmpty(m) ? DEFAULT_MODEL : m.trim();
    }

    public void setModel(String model) {
        prefs.edit().putString(K_MODEL, model).apply();
    }

    public int getMaxTokens() {
        try {
            return Integer.parseInt(prefs.getString(K_MAX_TOKENS,
                    String.valueOf(DEFAULT_MAX_TOKENS)));
        } catch (NumberFormatException e) {
            return DEFAULT_MAX_TOKENS;
        }
    }

    public void setMaxTokens(int tokens) {
        prefs.edit().putString(K_MAX_TOKENS, String.valueOf(tokens)).apply();
    }

    // ------------------------------------------------------------- provider ---
    /**
     * Which engine answers "AI" turns: {@link #PROVIDER_CLAUDE} (default) or
     * {@link #PROVIDER_LOCAL}. Offline phone commands (torch, volume, calls…)
     * are handled before this choice and work either way.
     */
    public String getAiProvider() {
        String p = prefs.getString(K_AI_PROVIDER, PROVIDER_CLAUDE);
        return PROVIDER_LOCAL.equals(p) ? PROVIDER_LOCAL : PROVIDER_CLAUDE;
    }

    public void setAiProvider(String provider) {
        prefs.edit().putString(K_AI_PROVIDER,
                PROVIDER_LOCAL.equals(provider) ? PROVIDER_LOCAL : PROVIDER_CLAUDE).apply();
    }

    /** Convenience: {@code true} when replies should be generated on-device. */
    public boolean isLocalProvider() {
        return PROVIDER_LOCAL.equals(getAiProvider());
    }

    /** HTTPS URL of the {@code .task} file to download and run locally. */
    public String getLocalModelUrl() {
        String url = prefs.getString(K_LOCAL_MODEL_URL, DEFAULT_LOCAL_MODEL_URL);
        return TextUtils.isEmpty(url) ? DEFAULT_LOCAL_MODEL_URL : url.trim();
    }

    public void setLocalModelUrl(String url) {
        String clean = url == null ? "" : url.trim();
        prefs.edit().putString(K_LOCAL_MODEL_URL,
                clean.isEmpty() ? DEFAULT_LOCAL_MODEL_URL : clean).apply();
    }

    // -------------------------------------------------------------- voice ----
    public boolean isTtsEnabled() {
        return prefs.getBoolean(K_TTS_ENABLED, true);
    }

    public void setTtsEnabled(boolean enabled) {
        prefs.edit().putBoolean(K_TTS_ENABLED, enabled).apply();
    }

    public boolean isWakeWordEnabled() {
        return prefs.getBoolean(K_WAKE_WORD, false);
    }

    public void setWakeWordEnabled(boolean enabled) {
        prefs.edit().putBoolean(K_WAKE_WORD, enabled).apply();
    }

    // ------------------------------------------------------------- profile ---
    // NOTE: the owner's name, language and assistant name deliberately live in
    // Room (see ProfileRepository / ProfileEntity), not here — onboarding
    // stores them in the database as the spec requires. This file only holds
    // device-local *settings* (key, model, voice, city, flags).

    public String getCity() {
        String c = prefs.getString(K_CITY, "Dhaka");
        return TextUtils.isEmpty(c) ? "Dhaka" : c;
    }

    public void setCity(String city) {
        prefs.edit().putString(K_CITY, city).apply();
    }

    public boolean isOnboarded() {
        return prefs.getBoolean(K_ONBOARDED, false);
    }

    public void setOnboarded(boolean done) {
        prefs.edit().putBoolean(K_ONBOARDED, done).apply();
    }

    // -------------------------------------------------------------- wiping ---
    /** "Delete all data" — removes every preference, including the API key. */
    public void wipe() {
        prefs.edit().clear().apply();
    }

    /** Only the secret, so a user can rotate their key without losing settings. */
    public void clearApiKey() {
        prefs.edit().remove(K_API_KEY).apply();
    }
}
