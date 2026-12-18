package com.jarvis.assistant.automation;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import com.jarvis.assistant.service.JarvisAccessibilityService;

/**
 * Executes one {@link AppTask} against whatever the target app is actually
 * showing.
 *
 * <p>Running two apps at once is inherently asynchronous: you ask the target
 * to open, and it opens whenever it likes. So rather than sleeping between
 * steps, the runner is a small <b>retry loop</b>:
 *
 * <ul>
 *   <li>Steps run in order until one reports {@code PENDING} (the control it
 *       needs isn't on screen <i>yet</i>).</li>
 *   <li>A pending step is re-tried on a short timer <i>and</i> immediately
 *       whenever an accessibility event says the screen changed — because a
 *       Send button usually appears the instant the text box is filled.</li>
 *   <li>The whole task dies at {@link #TIMEOUT_MS} with a message that says
 *       how far it actually got, instead of hanging or failing silently.</li>
 * </ul>
 *
 * <p>Nothing here observes the screen on its own initiative:
 * {@link JarvisAccessibilityService#onAccessibilityEvent} drops every event
 * unless {@link #isActive()} is true, which is only the case for the few
 * seconds a spoken task is running.
 */
public final class AppTaskRunner {

    private static final String TAG = "AppTaskRunner";

    /**
     * Longest a task may run. Generous enough for a cold app start on an
     * old phone, short enough that a task abandoned mid-flight (user pressed
     * home) still resolves promptly.
     */
    private static final long TIMEOUT_MS = 18_000L;

    /** Gap between retries of a step that is waiting for its control. */
    private static final long RETRY_MS = 350L;

    /**
     * How many times an <i>optional</i> step retries before being skipped.
     * Optional steps get a short leash rather than consuming the whole
     * timeout — "press search if there is a search button" should not hang
     * for eighteen seconds when there isn't one.
     */
    private static final int OPTIONAL_ATTEMPTS = 6;

    private static final AppTaskRunner INSTANCE = new AppTaskRunner();

    public static AppTaskRunner get() {
        return INSTANCE;
    }

    private final Handler main = new Handler(Looper.getMainLooper());

    /** Guarded by {@code this}; always touched on the main thread. */
    private AppTask task;
    private int index;
    private int attempts;
    private long deadline;
    private boolean launched;
    private boolean typedSomething;
    private Runnable pendingRetry;
    private boolean ticking;
    private boolean reachedApp;

    private AppTaskRunner() {
    }

    /** True while a spoken task owns the screen. */
    public boolean isActive() {
        return task != null;
    }

    // ------------------------------------------------------------ lifecycle

    /**
     * Starts {@code newTask}, replacing anything already running.
     *
     * @param context any context; only the application context is kept
     */
    public void start(Context context, AppTask newTask) {
        if (newTask == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final Context app = context.getApplicationContext();
            final AppTask t = newTask;
            main.post(new Runnable() {
                @Override
                public void run() {
                    start(app, t);
                }
            });
            return;
        }

        cancel();
        task = newTask;
        index = 0;
        attempts = 0;
        launched = false;
        typedSomething = false;
        reachedApp = false;
        deadline = SystemClock.uptimeMillis() + TIMEOUT_MS;

        Log.i(TAG, "task started: " + newTask.appLabel
                + " steps=" + newTask.steps.size());
        onTick();
    }

    /** Abandons the current task without notifying its listener. */
    public void cancel() {
        clearRetry();
        task = null;
        index = 0;
        attempts = 0;
        deadline = 0;
        launched = false;
        typedSomething = false;
        reachedApp = false;
    }

    // -------------------------------------------------------------- events

