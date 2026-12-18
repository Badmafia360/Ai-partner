package com.jarvis.assistant.command.handlers;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.automation.AppResolver;
import com.jarvis.assistant.automation.AppTask;
import com.jarvis.assistant.automation.AppTaskRunner;
import com.jarvis.assistant.automation.Step;
import com.jarvis.assistant.automation.TaskParser;
import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.service.JarvisAccessibilityService;
import com.jarvis.assistant.util.ContactsLookup;

/**
 * "open messenger and type I'm late", "open whatsapp and send hi to mom",
 * "open youtube and search for cats".
 *
 * <p>This is the offline router's most ambitious handler. It decides the
 * sentence's shape with {@link TaskParser} (pure strings), resolves the app
 * and the contact (Android), then builds a short {@link AppTask} and hands it
 * to {@link AppTaskRunner} — which places the text and presses the button by
 * reading the target app's view tree through the accessibility service.
 *
 * <p><b>What it refuses to do.</b> It cannot pick a person inside an
 * arbitrary app. Only WhatsApp has a public deep link that addresses a
 * contact by phone number and prefills the box, so only WhatsApp gets a
 * one-tap end-to-end send. For any other app with a recipient it opens the
 * app and says so plainly, rather than typing into whichever conversation
 * happens to be on screen.
 */
public class AppTaskHandler implements CommandHandler {

    private static final String[] SEARCH_HINTS = {"search", "সার্চ"};
    private static final String[] SEARCH_LABELS = {"search", "সার্চ", "go"};
    private static final String[] SEND_LABELS = {
            "send", "পাঠান", "send message", "send message to"
    };

    // ------------------------------------------------------------ handle

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        TaskParser.Parsed parsed = TaskParser.parse(normalized);
        if (parsed == null) {
            return null;
        }
        if (parsed.decline != null) {
            return CommandResult.of(parsed.decline);
        }

        // The text to type comes from what the owner actually said, not from
        // the lower-cased normalised copy.
        TaskParser.Payload payload = TaskParser.extractPayload(rawText, parsed);

        boolean needsContact = parsed.style == TaskParser.Style.TELL
                || (parsed.style == TaskParser.Style.SEND
                && payload.name != null);
        if (needsContact && ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(Manifest.permission.READ_CONTACTS,
                    "I need your contacts so I know who to send it to. "
                            + "Everything stays on this phone.");
        }

        String recipient = payload.name;
        String text = payload.text;
        if (parsed.style == TaskParser.Style.TELL && payload.name != null) {
            // "tell mom I'm going to the office": the first word usually is
            // the person, but when it isn't a contact and the phrase after
            // " to " is, believe the phrase.
            if (ContactsLookup.find(context, payload.name) == null
                    && payload.altName != null
                    && ContactsLookup.find(context, payload.altName) != null) {
                recipient = payload.altName;
                text = payload.altText;
            }
        }

        if (parsed.style != TaskParser.Style.SEARCH && text.trim().isEmpty()) {
            return CommandResult.of("What should I say? Try \"open whatsapp "
                    + "and tell mom I'm running late\".");
        }

        AppResolver.Hit hit = resolveApp(context, parsed.app);
        if (hit == null) {
            return CommandResult.of(
                    "I couldn't find an app called \"" + parsed.app + "\".");
        }

        // WhatsApp is the one app we can address a person inside.
        if (recipient != null && !text.trim().isEmpty()
                && isWhatsApp(hit.packageName)) {
            return whatsappSend(context, hit, recipient, text.trim());
        }

        // Everything else needs the accessibility service to read the screen.
        if (!JarvisAccessibilityService.isRunning()) {
            openAccessibilitySettings(context);
            return CommandResult.of("I need the Accessibility service to work "
                    + "inside " + hit.label + ". I've opened the page — turn on "
                    + "\"Jarvis\" there, then ask me again.");
        }

        if (recipient != null) {
            // Honest refusal: we can launch an app, we cannot choose a
            // conversation inside it for you.
            if (launch(context, hit.packageName)) {
                return CommandResult.of("I opened " + hit.label
                        + ", but I can't pick the person for you — open the "
                        + "right chat, then say \"type " + text + "\".");
            }
            return CommandResult.of("I couldn't open " + hit.label + ".");
        }

        Intent launchIntent = AppResolver.launcherIntent(context, hit.packageName);
        if (launchIntent == null) {
            return CommandResult.of(
                    hit.label + " doesn't seem to be installed after all.");
        }

