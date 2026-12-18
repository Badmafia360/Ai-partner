package com.jarvis.assistant.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Startup breadcrumbs + crash recorder.
 *
 * <p><b>Why this exists:</b> a normal app cannot read another app's logcat
 * (Android restricts {@code READ_LOGS} to the app's own UID), so when Jarvis
 * crashed on launch there was no way to see <i>why</i>. This class writes two
 * things instead:
 *
 * <ol>
 *   <li>a step-by-step breadcrumb of the startup path, and</li>
 *   <li>the full stack trace of any uncaught exception,</li>
 * </ol>
 *
 * both to logcat <b>and</b> to a plain text file in {@code Download/}
 * ({@code jarvis-startup-log.txt}) so it can be read back from Termux or a
 * file manager. Every method here is defensive: this code runs inside crash
 * handlers, so it must never throw.
 */
public final class StartupLog {

    private static final String TAG = "JarvisStartup";
    private static final String FILE_NAME = "jarvis-startup-log.txt";

    private static final StringBuilder BUFFER = new StringBuilder();
    private static volatile boolean handlerInstalled;

    private StartupLog() {
    }

    /**
     * Installs a process-wide uncaught-exception handler that records the
     * stack trace before the process dies. Must be the first thing that runs
     * in {@code Application.onCreate()}.
     */
    public static void installExceptionHandler(final Context app) {
        if (handlerInstalled) {
            return;
        }
        handlerInstalled = true;
        final Context context = app.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(
                new Thread.UncaughtExceptionHandler() {
                    @Override
                    public void uncaughtException(Thread thread, Throwable error) {
                        line(context, "UNCAUGHT on thread '" + thread.getName() + "':\n"
                                + Log.getStackTraceString(error));
                        if (previous != null) {
                            previous.uncaughtException(thread, error);
                        }
                    }
                });
    }

    /** Appends one breadcrumb line to logcat and to the crash file. */
    public static synchronized void line(Context context, String message) {
        try {
            String stamp = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(new Date());
            BUFFER.append(stamp).append("  ").append(message).append('\n');
            Log.i(TAG, message);
            if (context != null) {
                write(context.getApplicationContext(), BUFFER.toString());
            }
        } catch (Throwable ignored) {
            // Never let the logger itself break startup.
        }
    }

    /** Full text recorded so far (used by the on-screen crash report). */
    public static synchronized String contents() {
        return BUFFER.toString();
    }

    // ---------------------------------------------------------------- file

    /**
     * Writes the whole buffer. Tries MediaStore first (works on API 29+
     * without any storage permission), then falls back to a direct path.
     */
    private static void write(Context app, String content) {
        if (Build.VERSION.SDK_INT < 29) {
            return; // Pre-scoped-storage devices get logcat only.
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        // 1. MediaStore Downloads — no permission required for own files.
        try {
            ContentResolver resolver = app.getContentResolver();
            resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[]{FILE_NAME});

            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                OutputStream out = resolver.openOutputStream(uri);
                if (out != null) {
                    try {
                        out.write(bytes);
                        out.flush();
                    } finally {
                        out.close();
                    }
                    return;
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the direct-path attempt.
        }

        // 2. Direct path (works on some builds / when legacy storage applies).
        try {
            File dir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            File file = new File(dir, FILE_NAME);
            OutputStream out = new FileOutputStream(file);
            try {
                out.write(bytes);
                out.flush();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // logcat still has it; nothing more we can do.
        }
    }
}
