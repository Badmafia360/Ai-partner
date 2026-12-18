package com.jarvis.assistant.command.handlers;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.ContactsLookup;
import com.jarvis.assistant.util.TextMatcher;

/**
 * WhatsApp hand-off: "whatsapp mom I'm on the way".
 *
 * <p>WhatsApp exposes no send API without its SDK, so the supported flow is:
 * resolve the contact, then open WhatsApp's chat picker pre-filled with the
 * message (the user taps Send). {@code READ_CONTACTS} is required to resolve
 * the name; no SMS permission is involved.
 */
public class WhatsAppHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "whatsapp", "whats app", "ভ্হাটসঅ্যাপ", "হোয়াটসঅ্যাপ"
    };

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(Manifest.permission.READ_CONTACTS,
                    "I need your contacts so I can open the right WhatsApp chat. "
                            + "Nothing leaves this phone.");
        }

        String rest = rawText.trim();
        // Drop the leading "whatsapp ..." keyword.
        for (String t : TRIGGER) {
            int idx = rest.toLowerCase(java.util.Locale.ROOT).indexOf(t);
            if (idx >= 0) {
                rest = rest.substring(idx + t.length()).trim();
                break;
            }
        }

        if (rest.isEmpty()) {
            // Just "whatsapp" → open the app's chat list.
            Intent open = context.getPackageManager()
                    .getLaunchIntentForPackage("com.whatsapp");
            if (open == null) {
                open = context.getPackageManager()
                        .getLaunchIntentForPackage("com.whatsapp.w4b");
            }
            if (open == null) {
                return CommandResult.of("WhatsApp doesn't seem to be installed.");
            }
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(open);
            return CommandResult.of("Opening WhatsApp.");
        }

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

        String number = ContactsLookup.digitsOnly(contact.phone);
        if (number.isEmpty()) {
            return CommandResult.of(contact.displayName + " has no usable phone number.");
        }

        // chat?phone=<number>&text=<body>
        String url = "https://wa.me/" + number
                + (body.isEmpty() ? "" : "?text=" + Uri.encode(body));
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return CommandResult.of("I couldn't open WhatsApp on this phone.");
        }
        return CommandResult.of(body.isEmpty()
                ? "Opening WhatsApp chat with " + contact.displayName + "."
                : "Opening WhatsApp — press send to deliver your message to "
                        + contact.displayName + ".");
    }
}
