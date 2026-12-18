package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Screen brightness by voice: "brightness 40", "screen dim", "স্ক্রিন উজ্জ্বল করো".
 *
 * <p>Brightness is a <em>special access</em> rather than a normal runtime
 * permission, so instead of a dialog we open the system "modify system
 * settings" page for this app and ask the user to flip it on.
 */
public class BrightnessHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "brightness", "screen bright", "screen dim", "উজ্জ্বল", "স্ক্রিন", "ডিম"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }

        if (!Settings.System.canWrite(context)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
            } catch (Exception ignored) {
                return CommandResult.of("I can't open the screen-brightness "
                        + "permission page on this phone.");
            }
            return CommandResult.of("Tap \"Allow\" on that page, then ask me again — "
                    + "it's a one-time thing.");
        }

        int percent = TextMatcher.extractNumber(normalized, -1);
        if (percent < 0) {
            if (TextMatcher.containsAny(normalized, new String[]{"dim", "low", "kome", "কম", "কমাও"})) {
                percent = 20;
            } else if (TextMatcher.containsAny(normalized, new String[]{"bright", "max",
                    "high", "full", "বেশি", "সর্বোচ্চ"})) {
                percent = 100;
            }
        }
        if (percent < 0) {
            return CommandResult.of("Tell me a level, like \"brightness 40\".");
        }

        int bounded = Math.max(1, Math.min(100, percent));
        int value = Math.round(255 * bounded / 100f);

        try {
            android.provider.Settings.System.putInt(
                    context.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            android.provider.Settings.System.putInt(
                    context.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS,
                    value);
        } catch (Exception e) {
            return CommandResult.of("I couldn't change the brightness on this device.");
        }
        return CommandResult.of("Brightness set to " + bounded + " percent.");
    }
}
