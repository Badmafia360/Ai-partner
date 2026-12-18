package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Opens the relevant system Settings panel: Wi-Fi, Bluetooth, Sound,
 * Display, Battery, Apps or Settings itself.
 */
public class SettingsPanelHandler implements CommandHandler {

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        Intent intent = null;
        String label = null;

        if (TextMatcher.containsAny(normalized,
                new String[]{"wi-fi", "wifi", "ওয়াই ফাই", "ওয়াইফাই", "internet",
                        "network", "নেটওয়ার্ক"})) {
            intent = new Intent(Settings.ACTION_WIFI_SETTINGS);
            label = "Wi-Fi settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"bluetooth", "ব্লুটুথ"})) {
            intent = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            label = "Bluetooth settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"sound", "audio", "শব্দ", "সাউন্ড"})) {
            intent = new Intent(Settings.ACTION_SOUND_SETTINGS);
            label = "Sound settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"display", "screen settings", "ডিসপ্লে"})) {
            intent = new Intent(Settings.ACTION_DISPLAY_SETTINGS);
            label = "Display settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"battery", "ব্যাটারি"})) {
            intent = new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS);
            label = "Battery settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"location", "gps", "লোকেশন"})) {
            intent = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            label = "Location settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"app settings", "application settings",
                        "installed apps", "অ্যাপ"})) {
            intent = new Intent(Settings.ACTION_APPLICATION_SETTINGS);
            label = "App settings";
        } else if (TextMatcher.containsAny(normalized,
                new String[]{"settings", "setting", "সেটিং", "সেটিংস"})) {
            intent = new Intent(Settings.ACTION_SETTINGS);
            label = "Settings";
        }

        if (intent == null) {
            return null;
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return CommandResult.of("I couldn't open " + label + " on this phone.");
        }
        return CommandResult.of("Opening " + label + ".");
    }
}
