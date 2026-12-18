package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.Intent;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

/**
 * "play music", "play some songs", "গান চালাও" — hands off to whichever music
 * app the owner uses via the standard play-from-search intent.
 */
public class MusicHandler implements CommandHandler {

    private static final String[] PLAY = {
            "play music", "play song", "play some music", "start music",
            "play the music", "গান চালাও", "গান বাজাও", "মিউজিক"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, PLAY)) {
            return null;
        }

        Intent intent = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS,
                        MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return CommandResult.of("I couldn't find a music app to play anything.");
        }
        return CommandResult.of("Playing music.");
    }
}