    /**
     * Called by the service for every accessibility event, but only while a
     * task is active. A window change is exactly the signal a pending step
     * was waiting for, so re-check immediately instead of waiting out the
     * retry interval.
     *
     * @param packageName the event's package, or {@code null}
     */
    public void onScreenChanged(int eventType, String packageName) {
        if (task == null) {
            return;
        }
        if (ticking) {
            return; // the running loop will pick the change up itself
        }
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            onTick();
        }
    }

    // --------------------------------------------------------------- loop

    private void onTick() {
        // Re-entrancy guard. Events normally arrive as queued messages, so a
        // nested tick cannot happen in practice — but if one ever did, two
        // loops advancing the same index would skip steps silently, which is
        // far worse than dropping a redundant check.
        if (ticking) {
            return;
        }
        AppTask current = task;
        if (current == null) {
            return;
        }
        if (SystemClock.uptimeMillis() >= deadline) {
            finish(false, timeoutMessage(current));
            return;
        }
        ticking = true;
        try {
            runSteps(current);
        } finally {
            ticking = false;
        }
    }

    /** Runs steps until one blocks, the list ends, or something fails. */
    private void runSteps(AppTask current) {
        while (task == current && index < current.steps.size()) {
            Step step = current.steps.get(index);
            Outcome outcome = execute(current, step);
            if (outcome == Outcome.PENDING) {
                // Wait for the control to appear — retried on a timer and
                // immediately on the next screen-change event.
                scheduleRetry(RETRY_MS);
                return;
            }
            if (outcome == Outcome.FAILED) {
                return; // execute() already finished the task
            }
            // DONE and SKIPPED both mean "move on": an optional step that
            // gave up is not a reason to abandon the rest of the task.
            index++;
            attempts = 0;
        }
        if (task == current) {
            finish(true, current.successMessage);
        }
    }

    private enum Outcome { DONE, PENDING, FAILED, SKIPPED }

    private Outcome execute(AppTask current, Step step) {
        switch (step.kind) {
            case LAUNCH:
                if (!launched) {
                    launched = true;
                    doLaunch(current);
                }
                return Outcome.DONE;

            case WAIT_FOR_APP:
                // Ground truth rather than "did an event say so": the active
                // window IS what is on screen.
                if (JarvisAccessibilityService.isForeground(current.packageName)) {
                    reachedApp = true;
                    return Outcome.DONE;
                }
                return Outcome.PENDING;

            case TYPE_TEXT:
                if (JarvisAccessibilityService.setText(step.value)) {
                    typedSomething = true;
                    return Outcome.DONE;
                }
                return retryOrFail(current, step, Outcome.PENDING);

            case TAP_LABEL:
                // A reveal-tap has nothing to do if the field is already up.
                if (step.skipIfFieldPresent
                        && JarvisAccessibilityService.hasEditableField()) {
                    return Outcome.SKIPPED;
                }
                if (JarvisAccessibilityService.tapLabel(step.value)) {
                    return Outcome.DONE;
                }
                return retryOrFail(current, step, Outcome.PENDING);

            case WAIT_MS:
                try {
                    scheduleRetry(Long.parseLong(step.value));
                } catch (NumberFormatException ignored) {
                    scheduleRetry(RETRY_MS);
                }
                return Outcome.PENDING;

            default:
                return Outcome.FAILED;
        }
    }

    /**
     * Decides whether a step that didn't find its control should keep waiting
     * or give up quietly.
     */
    private Outcome retryOrFail(AppTask current, Step step, Outcome pending) {
        if (!step.isOptional()) {
            return pending;
        }
        attempts++;
        if (attempts < OPTIONAL_ATTEMPTS) {
            return pending;
        }
        Log.i(TAG, "optional step skipped: " + step);
        return Outcome.SKIPPED;
    }

    private void doLaunch(AppTask current) {
        Intent intent = current.launchIntent;
        if (intent == null) {
            finish(false, "I couldn't work out how to open "
                    + current.appLabel + ".");
            return;
        }
        try {
            if (intent.getFlags() == 0) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            application().startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "launch failed", e);
            finish(false, "I couldn't open " + current.appLabel + ".");
        }
    }

    private Context application() {
        return com.jarvis.assistant.di.ServiceLocator.applicationContext();
    }

    // -------------------------------------------------------------- timing

    private void scheduleRetry(long delayMs) {
        if (task == null || pendingRetry != null) {
            return;
        }
        long remaining = deadline - SystemClock.uptimeMillis();
        long delay = Math.max(0L, Math.min(delayMs, remaining));
        pendingRetry = new Runnable() {
            @Override
            public void run() {
                pendingRetry = null;
                onTick();
            }
        };
        main.postDelayed(pendingRetry, delay);
    }

    private void clearRetry() {
        if (pendingRetry != null) {
            main.removeCallbacks(pendingRetry);
            pendingRetry = null;
        }
    }

    // ------------------------------------------------------------- results

    /**
     * The timeout message is written from what the run actually achieved, so
     * the owner is told something they can act on rather than "failed".
     */
    private String timeoutMessage(AppTask current) {
        if (current.failureMessage != null && !current.failureMessage.isEmpty()) {
            return current.failureMessage;
        }
        if (!reachedApp) {
            return "I couldn't get " + current.appLabel + " onto the screen.";
        }
        if (typedSomething) {
            return "I typed your text into " + current.appLabel
                    + " but couldn't find a Send button to press. "
                    + "Your message is in the box — send it yourself.";
        }
        return "I opened " + current.appLabel
                + " but couldn't find a text field to type into.";
    }

    private void finish(boolean success, String message) {
        AppTask finished = task;
        clearRetry();
        task = null;
        index = 0;
        attempts = 0;
        deadline = 0;
        launched = false;
        typedSomething = false;
        reachedApp = false;

        Log.i(TAG, "task finished ok=" + success + ": " + message);
        if (finished != null && finished.listener != null) {
            try {
                finished.listener.onFinish(success, message);
            } catch (Exception e) {
                Log.w(TAG, "listener threw", e);
            }
        }
    }
}
