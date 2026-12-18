package com.jarvis.assistant.localmodel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.jarvis.assistant.settings.SettingsStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.util.List;
import java.util.concurrent.Executor;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Downloads and stores the on-device model (a LiteRT {@code .task} file).
 *
 * <p>Everything happens inside the app's own {@code filesDir/models}
 * directory, so:
 *
 * <ul>
 *   <li>no storage permission is needed (and none is requested),</li>
 *   <li>other apps cannot read the model,</li>
 *   <li>"Delete all data" can remove it with a single directory delete.</li>
 * </ul>
 *
 * <p>Only {@code https://} URLs are accepted — both because a tampered model
 * file would be a code-execution risk and because the network security config
 * refuses cleartext anyway. The download streams to a {@code .part} file and
 * is renamed only when it completes, so a half-written file is never mistaken
 * for a finished model.
 *
 * <p>Instances live in {@link com.jarvis.assistant.di.ServiceLocator} (one per
 * process). A download therefore survives leaving the Settings screen; the
 * activity only {@link #detach(Listener) detaches} so it can be destroyed
 * safely while the transfer keeps running.
 */
public final class LocalModelManager {

    private static final String TAG = "LocalModelManager";

    /** Directory (under {@code filesDir}) that holds downloaded models. */
    private static final String MODELS_DIR = "models";

    /** Progress callbacks are coalesced so the UI is not flooded. */
    private static final long PROGRESS_INTERVAL_MS = 150L;

    /** Exact size of the bundled default model, used when the server omits it. */
    private static final long DEFAULT_MODEL_BYTES = 546_660_344L;

    /** Delivered on the main thread. */
    public interface Listener {
        void onProgress(long downloadedBytes, long totalBytes);

        void onDone(File file);

        /** A real failure (bad URL, no network, disk full, server error…). */
        void onError(String friendlyMessage);

        /** The user pressed Cancel — not an error. */
        void onCancelled();
    }

    private final Context appContext;
    private final Executor executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final OkHttpClient client;

    private volatile Listener listener;
    private volatile Call activeCall;
    private volatile boolean cancelRequested;
    private volatile boolean downloading;

    public LocalModelManager(Context appContext, Executor executor) {
        this.appContext = appContext.getApplicationContext();
        this.executor = executor;
        // Long transfers: a slow mobile link must not be cut off mid-file.
        this.client = new OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build();
    }

    // ------------------------------------------------------------ locations

    /** The directory models are stored in (created on demand). */
    public static File modelsDir(Context context) {
        File dir = new File(context.getApplicationContext().getFilesDir(), MODELS_DIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Removes every downloaded model (and any partial download). Called by
     * "Delete all data" so half a gigabyte cannot outlive the user's decision
     * to erase everything.
     */
    public static void deleteAll(Context context) {
        File dir = new File(context.getApplicationContext().getFilesDir(), MODELS_DIR);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
        //noinspection ResultOfMethodCallIgnored
        dir.delete();
    }

    /**
     * Local file name for a model URL: the URL's last path segment, with
     * anything unsafe replaced so a hostile URL cannot escape the directory.
     *
     * <p>Parsed with OkHttp first, because that is the exact {@link HttpUrl}
     * the download will use — if the two disagreed, the file could be stored
     * under a name that never matches the link again.
     *
     * @return {@code null} when the URL has no usable file name.
     */
    public static String fileNameFor(String url) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        String clean = url.trim();
        String segment = null;

        try {
            HttpUrl parsed = HttpUrl.parse(clean);
            if (parsed != null) {
                List<String> segments = parsed.pathSegments();
                if (!segments.isEmpty()) {
                    segment = segments.get(segments.size() - 1);
                }
            }
        } catch (Exception ignored) {
            // Fall through to the java.net.URI attempt below.
        }

        if (segment == null || segment.isEmpty()) {
            try {
                String path = new URI(clean).getPath();
                if (path == null) {
                    return null;
                }
                int slash = path.lastIndexOf('/');
                segment = slash >= 0 ? path.substring(slash + 1) : path;
                segment = URLDecoder.decode(segment, "UTF-8");
            } catch (Exception e) {
                return null;
            }
        }
        if (segment == null || segment.isEmpty()) {
            return null;
        }

        // Strip separators and path traversal, then keep a conservative charset.
        segment = segment.replace('\\', '_').replace("..", "_");
        StringBuilder safe = new StringBuilder(segment.length());
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            safe.append(ok ? c : '_');
        }
        String name = safe.toString();
        return name.isEmpty() || ".".equals(name) || "..".equals(name) ? null : name;
    }

    /** The file a URL would live at, whether or not it exists yet. */
    public File fileFor(String url) {
        String name = fileNameFor(url);
        return name == null ? null : new File(modelsDir(appContext), name);
    }

    /** {@code true} when a non-empty model file already exists for this URL. */
    public boolean isDownloaded(String url) {
        File file = fileFor(url);
        return file != null && file.exists() && file.length() > 0;
    }

    /** Size on disk in bytes, or 0 when nothing is stored. */
    public long sizeOf(String url) {
        File file = fileFor(url);
        return file != null && file.exists() ? file.length() : 0L;
    }

    public boolean isDownloading() {
        return downloading;
    }

    // -------------------------------------------------------------- validate

    /**
     * Explains why a URL cannot be used, or {@code null} when it is fine.
     * Kept public so Settings can warn before a 547 MB download starts.
     */
    public static String validate(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "Paste a model link first.";
        }
        String clean = url.trim();
        if (!clean.regionMatches(true, 0, "https://", 0, 8)) {
            return "Only https:// links are allowed — the model must be downloaded over "
                    + "a secure connection.";
        }
        String name = fileNameFor(clean);
        if (name == null) {
            return "That link has no file name. It should end in .task, like "
                    + "https://example.org/model.task";
        }
        String lower = name.toLowerCase(java.util.Locale.US);
        if (!lower.endsWith(".task") && !lower.endsWith(".tflite")) {
            return "\"" + name + "\" is not a model file. The link must end in .task "
                    + "(or .tflite).";
        }
        return null;
    }

    // -------------------------------------------------------------- download

    /**
     * Starts downloading {@code url}. No-op (with an error callback) if a
     * transfer is already running. Callbacks arrive on the main thread.
     */
    public void download(final String url, final Listener target) {
        String problem = validate(url);
        if (problem != null) {
            postError(target, problem);
            return;
        }
        if (downloading) {
            postError(target, "A model download is already running.");
            return;
        }
        listener = target;
        cancelRequested = false;
        downloading = true;

        executor.execute(new Runnable() {
            @Override
            public void run() {
                runDownload(url.trim());
            }
        });
    }

    /**
     * Stops the current transfer (if any). Safe to call from the UI thread;
     * the file's temporary {@code .part} is removed.
     */
    public void cancel() {
        if (!downloading) {
            return;
        }
        cancelRequested = true;
        Call call = activeCall;
        if (call != null) {
            call.cancel();
        }
    }

    /**
     * Stops delivering callbacks to {@code target} but leaves the transfer
     * running. Call from {@code onDestroy()} so a closed activity is never
     * touched again.
     */
    public void detach(Listener target) {
        if (listener == target) {
            listener = null;
        }
    }

    /**
     * Hands callbacks to a fresh listener (a recreated activity) while a
     * transfer started by the previous one is still running.
     */
    public void attach(Listener target) {
        if (downloading) {
            listener = target;
        }
    }

    /** Blocking transfer. Runs on the IO pool. */
    private void runDownload(String url) {
        File target = fileFor(url);
        if (target == null) {
            // Can't happen after validate(), but the flag must never be left
            // set — otherwise the UI would report "downloading" forever.
            activeCall = null;
            downloading = false;
            finishError("That link has no usable file name.");
            return;
        }
        File dir = target.getParentFile();
        File part = new File(dir, target.getName() + ".part");

        Call call = null;
        try {
            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", "JarvisAssistant/1.0")
                    .build();
            call = client.newCall(request);
            activeCall = call;

            Response response = call.execute();
            try {
                ResponseBody body = response.body();
                if (!response.isSuccessful()) {
                    finishError("The download failed (HTTP " + response.code() + "). "
                            + "Check the link and your connection.");
                    return;
                }
                if (body == null) {
                    finishError("The server sent an empty response.");
                    return;
                }

                long total = body.contentLength();
                if (total <= 0) {
                    total = knownSize(url);
                }
                long done = 0L;
                long lastReport = 0L;

                InputStream in = body.byteStream();
                FileOutputStream out = new FileOutputStream(part, false);
                try {
                    byte[] buffer = new byte[256 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (cancelRequested) {
                            throw new Cancelled();
                        }
                        out.write(buffer, 0, read);
                        done += read;
                        long now = System.currentTimeMillis();
                        if (now - lastReport >= PROGRESS_INTERVAL_MS) {
                            lastReport = now;
                            postProgress(done, total);
                        }
                    }
                    out.flush();
                } finally {
                    out.close();
                }

                if (cancelRequested) {
                    throw new Cancelled();
                }
                if (done == 0L) {
                    finishError("The server sent no data — the link is probably wrong.");
                    return;
                }
                if (total > 0 && done != total) {
                    finishError("The download stopped early (" + done + " of " + total
                            + " bytes). Try again.");
                    return;
                }

                // Publish only now that the file is complete and verified.
                if (target.exists() && !target.delete()) {
                    finishError("Couldn't replace the existing model file.");
                    return;
                }
                if (!part.renameTo(target)) {
                    finishError("Couldn't move the finished file into place.");
                    return;
                }
                postProgress(done, total);
                postDone(target);
            } finally {
                response.close();
            }
        } catch (Cancelled cancelled) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            postCancelled();
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            if (cancelRequested) {
                postCancelled();
            } else {
                Log.w(TAG, "model download failed", e);
                finishError(describeIo(e));
            }
        } catch (Throwable t) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            Log.w(TAG, "model download failed unexpectedly", t);
            finishError("Download failed: " + t.getClass().getSimpleName());
        } finally {
            activeCall = null;
            downloading = false;
        }
    }

    // ---------------------------------------------------------------- delete

    /** Removes the stored model for this URL (and any leftover part file). */
    public void delete(String url) {
        File file = fileFor(url);
        if (file == null) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        new File(file.getParentFile(), file.getName() + ".part").delete();
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "could not delete " + file);
        }
    }

    // -------------------------------------------------------------- helpers

    private static long knownSize(String url) {
        return SettingsStore.DEFAULT_LOCAL_MODEL_URL.equals(url) ? DEFAULT_MODEL_BYTES : -1L;
    }

    /** Turns raw network errors into something a person can act on. */
    private static String describeIo(IOException e) {
        String name = e.getClass().getSimpleName();
        if (e instanceof java.net.UnknownHostException) {
            return "No internet connection — I couldn't reach the model host.";
        }
        if (e instanceof java.net.SocketTimeoutException) {
            return "The download timed out. Check your connection and try again.";
        }
        if (e instanceof java.io.InterruptedIOException) {
            return "The download was interrupted. Try again.";
        }
        return "Couldn't download the model (" + name + "). Check your connection.";
    }

    private static final class Cancelled extends Exception {
        private static final long serialVersionUID = 1L;
    }

    // ------------------------------------------------------- main-thread posts

    private void postProgress(final long done, final long total) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener target = listener;
                if (target != null) {
                    target.onProgress(done, total);
                }
            }
        });
    }

    private void postDone(final File file) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener target = listener;
                if (target != null) {
                    target.onDone(file);
                }
            }
        });
    }

    private void postCancelled() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener target = listener;
                if (target != null) {
                    target.onCancelled();
                }
            }
        });
    }

    private void finishError(final String message) {
        postError(listener, message);
    }

    private void postError(final Listener target, final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener t = target != null ? target : listener;
                if (t != null) {
                    t.onError(message);
                }
            }
        });
    }
}
