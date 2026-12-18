package com.jarvis.assistant.command;

import androidx.annotation.Nullable;

/**
 * What a {@link CommandHandler} did with an utterance.
 *
 * <p>{@link #requiredPermission} lets a handler say "I know how to do that,
 * but I need permission first" — the UI then shows a friendly explanation,
 * requests the permission, and re-runs the same utterance (the handler will
 * then actually perform the action).
 */
public final class CommandResult {

    /** What Jarvis says / shows on screen. */
    public final String reply;

    /** A dangerous permission that must be granted first, or {@code null}. */
    @Nullable
    public final String requiredPermission;

    private CommandResult(String reply, @Nullable String requiredPermission) {
        this.reply = reply;
        this.requiredPermission = requiredPermission;
    }

    public static CommandResult of(String reply) {
        return new CommandResult(reply, null);
    }

    public static CommandResult needing(String permission, String explanation) {
        return new CommandResult(explanation, permission);
    }
}