        AppTask.Builder task = AppTask.of(hit.packageName, hit.label, launchIntent);
        String line;
        switch (parsed.style) {
            case SEARCH: {
                String query = text.trim();
                task.then(Step.reveal(SEARCH_HINTS))
                    .then(Step.type(query))
                    .then(Step.tap(false, SEARCH_LABELS))
                    .success("I typed \"" + query + "\" into " + hit.label
                            + "'s search box.");
                line = "Searching " + hit.label + " for \"" + query + "\".";
                break;
            }
            case SEND: {
                task.then(Step.type(text.trim()))
                    .then(Step.tap(true, SEND_LABELS))
                    .success("Typed your message and pressed send in "
                            + hit.label + ".");
                line = "Typing your message in " + hit.label
                        + " and pressing send.";
                break;
            }
            default: {
                // "type …" — put the text on screen, do not presume to send it.
                task.then(Step.type(text.trim()))
                    .success("Typed it into " + hit.label + ".");
                line = "Typing into " + hit.label + ".";
                break;
            }
        }
        task.listener(new SpeakWhenDone());

        AppTaskRunner.get().start(context, task.build());
        return CommandResult.of(line);
    }

    // -------------------------------------------------------- WhatsApp

    /**
     * The only end-to-end send available: {@code wa.me} opens the exact chat
     * for a phone number with the text already in the box, so all that is
     * left for the accessibility service to do is press Send.
     */
    private CommandResult whatsappSend(Context context, AppResolver.Hit hit,
                                       String recipientName, String body) {
        ContactsLookup.Contact contact =
                ContactsLookup.find(context, recipientName);
        if (contact == null) {
            return CommandResult.of(
                    "I couldn't find anyone called \"" + recipientName + "\".");
        }
        String number = ContactsLookup.digitsOnly(contact.phone);
        if (number.isEmpty()) {
            return CommandResult.of(
                    contact.displayName + " has no usable phone number.");
        }

        String url = "https://wa.me/" + number + "?text=" + Uri.encode(body);
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        if (!JarvisAccessibilityService.isRunning()) {
            // Degraded but useful: the chat opens with the text already in
            // it and the human taps send — what the app did before this
            // feature existed.
            try {
                context.startActivity(intent);
            } catch (Exception e) {
                return CommandResult.of("I couldn't open WhatsApp on this phone.");
            }
            return CommandResult.of("Opening WhatsApp with your message to "
                    + contact.displayName + " — press send.");
        }

        AppTask task = AppTask.of(hit.packageName, hit.label, intent)
                .then(Step.tap(true, SEND_LABELS))
                .success("Sent your message to " + contact.displayName + ".")
                .failure("I opened the chat with " + contact.displayName
                        + " and typed your message, but couldn't find the Send "
                        + "button — it's in the box, press send.")
                .listener(new SpeakWhenDone())
                .build();
        AppTaskRunner.get().start(context, task);

        return CommandResult.of(
                "Sending your message to " + contact.displayName + ".");
    }

    // ---------------------------------------------------------- helpers

    /**
     * Resolves the named app, allowing the owner to offer a choice:
     * <b>"open messenger or whatsapp and …"</b> is how people actually phrase
     * this, and a literal lookup of {@code "messenger or whatsapp"} finds
     * nothing. Candidates are tried in the order they were spoken, so the
     * first named app wins when both are installed.
     */
    @Nullable
    private static AppResolver.Hit resolveApp(Context context, String app) {
        String[] parts = app.split("\\s+or\\s+");
        if (parts.length > 1) {
            for (String part : parts) {
                String trimmed = part.trim();
                if (trimmed.length() < 2) {
                    continue;
                }
                AppResolver.Hit hit = AppResolver.resolve(context, trimmed);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return AppResolver.resolve(context, app);
    }

    private static boolean isWhatsApp(String packageName) {
        return packageName != null && packageName.startsWith("com.whatsapp");
    }

    private boolean launch(Context context, String packageName) {
        Intent intent = AppResolver.launcherIntent(context, packageName);
        if (intent == null) {
            return false;
        }
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void openAccessibilitySettings(Context context) {
        try {
            context.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {
            // The spoken explanation still goes out.
        }
    }

    /**
     * Reports the outcome <i>after</i> the command has already returned — by
     * then the target app owns the screen, so a toast is the only thing the
     * owner can see, and the spoken line is what makes it an assistant.
     */
    private static final class SpeakWhenDone implements AppTask.Listener {
        @Override
        public void onFinish(boolean success, String message) {
            try {
                Toast.makeText(
                        com.jarvis.assistant.di.ServiceLocator.applicationContext(),
                        message,
                        success ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {
                // A failing toast must never take the runner down with it.
            }
            try {
                com.jarvis.assistant.di.ServiceLocator.get().tts().speak(message);
            } catch (Exception ignored) {
                // TTS may be off or not yet up; the toast already showed.
            }
        }
    }
}
