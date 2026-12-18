package com.jarvis.assistant.automation;

/**
 * One instruction in an {@link AppTask}.
 *
 * <p>Steps are deliberately primitive — launch, wait, type, tap — rather than
 * a scripting language. Everything is driven by the accessibility service
 * reacting to what the target app actually shows, so a step either finds the
 * control it needs or it doesn't; there is no way for a step to mis-fire on
 * something the user never asked about.
 */
public final class Step {

    public enum Kind {
        /** Start the task's launch intent. */
        LAUNCH,
        /** Block until the target package is the foreground window. */
        WAIT_FOR_APP,
        /** Replace the text of the focused (or first) editable field. */
        TYPE_TEXT,
        /** Click the first control whose label matches {@link #value}. */
        TAP_LABEL,
        /** Wait — lets a freshly typed Send button finish appearing. */
        WAIT_MS
    }

    /**
     * How a step reports failure:
     *
     * <ul>
     *   <li>{@link #REQUIRED} — keep retrying until the task times out, then
     *       fail the whole task ("I couldn't find a Send button").</li>
     *   <li>{@link #OPTIONAL} — give up quietly and continue. Used for
     *       controls that are legitimately absent in some states, e.g. a
     *       search button when the results already refreshed themselves.</li>
     * </ul>
     */
    public enum OnFail { REQUIRED, OPTIONAL }

    public final Kind kind;
    /** Payload: text to type, {@code |-separated} labels to tap, or "0". */
    public final String value;
    public final OnFail onFail;

    /**
     * For {@link Kind#TAP_LABEL}: skip immediately instead of retrying when
     * an editable field is already on screen. The point of a "reveal" tap is
     * to <i>get</i> a text box; if one is already there, tapping a Search
     * button that isn't there would only waste the retry budget — and worse,
     * might hit an unrelated control that happens to say "search".
     */
    public final boolean skipIfFieldPresent;

    Step(Kind kind, String value, OnFail onFail) {
        this(kind, value, onFail, false);
    }

    Step(Kind kind, String value, OnFail onFail, boolean skipIfFieldPresent) {
        this.kind = kind;
        this.value = value;
        this.onFail = onFail;
        this.skipIfFieldPresent = skipIfFieldPresent;
    }

    public static Step launch() {
        return new Step(Kind.LAUNCH, "", OnFail.REQUIRED);
    }

    public static Step waitForApp() {
        return new Step(Kind.WAIT_FOR_APP, "", OnFail.REQUIRED);
    }

    public static Step type(String text) {
        return new Step(Kind.TYPE_TEXT, text, OnFail.REQUIRED);
    }

    /**
     * Tap a control identified by any of {@code labels}, tried in order.
     *
     * @param required {@code false} to skip this step rather than fail when
     *                 no matching control exists
     */
    public static Step tap(boolean required, String... labels) {
        StringBuilder sb = new StringBuilder();
        for (String label : labels) {
            if (label == null || label.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('|');
            }
            sb.append(label);
        }
        return new Step(Kind.TAP_LABEL, sb.toString(),
                required ? OnFail.REQUIRED : OnFail.OPTIONAL);
    }

    /**
     * Taps a control whose only job is to reveal a text field — a magnifier
     * icon, say. Optional, and skipped outright when the field is already
     * visible.
     */
    public static Step reveal(String... labels) {
        Step step = tap(false, labels);
        return new Step(Kind.TAP_LABEL, step.value, OnFail.OPTIONAL, true);
    }

    public static Step pause(long millis) {
        return new Step(Kind.WAIT_MS, String.valueOf(millis), OnFail.REQUIRED);
    }

    public boolean isOptional() {
        return onFail == OnFail.OPTIONAL;
    }

    @Override
    public String toString() {
        return kind + (value.isEmpty() ? "" : "(" + value + ")");
    }
}
