package com.jarvis.assistant;

import android.app.Application;
import android.util.Log;

import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.reminder.AlarmScheduler;
import com.jarvis.assistant.reminder.NotificationHelper;
import com.jarvis.assistant.util.StartupLog;

/**
 * Application entry point.
 *
 * <p>Everything process-scoped (settings, executors, the Claude client, the
 * tool registry and the TTS engine) is created once here, before any
 * Activity/Service can touch it. The notification channels and the daily
 * briefing alarm are armed here too, so they survive even if the chat screen
 * is never opened again.
 *
 * <p><b>Startup is deliberately fault-tolerant:</b> every step is wrapped so
 * that one failure (say, a broken Keystore or an OEM alarm restriction)
 * cannot flash-and-close the app. The failure is recorded in
 * {@link #startupFailure} and shown by {@link com.jarvis.assistant.ui.CrashScreen}
 * if the first screen can't run either.
 */
public class JarvisApp extends Application {

    /**
     * The first startup step that threw, or {@code null}. Read by
     * {@link com.jarvis.assistant.ui.CrashScreen} so the report names the
     * real cause rather than the secondary "ServiceLocator not initialised"
     * exception that follows it.
     */
    public static volatile Throwable startupFailure;

    @Override
    public void onCreate() {
        super.onCreate();

        // Must run before anything else: without it a crash gives no trace.
        StartupLog.installExceptionHandler(this);
        StartupLog.line(this, "Application.onCreate entered");

        Throwable failure = run("ServiceLocator.init", new Runnable() {
            @Override
            public void run() {
                ServiceLocator.init(JarvisApp.this);
            }
        });
        if (failure == null) {
            failure = run("NotificationHelper.ensureChannels", new Runnable() {
                @Override
                public void run() {
                    NotificationHelper.ensureChannels(JarvisApp.this);
                }
            });
        }
        if (failure == null) {
            failure = run("AlarmScheduler.scheduleDailyBriefing", new Runnable() {
                @Override
                public void run() {
                    AlarmScheduler.scheduleDailyBriefing(JarvisApp.this);
                }
            });
        }

        if (failure != null && startupFailure == null) {
            startupFailure = failure;
        }
        StartupLog.line(this, "Application.onCreate finished"
                + (startupFailure == null ? " cleanly" : " WITH FAILURES"));
    }

    /** Runs one startup step, logging and remembering any failure. */
    private Throwable run(String step, Runnable action) {
        try {
            action.run();
            StartupLog.line(this, step + " OK");
            return null;
        } catch (Throwable t) {
            Log.e("JarvisApp", step + " failed", t);
            StartupLog.line(this, step + " FAILED:\n" + Log.getStackTraceString(t));
            return t;
        }
    }
}
