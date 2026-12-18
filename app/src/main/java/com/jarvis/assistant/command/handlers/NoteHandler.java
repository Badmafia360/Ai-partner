package com.jarvis.assistant.command.handlers;

import android.content.Context;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.util.TextMatcher;

import java.util.Locale;

/**
 * Voice notes and to-dos:
 * "take a note: buy milk", "make a note that the wifi password is …",
 * "add milk to my list", "লিখে রাখো দুধ কিনতে হবে".
 *
 * <p>Stored in the local Room {@code notes} table and visible in the Notes
 * screen. Fully offline.
 */
public class NoteHandler implements CommandHandler {

    private static final String[] NOTE_TRIGGER = {
            "take a note", "make a note", "add a note", "new note",
            "create a note", "note that", "note:", "নোট", "লিখে রাখো", "লিখে নাও"
    };

    private static final String[] TODO_TRIGGER = {
            "add to my list", "add to the list", "my todo", "to-do", "todo",
            "shopping list", "কাজের তালিকা", "শপিং লিস্ট", "তালিকায় যোগ"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        boolean isTodo = TextMatcher.containsAny(normalized, TODO_TRIGGER);
        if (!isTodo && !TextMatcher.containsAny(normalized, NOTE_TRIGGER)) {
            return null;
        }

        String content = isTodo
                ? stripFirstMatch(rawText, TODO_TRIGGER)
                : stripFirstMatch(rawText, NOTE_TRIGGER);

        // "note: buy milk" / "note that I parked on level 3"
        content = content.replaceFirst("(?i)^\\s*(that|is|:\\s*)", "").trim();
        if (content.isEmpty()) {
            return CommandResult.of(isTodo
                    ? "What should I add to your list?"
                    : "What should I note down?");
        }

        String kind = isTodo ? "todo" : "note";
        ServiceLocator.get().notes().add(content, "", kind, null);

        return CommandResult.of(isTodo
                ? "Added to your list: " + content
                : "Noted: " + content);
    }

    /** Drops the trigger phrase itself so only the content remains. */
    private static String stripFirstMatch(String raw, String[] triggers) {
        if (raw == null) {
            return "";
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        int best = -1;
        String matched = null;
        for (String t : triggers) {
            int idx = lower.indexOf(t.toLowerCase(Locale.ROOT));
            if (idx >= 0 && (best < 0 || idx < best)) {
                best = idx;
                matched = t;
            }
        }
        if (best < 0 || matched == null) {
            return raw.trim();
        }
        return raw.substring(best + matched.length()).trim();
    }
}
