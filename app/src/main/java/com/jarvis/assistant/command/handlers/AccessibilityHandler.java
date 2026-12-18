package com.jarvis.assistant.command.handlers;

import android.content.Context;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.service.JarvisAccessibilityService;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Voice control of the phone's UI, through the opt-in AccessibilityService:
 * "go back", "go home", "open recent apps", "turn off screen",
 * "scroll down", "স্ক্রিল করো".
 *
 * <p>If the service isn't enabled we never fail silently — we open the
 * system Accessibility page with a one-line explanation, and the same
 * sentence works again once it's on.
 */
public class AccessibilityHandler implements CommandHandler {

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        String action = matchAction(normalized);
        if (action == null) {
            return null;
        }

        if (!JarvisAccessibilityService.isRunning()) {
            try {
                android.content.Intent intent =
                        new android.content.Intent(
                                android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            } catch (Exception ignored) {
                // Fall through to the text-only explanation below.
            }
            return CommandResult.of("I need the Accessibility service for that. "
                    + "I've opened the page — turn on \"Jarvis\" there, then "
                    + "ask me again.");
        }

        boolean done = JarvisAccessibilityService.performGlobal(action);
        if (!done) {
            return CommandResult.of("I couldn't do that action on this screen.");
        }

        switch (action) {
            case "back":
                return CommandResult.of("Going back.");
            case "home":
                return CommandResult.of("Home.");
            case "recents":
                return CommandResult.of("Recent apps.");
            case "screen_off":
                return CommandResult.of("Screen locked.");
            case "quick_settings":
                return CommandResult.of("Quick settings.");
            case "notifications":
                return CommandResult.of("Notifications.");
            case "scroll_down":
                return CommandResult.of("Scrolled down.");
            case "scroll_up":
                return CommandResult.of("Scrolled up.");
            default:
                return CommandResult.of("Done.");
        }
    }

    /** Maps the phrase to one of the service's action keys, or null. */
    @Nullable
    private static String matchAction(String normalized) {
        if (TextMatcher.containsAny(normalized,
                new String[]{"scroll down", "স্ক্রিল কর", "নিচে"})) {
            return "scroll_down";
        }
        if (TextMatcher.containsAny(normalized, new String[]{"scroll up"})) {
            return "scroll_up";
        }
        if (TextMatcher.containsAny(normalized,
                new String[]{"turn off screen", "lock screen", "screen off",
                        "লক কর", "স্ক্রিন বন্ধ"})) {
            return "screen_off";
        }
        if (TextMatcher.containsAny(normalized,
                new String[]{"quick settings", "notification panel",
                        "open notifications"})) {
            return "notifications";
        }
        if (TextMatcher.containsAny(normalized,
                new String[]{"recent apps", "overview screen"})) {
            return "recents";
        }
        if (TextMatcher.containsAny(normalized,
                new String[]{"go home", "press home", "home screen", "হোম"})) {
            return "home";
        }
        if (TextMatcher.containsAny(normalized,
                new String[]{"go back", "press back", "back কর", "ফিরে যাও"})) {
            return "back";
        }
        return null;
    }
}
