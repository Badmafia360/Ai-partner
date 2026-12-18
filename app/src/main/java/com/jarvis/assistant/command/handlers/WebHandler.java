package com.jarvis.assistant.command.handlers;

import android.content.ActivityNotFoundException;import android.content.Context;
import android.content.Intent;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Opening websites and running a web search:
 * "open youtube.com", "go to github.com", "google how to cook rice",
 * "খুঁজে দেখো ঢাকার আবহাওয়া".
 */
public class WebHandler implements CommandHandler {

    private static final String[] SEARCH_TRIGGER = {
            "search", "google", "bing", "look up", "find out",
            "খুঁজ", "খোঁজ", "সার্চ", "গুগল"
    };

    private static final String[] OPEN_TRIGGER = {
            "open", "visit", "go to", "browse", "খোল", "যাও"
    };

    private static final String[] TOP_LEVEL_DOMAINS = {
            ".com", ".org", ".net", ".io", ".co", ".app", ".dev", ".bd",
            ".info", ".me", ".tv", ".xyz", ".edu", ".gov", ".uk", ".us"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        String domain = findDomain(normalized);
        if (domain != null && TextMatcher.containsAny(normalized, OPEN_TRIGGER)) {
            String url = domain.startsWith("http") ? domain : "https://" + domain;
            Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                return CommandResult.of("Opening " + domain + ".");
            } catch (ActivityNotFoundException e) {
                return CommandResult.of("No browser is installed on this phone.");
            }
        }

        if (TextMatcher.containsAny(normalized, SEARCH_TRIGGER)) {
            String query = stripTrigger(normalized);
            if (query.isEmpty()) {
                return CommandResult.of("What should I search for?");
            }
            // A plain https:// search URL is understood by every browser and
            // by the system's default search handler.
            Intent intent = new Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://www.google.com/search?q="
                            + android.net.Uri.encode(query)));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                return CommandResult.of("Searching the web for " + query + ".");
            } catch (ActivityNotFoundException e) {
                return CommandResult.of("I couldn't open a browser on this phone.");
            }
        }

        return null;
    }

    /** Finds the first "something.tld" token in the text. */
    @Nullable
    private static String findDomain(String normalized) {
        for (String token : normalized.split("[^a-z0-9./:-]+")) {
            if (token.length() < 5) {
                continue;
            }
            for (String tld : TOP_LEVEL_DOMAINS) {
                if (token.endsWith(tld) && token.contains(".")) {
                    return token;
                }
            }
        }
        return null;
    }

    /** Removes the leading search keyword so only the query is left. */
    private static String stripTrigger(String normalized) {
        String query = normalized;
        for (String trigger : SEARCH_TRIGGER) {
            int idx = query.indexOf(trigger);
            if (idx >= 0) {
                query = query.substring(idx + trigger.length());
                break;
            }
        }
        for (String junk : new String[]{"for", "about", "the", "me", "র"} ) {
            if (query.startsWith(junk + " ")) {
                query = query.substring(junk.length() + 1);
            }
        }
        return query.trim();
    }
}
