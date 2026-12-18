package com.jarvis.assistant.voice;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import com.jarvis.assistant.data.repo.MemoryRepository;
import com.jarvis.assistant.data.repo.ProfileRepository;
import com.jarvis.assistant.settings.SettingsStore;

import java.util.Locale;

/**
 * Speaks every assistant reply aloud.
 *
 * <p>Bangla ({@code bn-BD}) voices are missing on many stock devices, so we
 * probe the locale at init time and degrade instead of crashing:
 * <ol>
 *   <li>requested locale (bn-BD / en-US / device default)</li>
 *   <li>English (or the device locale) as a fallback</li>
 *   <li>if nothing is available, {@link #isVoiceAvailable()} stays false and
 *       the UI shows text only (never a silent failure)</li>
 * </ol>
 *
 * <p>It also tracks whether anything is currently being said, so the chat
 * screen can show a <b>stop</b> button while Jarvis is talking. The
 * {@link UtteranceProgressListener} arrives on a binder thread, so every
 * state change is funnelled through {@link #publishSpeaking(boolean)} onto
 * the main thread before the UI hears about it.
 */
public class TtsManager {

    private static final String TAG = "TtsManager";
    private static final String UTTERANCE_ID = "jarvis-reply";

    /**
     * How long to wait before trusting the engine's own opinion again after
     * asking it to speak. Some engines take a beat to flip
     * {@link TextToSpeech#isSpeaking()}, so a check immediately after
     * {@link #speak(String)} can read {@code false} for a reply that is in
     * fact about to start — this delay only ever re-confirms, never invents.
     */
    private static final long SPEAK_CONFIRM_MS = 1500L;

    public interface Callback {
        /** Called once when the engine decides whether it can speak. */
        void onVoiceAvailability(boolean available, boolean usedFallback);

        /**
         * Called on the main thread whenever speech starts or stops. Lets the
         * chat screen reveal its "stop speaking" button.
         */
        void onSpeakingChanged(boolean speaking);
    }

    private final SettingsStore settings;
    private final ProfileRepository profile;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean engineReady;
    private boolean voiceAvailable;
    private boolean usedFallback;
    private Callback callback;

    /** {@code true} while a reply is being read aloud. Main thread only. */
    private boolean speaking;

