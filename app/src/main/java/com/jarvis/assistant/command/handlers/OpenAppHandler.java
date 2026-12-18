package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

import java.util.List;

/**
 * "open youtube", "launch chrome", "গুগল চালাও".
 *
 * <p>Only the launcher intent of installed apps is queried, so
 * {@code QUERY_ALL_PACKAGES} (which app stores reject) is not needed.
 */
public class OpenAppHandler implements CommandHandler {

    private static final String[] TRIGGERS = {
            "open ", "launch ", "start ", "run ", "খোলো ", "খুলে ", "চালাও ", "চালু কর"
    };

    /** Phrases that clearly belong to another handler or to the AI. */
    private static final String[] EXCLUSIONS = {
            "settings", "wifi", "wi-fi", "bluetooth", "alarm", "timer",
            "web", "search", "torch", "flashlight",
            "volume", "brightness", "call ", "sms ", "whatsapp"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        String trigger = findTrigger(normalized);
        if (trigger == null) {
            return null;
        }
        if (TextMatcher.containsAny(normalized, EXCLUSIONS)) {
            return null;
        }

        int index = normalized.indexOf(trigger);
        String target = normalized.substring(index + trigger.length()).trim();
        // Strip a leading article.
        if (target.startsWith("the ")) {
            target = target.substring(4).trim();
        }
        if (target.isEmpty() || target.length() < 2) {
            return null;
        }
        // A domain ("youtube.com") is a website, not an app name — leave it
        // for WebHandler.
        if (target.contains(".")) {
            return null;
        }

        PackageManager pm = context.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> apps = pm.queryIntentActivities(launcher,
                PackageManager.MATCH_DEFAULT_ONLY);
        if (apps == null || apps.isEmpty()) {
            return null;
        }

        String bestPackage = null;
        String bestLabel = null;
        for (ResolveInfo info : apps) {
            String label = String.valueOf(info.loadLabel(pm)).toLowerCase();
            String pkg = info.activityInfo != null ? info.activityInfo.packageName : "";
            if (label.contains(target) || pkg.toLowerCase().contains(target)) {
                bestPackage = pkg;
                bestLabel = String.valueOf(info.loadLabel(pm));
                break;
            }
        }

        if (bestPackage == null) {
            return CommandResult.of("I couldn't find an app called \"" + target + "\".");
        }

        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        intent.setPackage(bestPackage);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return CommandResult.of("I couldn't open " + bestLabel + ".");
        }
        return CommandResult.of("Opening " + bestLabel + ".");
    }

    @Nullable
    private static String findTrigger(String normalized) {
        for (String t : TRIGGERS) {
            if (normalized.startsWith(t) || normalized.contains(" " + t)) {
                return t;
            }
        }
        return null;
    }
}
