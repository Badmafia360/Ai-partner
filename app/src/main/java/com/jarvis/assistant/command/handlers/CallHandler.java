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
 * "call mom", "ring rafi", "ডায়াল করো বাবাকে".
 *
 * <p>Two dangerous permissions, requested one at a time with a friendly
 * explanation each: {@code READ_CONTACTS} (to resolve the name) and
 * {@code CALL_PHONE} (to actually dial).
 */
public class CallHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "call ", "dial ", "ring ", "phone ", "ফোন কর", "ডায়াল", "কল কর"
    };

    private static final String[] STOP = {
            " on ", " at ", " now", " please", " thanks"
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
                    "I need your contacts so I can find who you mean. "
                            + "Nothing is uploaded — it all stays on this phone.");
        }

        int index = normalized.indexOf(trigger);
        String name = normalized.substring(index + trigger.length()).trim();
        for (String stop : STOP) {
            int cut = name.indexOf(stop);
            if (cut > 0) {
                name = name.substring(0, cut).trim();
            }
        }
        if (name.startsWith("to ")) {
            name = name.substring(3).trim();
        }
        if (name.isEmpty()) {
            return CommandResult.of("Who should I call?");
        }

        ContactsLookup.Contact contact = ContactsLookup.find(context, name);
        if (contact == null) {
            return CommandResult.of("I couldn't find anyone called \"" + name + "\".");
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(Manifest.permission.CALL_PHONE,
                    "I need permission to place calls for you.");
        }

        Intent intent = new Intent(Intent.ACTION_CALL,
                ContactsLookup.telUri(contact.phone));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return CommandResult.of("I couldn't dial " + contact.displayName + ".");
        }
        return CommandResult.of("Calling " + contact.displayName + ".");
    }

    /** Kept public so other handlers can share the same tel: URI format. */
    public static Uri telUri(String number) {
        return ContactsLookup.telUri(number);
    }

    /** Small helper reused by the SMS/WhatsApp handlers' keyword lists. */
    static boolean mentions(String text, String... keywords) {
        return TextMatcher.containsAny(text, keywords);
    }
}
