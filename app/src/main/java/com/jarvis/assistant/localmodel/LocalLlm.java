package com.jarvis.assistant.localmodel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import com.jarvis.assistant.settings.SettingsStore;

import java.io.File;
import java.util.concurrent.ExecutorService;

/**
 * Runs a downloaded LiteRT model entirely on the phone.
 *
 * <p>Thin, defensive wrapper around MediaPipe's {@link LlmInference}:
 *
 * <ul>
 *   <li><b>Lazy</b> — nothing is loaded until the first message, and the
 *       500+ MB of weights are mmap'd only then.</li>
 *   <li><b>Single-threaded</b> — every call goes through one dedicated
 *       executor, because the native engine is not re-entrant. This also
 *       serialises {@link #closeAsync()} behind an in-flight reply, so the
 *       engine can never be freed while it is generating.</li>
 *   <li><b>Reloads on change</b> — switching to a different model file (or a
 *       different token budget) closes the old engine first.</li>
 *   <li><b>Never throws across the boundary</b> — failures become a friendly
 *       {@link ErrorKind} the UI can explain.</li>
 * </ul>
 *
 * <p>The instance is owned by {@link com.jarvis.assistant.di.ServiceLocator}
 * and shared by every {@code ChatEngine}, so the model is loaded at most once
 * per process.
 */
public final class LocalLlm {

    private static final String TAG = "LocalLlm";

    /** Why a request failed, in terms the UI can act on. */
    public enum ErrorKind {
        /** No model file on disk yet — send the user to Settings. */
        MODEL_MISSING,
        /** Load or generation failed (bad file, unsupported ABI, out of memory…). */
        FAILED
    }

    /** Delivered on the LLM executor thread; callers hop to the UI themselves. */
    public interface Callback {
        void onReply(String text);

        void onError(ErrorKind kind, String detail);
    }

    private final Context appContext;
    private final SettingsStore settings;
    private final LocalModelManager manager;
    private final ExecutorService executor;

    /** Guarded by {@code this}; only ever touched on {@link #executor}. */
    private volatile LlmInference inference;
    private volatile String loadedPath;

    public LocalLlm(Context appContext,
                    SettingsStore settings,
                    LocalModelManager manager,
                    ExecutorService executor) {
        this.appContext = appContext.getApplicationContext();
        this.settings = settings;
        this.manager = manager;
        this.executor = executor;
    }

    // ------------------------------------------------------------- generate

    /**
     * Generates a reply for an already-assembled prompt. Asynchronous: the
     * callback fires on the LLM thread once the model has produced the whole
     * answer (a 0.5B model takes a few seconds).
     */
    public void generate(final String prompt, final Callback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                runGenerate(prompt, callback);
            }
        });
    }

    /** Blocking variant — only call it from the LLM executor. */
    private void runGenerate(String prompt, Callback callback) {
        String modelPath;
        try {
            modelPath = resolveModelPath();
        } catch (ModelMissing missing) {
            callback.onError(ErrorKind.MODEL_MISSING, missing.getMessage());
            return;
        }

        try {
            ensureLoaded(modelPath);
            long started = SystemClock.uptimeMillis();
            String raw = inference.generateResponse(prompt);
            long tookMs = SystemClock.uptimeMillis() - started;
            Log.i(TAG, "generated in " + tookMs + " ms");
            String reply = raw == null ? "" : raw.trim();
            callback.onReply(reply);
        } catch (Throwable t) {
            Log.w(TAG, "local generation failed", t);
            // A broken engine stays broken: drop it so the next attempt
            // starts from a clean load instead of repeating the same fault.
            if (t instanceof OutOfMemoryError || inference == null) {
                unload();
            }
            callback.onError(ErrorKind.FAILED, friendly(t));
        }
    }

    /** Resolves the configured URL to a real file, or explains what is missing. */
    private String resolveModelPath() throws ModelMissing {
        String url = settings.getLocalModelUrl();
        File file = manager.fileFor(url);
        if (file == null || !file.exists() || file.length() == 0) {
            throw new ModelMissing("The on-device model has not been downloaded yet.");
        }
        return file.getAbsolutePath();
    }

    /**
     * Loads (or reloads) the engine. Synchronised so two callers cannot both
     * decide to build an engine — that would double the memory footprint.
     */
    private synchronized void ensureLoaded(String modelPath) {
        if (inference != null && modelPath.equals(loadedPath)) {
            return;
        }
        unload();

        LlmInference.LlmInferenceOptions options =
                LlmInference.LlmInferenceOptions.builder()
                        .setModelPath(modelPath)
                        // Shared with the prompt by the 1280-token KV cache.
                        .setMaxTokens(SettingsStore.LOCAL_MAX_TOKENS)
                        .build();
        long started = SystemClock.uptimeMillis();
        inference = LlmInference.createFromOptions(appContext, options);
        loadedPath = modelPath;
        Log.i(TAG, "model loaded in " + (SystemClock.uptimeMillis() - started) + " ms");
    }

    /**
     * Frees the weights. Safe to call when nothing is loaded.
     *
     * <p>Called on the LLM thread (via {@link #closeAsync()}) so it can never
     * cut across a running generation, and from {@link #unload()} which is
     * already on that thread.
     */
    private synchronized void unload() {
        if (inference != null) {
            try {
                inference.close();
            } catch (Throwable t) {
                Log.w(TAG, "closing the model failed", t);
            }
        }
        inference = null;
        loadedPath = null;
    }

    /** {@code true} while weights are resident (used by Settings' status line). */
    public boolean isLoaded() {
        return inference != null;
    }

    /**
     * Asks the LLM thread to free the model. Returns immediately; the actual
     * close happens behind any reply already in flight.
     */
    public void closeAsync() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                unload();
            }
        });
    }

    // -------------------------------------------------------------- helpers

    /** Turns a raw failure into a sentence a person can act on. */
    private static String friendly(Throwable t) {
        if (t instanceof UnsatisfiedLinkError || t instanceof NoClassDefFoundError) {
            return "This phone's processor isn't supported by the on-device model. "
                    + "Switch back to Claude in Settings.";
        }
        if (t instanceof OutOfMemoryError) {
            return "The phone ran out of memory running the local model. "
                    + "Close some apps and try again, or switch back to Claude.";
        }
        String name = t.getClass().getSimpleName();
        String message = t.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return "The on-device model failed (" + name + ").";
        }
        return "The on-device model failed: " + message.trim();
    }

    private static final class ModelMissing extends Exception {
        private static final long serialVersionUID = 1L;

        ModelMissing(String message) {
            super(message);
        }
    }
}
