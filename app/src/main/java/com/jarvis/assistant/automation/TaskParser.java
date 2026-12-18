package com.jarvis.assistant.automation;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Turns a spoken sentence into "which app, what kind of action" — and pulls
 * the text to type back out of the owner's <b>original</b> words.
 *
 * <p>Pure string work: no {@code Context}, no package manager, no contacts.
 * That is deliberate. This is the piece that decides whether a sentence
 * belongs to this feature at all, and every one of its branches is really a
 * way of <i>not</i> stealing a phrase that belongs to another handler —
 * "send it to mom" must stay an SMS, "open youtube" must stay a plain launch,
 * "type your password" must never be treated as a command to type anything.
 * Those are exactly the cases worth testing without a phone in the way.
 *
 * <p>Two inputs are used for two different jobs, and the split matters:
 *
 * <ul>
 *   <li>{@code normalized} — lower-cased, whitespace-collapsed. Used for
 *       <b>matching</b>, because that is what makes "Open   Messenger!" and
 *       "open messenger" look alike.</li>
 *   <li>{@code rawText} — untouched. Used for <b>extraction</b>, because the
 *       text that ends up in the message box must keep the owner's
 *       capitalisation: {@code TextMatcher.normalize} lower-cases
 *       everything, and silently typing {@code "hello i'm late"} when they
 *       said {@code "Hello I'm late"} is a wrongness nobody notices until
 *       someone reads it back.</li>
 * </ul>
 */
public final class TaskParser {

    /** What kind of action the sentence asked for. */
    public enum Style { SEARCH, SEND, TELL, TYPE }

    /** Leading words that mean "this sentence is about launching an app". */
    private static final String[] OPEN_TRIGGERS = {
            "open ", "launch ", "start ", "run ",
            "খোলো ", "খুলে ", "চালাও ", "চালু কর "
    };

    /** Filler peeled off the front before looking for the trigger. */
    private static final String[] POLITE = {
            "please ", "pls ", "could you ", "can you ",
            "jarvis ", "hey jarvis ", "জারভিস "
    };

    /**
     * Action verbs. The <b>earliest</b> occurrence wins, because everything
     * before it is the app name; within the array the longer phrase comes
     * first so {@code "search for "} is preferred to {@code "search "} when
     * both match at the same index.
     */
    private static final String[] VERBS = {
            "search for ", "search ", "type ", "write ", "enter ",
            "send ", "post ", "tell ", "say ", "message ",
            "সার্চ করো ", "সার্চ কর ", "সার্চ ",
            "টাইপ করো ", "টাইপ কর ", "টাইপ ",
            "লিখো ", "লেখো ", "পাঠান "
    };

    private static final String[] SEARCH_VERBS = {
            "search for ", "search ", "সার্চ করো ", "সার্চ কর ", "সার্চ "
    };

    /** Payload is {@code <message>} and maybe {@code to <who>}. */
    private static final String[] SEND_VERBS = {"send ", "post ", "পাঠান "};

    /** Payload starts with <b>who</b>, then what to say. */
    private static final String[] TELL_VERBS = {"tell ", "say ", "message "};

    /**
     * Trailing instructions that mean "and actually send it", longest first.
     * Matched only against a {@link #Style#TYPE} payload, and only when
     * something is left after removing them.
     */
    private static final String[] SEND_TAILS = {
            " and send it", " and send that", " and send", " and submit",
            " এবং পাঠাও", " আর পাঠাও", " এবং পাঠান", " পাঠিয়ে দাও"
    };

    /**
     * "…on messenger" / "…মেসেঞ্জার এ". English postpositions come
     * <i>before</i> the app name, Bangla ones <i>after</i> it, so
     * {@link #splitTrailingApp} handles the two shapes separately.
     */
    private static final String[] ON_MARKS = {" on ", " in "};
    private static final String[] BANGLA_SUFFIXES = {" এ", " তে", " এর"};

    /** Separators that can sit between the app name and the verb. */
    private static final String[] SEPARATORS = {" and ", " then ", " তারপর "};

    private TaskParser() {
    }

    // ------------------------------------------------------------- model

    /** The shape of a sentence this feature can act on. */
    public static final class Parsed {
        /** App name as spoken, minus trigger and separator. */
        public final String app;
        public final Style style;
        /** The matched verb, used to re-cut {@code rawText} at the same spot. */
        public final String verb;
        /** True when the app was the <i>tail</i> of the sentence. */
        public final boolean suffixApp;
        /** Non-null: reply with this instead of running anything. */
        public final String decline;
        /**
         * Trailing words to strip from the payload — "…and send", which turns
         * a plain <i>type</i> into a <i>send</i>. {@code null} when there is
         * nothing to drop. Kept on the parsed shape so {@link #extractPayload}
         * makes the identical cut on the owner's original words; stripping in
         * only one place would type the instruction back at them.
         */
        @Nullable
        public final String dropTail;