    public TtsManager(Context context, SettingsStore settings, ProfileRepository profile) {
        this.settings = settings;
        this.profile = profile;
        final Context app = context.getApplicationContext();
        tts = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                engineReady = (status == TextToSpeech.SUCCESS);
                if (engineReady) {
                    configureVoice();
                } else {
                    voiceAvailable = false;
                }
                notifyCallback();
            }
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
                // The engine is actually talking now — the ground truth.
                publishSpeaking(true);
            }

            @Override
            public void onDone(String utteranceId) {
                // Re-read rather than assume: a queued follow-up (e.g. an
                // error sentence queued behind the reply) may still be going.
                publishSpeaking(engineReady && tts != null && tts.isSpeaking());
            }

            @Override
            public void onError(String utteranceId) {
                Log.w(TAG, "TTS utterance failed: " + utteranceId);
                publishSpeaking(engineReady && tts != null && tts.isSpeaking());
            }

            @Override
            public void onError(String utteranceId, int errorCode) {
                Log.w(TAG, "TTS utterance failed: " + utteranceId
                        + " code=" + errorCode);
                publishSpeaking(engineReady && tts != null && tts.isSpeaking());
            }
        });
    }

    public void setCallback(Callback cb) {
        this.callback = cb;
        if (engineReady) {
            notifyCallback();
        }
        // A screen attaching mid-reply (rotation, returning from Settings)
        // must learn the current state, not wait for the next change.
        if (cb != null && speaking) {
            cb.onSpeakingChanged(true);
        }
    }

    /** Pick the requested locale, falling back to something that exists. */
    private void configureVoice() {
        Locale wanted = localeFor(profile.getSpeechLocaleTag());
        usedFallback = false;
        voiceAvailable = false;

        if (!settings.isTtsEnabled()) {
            return;
        }

        int result = tts.setLanguage(wanted);
        if (result != TextToSpeech.LANG_MISSING_DATA
                && result != TextToSpeech.LANG_NOT_SUPPORTED
                && result >= 0) {
            voiceAvailable = true;
            return;
        }

        // Bangla voice not installed → try English, then the device locale.
        usedFallback = true;
        int en = tts.setLanguage(Locale.ENGLISH);
        if (en != TextToSpeech.LANG_MISSING_DATA
                && en != TextToSpeech.LANG_NOT_SUPPORTED
                && en >= 0) {
            voiceAvailable = true;
            return;
        }
        int dev = tts.setLanguage(Locale.getDefault());
        voiceAvailable = dev >= 0
                && dev != TextToSpeech.LANG_MISSING_DATA
                && dev != TextToSpeech.LANG_NOT_SUPPORTED;
    }

    private static Locale localeFor(String tag) {
        if (tag == null || tag.length() < 2) {
            return Locale.getDefault();
        }
        // "bn-BD" -> language bn, country BD (Locale.forLanguageTag needs API 21+)
        String[] parts = tag.split("[-_]");
        if (parts.length == 1) {
            return new Locale(parts[0]);
        }
        if (parts.length >= 2) {
            return new Locale(parts[0], parts[1]);
        }
        return Locale.getDefault();
    }

    /** Re-reads settings after the user flips "Speak replies aloud". */
    public void refresh() {
        if (engineReady) {
            configureVoice();
            notifyCallback();
            // Turning speech off mid-sentence should silence it immediately.
            if (!settings.isTtsEnabled()) {
                stop();
            }
        }
    }

    public boolean isVoiceAvailable() {
        return voiceAvailable;
    }

    public boolean usedFallback() {
        return usedFallback;
    }

    /**
     * {@code true} while a reply is being read aloud. Read from the UI to
     * decide whether the stop button should be on screen.
     */
    public boolean isSpeaking() {
        return speaking;
    }

    /**
     * Stops any current speech (used before listening, to avoid feedback,
     * and by the chat screen's stop button).
     */
    public void stop() {
        if (engineReady && tts != null) {
            tts.stop();
        }
        // `tts.stop()` cancels the utterance, but the listener callback for it
        // may still be in flight on a binder thread — clearing here means the
        // button disappears immediately instead of a beat later.
        publishSpeaking(false);
    }

    /** Speaks {@code text}, flushing anything already playing. */
    public void speak(String text) {
        if (!settings.isTtsEnabled() || !engineReady || !voiceAvailable) {
            return;
        }
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        tts.setSpeechRate(1.0f);
        tts.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID);

        // Optimistic: show the stop button right away rather than waiting for
        // onStart, which some engines deliver a moment late. If the engine
        // never actually starts, the confirmation below re-reads the truth.
        publishSpeaking(true);
        confirmSpeakingSoon();
    }

    /**
     * Re-reads the engine's opinion shortly after {@link #speak(String)}.
     * Guards against a stuck stop button when the engine accepts text but
     * then fails to produce audio at all (missing data, muted output, …).
     */
    private void confirmSpeakingSoon() {
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (tts == null || !engineReady) {
                    publishSpeaking(false);
                    return;
                }
                // Only ever corrects a stuck "true" — if the engine says it
                // is talking, believe it.
                if (speaking && !tts.isSpeaking()) {
                    publishSpeaking(false);
                }
            }
        }, SPEAK_CONFIRM_MS);
    }

    /**
     * Moves the speaking flag and notifies the callback, always on the main
     * thread (the utterance listener runs on a binder thread).
     *
     * <p>Collapsed to a no-op when the value is unchanged, so a stream of
     * listener callbacks cannot make the UI flicker.
     */
    private void publishSpeaking(final boolean value) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applySpeaking(value);
        } else {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    applySpeaking(value);
                }
            });
        }
    }

    private void applySpeaking(boolean value) {
        if (speaking == value) {
            return;
        }
        speaking = value;
        Callback cb = callback;
        if (cb != null) {
            cb.onSpeakingChanged(value);
        }
    }

    public void shutdown() {
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception ignored) {
            }
            tts = null;
            engineReady = false;
        }
        publishSpeaking(false);
    }

    private void notifyCallback() {
        Callback cb = callback;
        if (cb != null) {
            cb.onVoiceAvailability(voiceAvailable, usedFallback);
        }
    }
}
