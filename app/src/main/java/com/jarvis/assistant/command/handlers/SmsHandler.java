package com.jarvis.assistant.command.handlers;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.telephony.SmsManager;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.ContactsLookup;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Sends an SMS without leaving the app:
 * "text mom I'm late", "sms rafi 5 minutes", "বাবাকে মেসেজ পাঠাও".
 *
 * <p>Permissions are asked for one at a time with a plain-language reason:
 * {@code READ_CONTACTS} to resolve the name, then {@code SEND_SMS} to send.
 * The message body is everything after the name — the user's words are never
 * rewritten by a local rule.
 */
public class SmsHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "text ", "sms ", "send sms", "send text", "message ",
            "মেসেজ", "বার্তা", "পাঠাও", "টেক্সট"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        String trigger = null;
        for (String t : TRIGGER) {
            if (normalized.contains(t)) {
                trigger = t;
                break;
            }
        }
        if (trigger == null) {
            return null;
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(Manifest.permission.READ_CONTACTS,
                    "I need your contacts so I know who to message. "
                            + "Everything stays on this phone.");
        }

        int index = normalized.indexOf(trigger);
        String rest = rawText.substring(
                Math.min(rawText.length(),
                        indexOfIgnoreCase(rawText, trigger))).trim();
        if (rest.isEmpty()) {
            return CommandResult.of("Who should I message, and what should I say?");
        }

        // First token = the person, the rest = the message body.
        int space = rest.indexOf(' ');
        String name;
        String body;
        if (space < 0) {
            name = rest;
            body = "";
        } else {
            name = rest.substring(0, space);
            body = rest.substring(space + 1).trim();
        }

        ContactsLookup.Contact contact = ContactsLookup.find(context, name);
        if (contact == null) {
            return CommandResult.of("I couldn't find anyone called \"" + name + "\".");
        }
        if (body.isEmpty()) {
            return CommandResult.of("What should I say to " + contact.displayName + "?");
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(Manifest.permission.SEND_SMS,
                    "I need permission to send SMS messages for you.");
        }

        try {
            SmsManager manager = SmsManager.getDefault();
            manager.sendTextMessage(contact.phone, null, body, null, null);
        } catch (Exception e) {
            return CommandResult.of("I couldn't send that message on this phone.");
        }
        return CommandResult.of("Message sent to " + contact.displayName + ".");
    }

    /** Case-insensitive indexOf for the trigger inside the raw text. */
    private static int indexOfIgnoreCase(String haystack, String needle) {
        int idx = haystack.toLowerCase(java.util.Locale.ROOT)
                .indexOf(needle.toLowerCase(java.util.Locale.ROOT));
        return idx < 0 ? haystack.length() : idx;
    }
}