        Parsed(String app, Style style, String verb, boolean suffixApp,
               String decline) {
            this(app, style, verb, suffixApp, decline, null);
        }

        Parsed(String app, Style style, String verb, boolean suffixApp,
               String decline, @Nullable String dropTail) {
            this.app = app;
            this.style = style;
            this.verb = verb;
            this.suffixApp = suffixApp;
            this.decline = decline;
            this.dropTail = dropTail;
        }
    }

    /** Who and what, pulled out of the owner's own words. */
    public static final class Payload {
        /** Recipient candidate, or {@code null} when none was given. */
        public final String name;
        public final String text;
        /** Second reading of the sentence ("say hi to mom"), if any. */
        public final String altName;
        public final String altText;

        Payload(String name, String text, String altName, String altText) {
            this.name = name;
            this.text = text;
            this.altName = altName;
            this.altText = altText;
        }
    }

    // ------------------------------------------------------------ parse

    /**
     * Decides whether {@code normalized} describes an app task.
     *
     * @return the parsed shape, or {@code null} when the sentence is not ours
     */
    @Nullable
    public static Parsed parse(String normalized) {
        if (normalized == null || normalized.length() < 5) {
            return null;
        }

        // Gate 1 — is this sentence about launching an app at all?
        String lead = stripLeading(normalized);
        boolean hasTrigger = !stripTrigger(lead).equals(lead);

        // Probe with a trailing space so a verb that ends the sentence
        // ("open whatsapp and send") still matches — otherwise it would fall
        // through to OpenAppHandler and be reported as an app that does not
        // exist.
        String probe = normalized.endsWith(" ") ? normalized : normalized + " ";

        String verb = null;
        int verbAt = -1;
        for (String candidate : VERBS) {
            int at = probe.indexOf(candidate);
            if (at >= 0 && (verbAt < 0 || at < verbAt)) {
                verbAt = at;
                verb = candidate;
            }
        }
        if (verbAt < 0) {
            return null; // nothing to do
        }
        String payload = probe.substring(verbAt + verb.length()).trim();

        Style style = isVerb(verb, SEARCH_VERBS) ? Style.SEARCH
                : isVerb(verb, TELL_VERBS) ? Style.TELL
                : isVerb(verb, SEND_VERBS) ? Style.SEND
                : Style.TYPE;

        if (payload.isEmpty()) {
            // A verb with nothing after it. Only claim the sentence when an
            // app was actually named — "run a search" must keep falling
            // through to WebHandler rather than being asked what to search.
            String head = stripSeparator(
                    stripTrigger(stripLeading(normalized.substring(0, verbAt))));
            if (head.length() < 2) {
                return null;
            }
            return new Parsed(head, style, verb, false, emptyPayloadMessage(style));
        }

        // Gate 2 — can we name the app?
        String beforeVerb = normalized.substring(0, verbAt);
        boolean separator = containsAny(beforeVerb, SEPARATORS);
        String fromHead = stripSeparator(stripTrigger(stripLeading(beforeVerb)));

        String app;
        String body;
        boolean suffixApp = false;

        if (fromHead.length() >= 2 && (hasTrigger || separator)) {
            app = fromHead;
            body = payload;
        } else {
            AppAndBody split = splitTrailingApp(payload);
            if (split == null) {
                return null;
            }
            app = split.app;
            body = split.body;
            suffixApp = true;
        }
        app = app.replaceAll("\\.$", "").trim();
        if (app.length() < 2 || app.contains(".")) {
            return null; // too short, or a domain — that is WebHandler's job
        }

        // Gate 3 — something has to actually be typed.
        String dropTail = null;
        if (style == Style.TYPE) {
            // "…and type hi and send" — the owner asked for a send, so treat
            // it as one rather than dutifully typing the word "send".
            dropTail = matchSendTail(body);
            if (dropTail != null) {
                body = body.substring(0, body.length() - dropTail.length())
                        .trim();
                style = Style.SEND;
            }
        }

        if (style != Style.SEARCH && body.trim().isEmpty()) {
            return new Parsed(app, style, verb, suffixApp,
                    emptyPayloadMessage(style));
        }
        return new Parsed(app, style, verb, suffixApp, null, dropTail);
    }

    /**
     * Trailing "go on and send it" style instructions, longest first.
     *
     * @return the exact slice to drop, or {@code null}
     */
    @Nullable
    private static String matchSendTail(String body) {
        String lower = body.toLowerCase(Locale.ROOT);
        for (String tail : SEND_TAILS) {
            if (lower.endsWith(tail) && body.length() > tail.length()) {
                return body.substring(body.length() - tail.length());
            }
        }
        return null;
    }

    private static String emptyPayloadMessage(Style style) {
        if (style == Style.SEARCH) {
            return "What should I search for? Try \"open youtube and search "
                    + "for lofi\".";
        }
        if (style == Style.TYPE) {
            return "What should I type? Try \"open messenger and type "
                    + "I'm on my way\".";
        }
        return "What should I send? Try \"open whatsapp and send "
                + "I'm running late to mom\".";
    }

