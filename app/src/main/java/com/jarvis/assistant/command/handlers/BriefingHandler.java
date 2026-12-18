package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.ui.briefing.BriefingActivity;
import com.jarvis.assistant.util.TextMatcher;

/**
 * "brief me", "what's my day looking like", "আজকের ব্রিফিং" — opens the
 * briefing screen, which assembles weather, upcoming reminders, to-dos and
 * today's calendar events (all of that needs a moment of network/db work, so
 * it happens in the screen rather than inline here).
 */
public class BriefingHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "brief me", "my briefing", "daily briefing", "morning briefing",
            "briefing", "brief", "my day", "today's plan", "todays plan",
            "আজকের ব্রিফিং", "আজকের খবর", "আজকের পরিকল্পনা", "ব্রিফিং"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }
        Intent intent = new Intent(context, BriefingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return CommandResult.of("I couldn't open the briefing right now.");
        }
        return CommandResult.of("Here's your briefing.");
    }
}
