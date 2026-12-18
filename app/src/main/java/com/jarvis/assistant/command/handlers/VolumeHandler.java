package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.media.AudioManager;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Media volume: set a number, nudge up/down, mute/unmute.
 * Wording: "volume 40", "ভলিউম কমাও", "turn volume down", "mute".
 */
public class VolumeHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "volume", "ভলিউম", "শব্দ", "sound level", "sound up", "sound down",
            "mute", "unmute", "সাউন্ড"
    };

    private static final String[] MUTED = {"mute", "স্তব্ধ", "নীরব"};

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }

        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) {
            return CommandResult.of("I couldn't reach the volume controls.");
        }

        int stream = AudioManager.STREAM_MUSIC;
        int max = audio.getStreamMaxVolume(stream);
        int current = audio.getStreamVolume(stream);

        if (TextMatcher.containsAny(normalized, new String[]{"unmute", "মিটে যাও"})) {
            audio.setStreamMute(stream, false);
            return CommandResult.of("Sound on.");
        }

        if (TextMatcher.containsAny(normalized, MUTED)) {
            audio.setStreamMute(stream, true);
            return CommandResult.of("Muted.");
        }

        // Explicit number: "volume 40" (treated as 40%)
        if (containsSetWord(normalized) || hasNumber(normalized)) {
            int percent = TextMatcher.extractNumber(normalized, -1);
            if (percent >= 0) {
                int level = (int) Math.round(max * Math.min(percent, 100) / 100.0);
                audio.setStreamVolume(stream, level, 0);
                return CommandResult.of("Volume set to " + Math.min(percent, 100) + " percent.");
            }
        }

        if (TextMatcher.containsAny(normalized, new String[]{"up", "increase", "raise",
                "beshi", "বাড়া", "বাড়াও"})) {
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0);
            int now = audio.getStreamVolume(stream);
            return CommandResult.of("Volume up — " + now + " of " + max + ".");
        }

        if (TextMatcher.containsAny(normalized, new String[]{"down", "decrease", "lower",
                "kome", "কম", "কমাও"})) {
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0);
            int now = audio.getStreamVolume(stream);
            return CommandResult.of("Volume down — " + now + " of " + max + ".");
        }

        return CommandResult.of("Volume is at " + current + " of " + max + ".");
    }

    private static boolean containsSetWord(String normalized) {
        return TextMatcher.containsAny(normalized, new String[]{
                "set", "put", "on", "to", "=", "সেট", "কর"
        });
    }

    private static boolean hasNumber(String normalized) {
        for (int i = 0; i < normalized.length(); i++) {
            if (Character.isDigit(normalized.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
