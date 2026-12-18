package com.jarvis.assistant.command;

import android.content.Context;

import androidx.annotation.Nullable;

/**
 * A single local (offline) phone capability the router can match
 * <em>before</em> anything is sent to the AI.
 *
 * <p>Implementations must be pure Java, must not block the main thread, and
 * must return {@code null} when the utterance isn't theirs — the router moves
 * on to the next handler in that case.
 */
public interface CommandHandler {

    /**
     * @param context      any Context (the app context is fine for intents)
     * @param rawText      what the user actually said/typed
     * @param normalized   lower-cased, ASCII-digit, whitespace-collapsed text
     *                     from {@link com.jarvis.assistant.util.TextMatcher}
     * @return a result, or {@code null} if this handler doesn't own the phrase
     */
    @Nullable
    CommandResult handle(Context context, String rawText, String normalized);
}
