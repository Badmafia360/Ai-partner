package com.jarvis.assistant.automation;

import android.content.Intent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A single spoken job: "open WhatsApp, wait for it, type this, press send".
 *
 * <p>Built by {@link com.jarvis.assistant.command.handlers.AppTaskHandler}
 * (or by the WhatsApp hand-off) and executed by {@link AppTaskRunner}. The
 * task owns nothing mutable — all execution state lives in the runner.
 */
public final class AppTask {

    /** Called once, on the main thread, when the task ends either way. */
    public interface Listener {
        void onFinish(boolean success, String message);
    }

    /** Package the steps are performed inside. Used to detect "in focus". */
    public final String packageName;

    /** Human name of the app, for the spoken confirmation. */
    public final String appLabel;

    /** How to get there: a launcher intent, or a deep link such as wa.me. */
    public final Intent launchIntent;

    public final List<Step> steps;

    /** What Jarvis says when every step succeeded. */
    public final String successMessage;

    /** Prefix of the message when a required step failed, or {@code null}. */
    public final String failureMessage;

    public final Listener listener;

    private AppTask(Builder b) {
        this.packageName = b.packageName;
        this.appLabel = b.appLabel;
        this.launchIntent = b.launchIntent;
        this.steps = Collections.unmodifiableList(new ArrayList<>(b.steps));
        this.successMessage = b.successMessage;
        this.failureMessage = b.failureMessage;
        this.listener = b.listener;
    }

    public static Builder of(String packageName, String appLabel,
                             Intent launchIntent) {
        return new Builder(packageName, appLabel, launchIntent);
    }

    public static final class Builder {
        private final String packageName;
        private final String appLabel;
        private final Intent launchIntent;
        private final List<Step> steps = new ArrayList<>();
        private String successMessage = "Done.";
        private String failureMessage;
        private Listener listener;

        private Builder(String packageName, String appLabel, Intent launchIntent) {
            this.packageName = packageName;
            this.appLabel = appLabel;
            this.launchIntent = launchIntent;
            // Universal prologue: get there, then wait until it is on screen.
            steps.add(Step.launch());
            steps.add(Step.waitForApp());
        }

        public Builder then(Step step) {
            if (step != null) {
                steps.add(step);
            }
            return this;
        }

        public Builder success(String message) {
            this.successMessage = message;
            return this;
        }

        public Builder failure(String message) {
            this.failureMessage = message;
            return this;
        }

        public Builder listener(Listener listener) {
            this.listener = listener;
            return this;
        }

        public AppTask build() {
            return new AppTask(this);
        }
    }
}