    /**
     * Splits {@code "the report on messenger"} and
     * {@code "রিপোর্ট মেসেঞ্জার এ"} into app + body.
     *
     * @return {@code null} when no trailing app marker is present
     */
    @Nullable
    private static AppAndBody splitTrailingApp(String payload) {
        for (String mark : ON_MARKS) {
            int at = payload.lastIndexOf(mark);
            if (at >= 0) {
                String app = payload.substring(at + mark.length()).trim();
                if (!app.isEmpty()) {
                    return new AppAndBody(app, payload.substring(0, at).trim());
                }
            }
        }
        // Bangla postpositions trail the noun: "<body> <app> এ".
        for (String suffix : BANGLA_SUFFIXES) {
            if (!payload.endsWith(suffix)
                    || payload.length() <= suffix.length()) {
                continue;
            }
            String cut = payload.substring(0, payload.length() - suffix.length())
                    .trim();
            int space = cut.lastIndexOf(' ');
            if (space > 0) {
                return new AppAndBody(cut.substring(space + 1),
                        cut.substring(0, space).trim());
            }
        }
        return null;
    }

    private static final class AppAndBody {
        final String app;
        final String body;

        AppAndBody(String app, String body) {
            this.app = app;
            this.body = body;
        }
    }

    // ------------------------------------------------------- extraction

    /**
     * Re-cuts {@code rawText} at the verb {@link #parse} found, preserving
     * the owner's capitalisation and whatever the normaliser folded away.
     */
    public static Payload extractPayload(String rawText, Parsed parsed) {
        if (rawText == null || parsed == null) {
            return new Payload(null, "", null, null);
        }
        String lower = rawText.toLowerCase(Locale.ROOT);
        int at = lower.indexOf(parsed.verb);
        String rest = at >= 0
                ? rawText.substring(at + parsed.verb.length())
                : rawText;
        rest = rest.trim();

        if (parsed.suffixApp) {
            // The same cut as the parse, just on the un-normalised text.
            for (String mark : ON_MARKS) {
                int cut = rest.toLowerCase(Locale.ROOT).lastIndexOf(mark);
                if (cut >= 0) {
                    String tail = rest.substring(cut + mark.length()).trim();
                    if (!tail.isEmpty()) {
                        rest = rest.substring(0, cut).trim();
                        break;
                    }
                }
            }
        }

        if (parsed.dropTail != null) {
            // The same drop the parse made, on the un-normalised text.
            // Skipping it would type the owner's own instruction back at them
            // ("... and send" would become part of the message).
            String tailLower = parsed.dropTail.toLowerCase(Locale.ROOT);
            if (rest.toLowerCase(Locale.ROOT).endsWith(tailLower)
                    && rest.length() > tailLower.length()) {
                rest = rest.substring(
                        0, rest.length() - parsed.dropTail.length()).trim();
            }
        }

        if (parsed.style == Style.SEARCH || parsed.style == Style.TYPE) {
            return new Payload(null, rest, null, null);
        }

        int to = rest.toLowerCase(Locale.ROOT).lastIndexOf(" to ");
        if (parsed.style == Style.SEND) {
            if (to >= 0) {
                return new Payload(rest.substring(to + 4).trim(),
                        rest.substring(0, to).trim(), null, null);
            }
            return new Payload(null, rest, null, null);
        }

        // TELL: first word is the person, unless " to " offers a better one.
        int space = rest.indexOf(' ');
        String first = space < 0 ? rest : rest.substring(0, space).trim();
        String after = space < 0 ? "" : rest.substring(space + 1).trim();
        String altName = to >= 0 ? rest.substring(to + 4).trim() : null;
        String altText = to >= 0 ? rest.substring(0, to).trim() : null;
        return new Payload(first, after, altName, altText);
    }

    // ---------------------------------------------------------- helpers

    private static boolean containsAny(String text, String[] needles) {
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVerb(String verb, String[] group) {
        for (String candidate : group) {
            if (candidate.equals(verb)) {
                return true;
            }
        }
        return false;
    }

    /** Repeatedly peels polite filler off the front ("please open …"). */
    private static String stripLeading(String text) {
        String s = text.trim();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String filler : POLITE) {
                if (s.startsWith(filler)) {
                    s = s.substring(filler.length()).trim();
                    changed = true;
                }
            }
        }
        return s;
    }

    private static String stripTrigger(String text) {
        String s = text.trim();
        for (String trigger : OPEN_TRIGGERS) {
            if (s.startsWith(trigger)) {
                return s.substring(trigger.length());
            }
        }
        return s;
    }

    private static String stripSeparator(String text) {
        return text.replaceAll("\\s+(and|then|তারপর)\\s*$", "").trim();
    }
}
