package com.jarvis.assistant.command;

import android.content.Context;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.handlers.AlarmHandler;
import com.jarvis.assistant.command.handlers.AppTaskHandler;
import com.jarvis.assistant.command.handlers.BrightnessHandler;
import com.jarvis.assistant.command.handlers.BriefingHandler;
import com.jarvis.assistant.command.handlers.CallHandler;
import com.jarvis.assistant.command.handlers.MusicHandler;
import com.jarvis.assistant.command.handlers.NotificationReadHandler;
import com.jarvis.assistant.command.handlers.AccessibilityHandler;
import com.jarvis.assistant.command.handlers.NoteHandler;
import com.jarvis.assistant.command.handlers.OpenAppHandler;
import com.jarvis.assistant.command.handlers.ReminderHandler;
import com.jarvis.assistant.command.handlers.SettingsPanelHandler;
import com.jarvis.assistant.command.handlers.SmsHandler;
import com.jarvis.assistant.command.handlers.TorchHandler;
import com.jarvis.assistant.command.handlers.VolumeHandler;
import com.jarvis.assistant.command.handlers.WebHandler;
import com.jarvis.assistant.command.handlers.WhatsAppHandler;
import com.jarvis.assistant.util.TextMatcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Matches a spoken/typed phrase against the built-in phone commands and, if
 * one matches, executes it locally — <b>without</b> ever contacting the AI.
 * That is what makes torch / volume / alarms work offline.
 *
 * <p>Order matters: the most specific handlers run first. Anything unmatched
 * falls through to {@code null} and the caller sends the message to Claude.
 */
public class CommandRouter {

    private final List<CommandHandler> handlers = new ArrayList<>();

    public CommandRouter() {
        registerDefaults();
    }

    private void registerDefaults() {
        // Most specific first: "remind me to call mom" must not be eaten by
        // CallHandler, "quick settings" must not open the Settings app, and
        // "read my notifications" must not be treated as an app to launch.
        registerFirst(new NotificationReadHandler());
        registerFirst(new AccessibilityHandler());
        registerFirst(new ReminderHandler());
        registerFirst(new BriefingHandler());
        register(new TorchHandler());
        register(new VolumeHandler());
        register(new BrightnessHandler());
        // Before CallHandler: that handler matches "call " anywhere in the
        // sentence, so "open whatsapp and send call me later to mom" would be
        // dialled as a phone call. This handler only ever claims a sentence
        // that names an app to launch AND carries one of its action verbs —
        // plain "call mom" has no such verb and passes straight through.
        //
        // Also before SmsHandler ("open messenger and message mom hi" contains
        // the word "message") and before OpenAppHandler, which would try to
        // launch an app literally called "messenger and type hello".
        register(new AppTaskHandler());
        register(new CallHandler());
        register(new SmsHandler());
        register(new WhatsAppHandler());
        register(new NoteHandler());
        register(new SettingsPanelHandler());
        register(new AlarmHandler());
        register(new OpenAppHandler());
        register(new WebHandler());
        register(new MusicHandler());
    }

    /** Adds a handler at the front of the chain (highest priority). */
    public void registerFirst(CommandHandler handler) {
        if (handler != null) {
            handlers.add(0, handler);
        }
    }

    /** Adds a handler at the end of the chain (used for phase 4 tools). */
    public void register(CommandHandler handler) {
        if (handler != null) {
            handlers.add(handler);
        }
    }

    /**
     * Runs the chain.
     *
     * @return the first matching result, or {@code null} when nothing
     *         matched (the caller should then ask the AI)
     */
    @Nullable
    public CommandResult route(Context context, String rawText) {
        if (rawText == null || rawText.trim().isEmpty()) {
            return null;
        }
        String normalized = TextMatcher.normalize(rawText);
        for (CommandHandler handler : handlers) {
            CommandResult result = handler.handle(context, rawText, normalized);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public int size() {
        return handlers.size();
    }
}
