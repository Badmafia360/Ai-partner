package com.jarvis.assistant.voice;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import com.jarvis.assistant.data.repo.ProfileRepository;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Wrapper around {@link SpeechRecognizer}.
 *
 * <p>Design notes:
 * <ul>
 *   <li>A <b>single</b> recognizer instance is created once and reused for
 *       every utterance. Creating a new one per tap is a common source of
 *       leaks and "Recognizer is busy" errors on Android 12+.</li>
 *   <li>All callbacks are marshalled to the main thread (SpeechRecognizer
 *       already requires a Looper thread, but we make it explicit so callers
 *       in {@code ExecutorService} code are safe too).</li>
 *   <li>Language comes from Settings: {@code bn-BD}, {@code en-US} or the
 *       device locale. If that language is unsupported on this device
 *       (error codes 12/13) we retry once with {@code en-US} instead of
 *       failing.</li>
 * </ul>
 */
public class VoiceManager implements RecognitionListener {

    private static final String TAG = "VoiceManager";

    /** Android 12+ error codes for "that language isn't installed". */
    private static final int ERROR_LANGUAGE_NOT_SUPPORTED = 12;
    private static final int ERROR_LANGUAGE_UNAVAILABLE = 13;

    public interface Listener {
        void onListeningStateChanged(boolean listening);

        void onPartialResult(String text);

        void onFinalResult(String text);

        void onError(int errorCode, String friendlyMessage);
    }

    private final Context appContext;
    private final ProfileRepository profile;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SpeechRecognizer recognizer;
    private boolean listening;
    private boolean retriedAfterLanguageError;
    private boolean destroyed;

    public VoiceManager(Context context, ProfileRepository profile, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.profile = profile;
        this.listener = listener;
    }

    public static boolean isAvailable(Context context) {
        return SpeechRecognizer.isRecognitionAvailable(context);
    }

    public boolean isListening() {
        return listening;
    }

    /** Starts a listening session. Safe to call repeatedly. */
    public void startListening() {
        if (destroyed) {
            return;
        }
        if (!isAvailable(appContext)) {
            postError(SpeechRecognizer.ERROR_CLIENT,
                    "Speech recognition isn't available on this device.");
            return;
        }
        retriedAfterLanguageError = false;
        startInternal(profile.getSpeechLocaleTag());
    }

    private void startInternal(String languageTag) {
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(appContext);
            recognizer.setRecognitionListener(this);
        }
        recognizer.cancel();
        recognizer.startListening(buildIntent(languageTag));
        setListening(true);
    }

    private Intent buildIntent(String languageTag) {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag);
        intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE,
                appContext.getPackageName());
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "…");
        return intent;
    }

    /** Stops listening but keeps the recognizer alive for the next tap. */
    public void stopListening() {
        if (recognizer != null && listening) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
        }
        setListening(false);
    }

    public void destroy() {
        destroyed = true;
        if (recognizer != null) {
            try {
                recognizer.cancel();
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        listening = false;
    }

    private void setListening(boolean value) {
        if (listening == value) {
            return;
        }
        listening = value;
        final boolean v = value;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onListeningStateChanged(v);
            }
        });
    }

    private void postError(final int code, final String friendly) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                setListeningSilently(false);
                listener.onError(code, friendly);
            }
        });
    }

    private void setListeningSilently(boolean value) {
        listening = value;
    }

    /** Turns an Android error code into something friendly enough to speak. */
    static String friendlyMessage(int code, Context context) {
        switch (code) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "I had a problem recording audio.";
            case SpeechRecognizer.ERROR_CLIENT:
                return "Speech service had a hiccup — please try again.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "I don't have microphone permission.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "I need an internet connection for speech recognition.";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "I didn't catch that. Tap the mic and try again.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "The speech service is busy — one moment.";
            case SpeechRecognizer.ERROR_SERVER:
                return "The speech server didn't respond.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "I didn't hear anything.";
            case ERROR_LANGUAGE_NOT_SUPPORTED:
            case ERROR_LANGUAGE_UNAVAILABLE:
                return "This voice language isn't installed on your phone.";
            default:
                return "I didn't catch that. Tap the mic and try again.";
        }
    }

    // ---------------------------------------------------- RecognitionListener

    @Override
    public void onReadyForSpeech(Bundle params) {
    }

    @Override
    public void onBeginningOfSpeech() {
    }

    @Override
    public void onRmsChanged(float rmsdB) {
    }

    @Override
    public void onBufferReceived(byte[] buffer) {
    }

    @Override
    public void onEndOfSpeech() {
        setListening(false);
    }

    @Override
    public void onError(int error) {
        setListening(false);

        // Language not installed → retry once with English before giving up.
        if (!retriedAfterLanguageError
                && (error == ERROR_LANGUAGE_NOT_SUPPORTED
                || error == ERROR_LANGUAGE_UNAVAILABLE)) {
            retriedAfterLanguageError = true;
            Log.i(TAG, "language unavailable, retrying with en-US");
            startInternal(Locale.US.toLanguageTag());
            return;
        }

        final String friendly = friendlyMessage(error, appContext);
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onError(error, friendly);
            }
        });
    }

    @Override
    public void onResults(Bundle results) {
        setListening(false);
        ArrayList<String> list =
                results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String text = (list == null || list.isEmpty()) ? null : list.get(0);
        if (text == null || text.trim().isEmpty()) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    listener.onError(SpeechRecognizer.ERROR_NO_MATCH,
                            friendlyMessage(SpeechRecognizer.ERROR_NO_MATCH, appContext));
                }
            });
            return;
        }
        final String clean = text.trim();
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onFinalResult(clean);
            }
        });
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        ArrayList<String> list =
                partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (list != null && !list.isEmpty() && list.get(0) != null
                && !list.get(0).trim().isEmpty()) {
            final String partial = list.get(0).trim();
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    listener.onPartialResult(partial);
                }
            });
        }
    }

    @Override
    public void onEvent(int eventType, Bundle params) {
    }
}
