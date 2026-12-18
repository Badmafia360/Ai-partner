package com.jarvis.assistant.ai.tools;

import com.google.gson.JsonObject;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.data.repo.ReminderRepository;
import com.jarvis.assistant.util.TextMatcher;
import com.jarvis.assistant.util.TimeParser;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code set_reminder} — the model's way of arming a local notification.
 *
 * <p>The time arrives as plain language ("tomorrow 7 am", "in 10 minutes",
 * "2026-12-01 18:30") and is resolved on the device; nothing about the
 * reminder ever leaves the phone.
 */
public class SetReminderTool implements ToolRegistry.LocalTool {

    private static final Pattern RELATIVE = Pattern.compile(
            "(?:in|after)\\s+(\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)",
            Pattern.CASE_INSENSITIVE);

    private static final String[] DATE_PATTERNS = {
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd'T'HH:mm",
            "dd-MM-yyyy HH:mm"
    };

    private final ReminderRepository reminders;

    public SetReminderTool(ReminderRepository reminders) {
        this.reminders = reminders;
    }

    @Override
    public String name() {
        return "set_reminder";
    }

    @Override
    public String description() {
        return "Schedule a reminder that fires a notification on the owner's "
                + "phone. Use whenever they want to be reminded about "
                + "something at a certain time or in a certain number of "
                + "minutes/hours.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject title = new JsonObject();
        title.addProperty("type", "string");
        title.addProperty("description", "What to remind them about, short and speakable.");

        JsonObject time = new JsonObject();
        time.addProperty("type", "string");
        time.addProperty("description",
                "When: \"tomorrow 7 am\", \"in 10 minutes\", \"tonight 9 pm\", "
                        + "or \"2026-12-01 18:30\".");

        JsonObject properties = new JsonObject();
        properties.add("title", title);
        properties.add("time", time);

        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);

        com.google.gson.JsonArray required = new com.google.gson.JsonArray();
        required.add("title");
        required.add("time");
        schema.add("required", required);
        return schema;
    }

    @Override
    public String execute(JsonObject args) {
        String title = text(args, "title");
        String when = text(args, "time");

        if (title.isEmpty()) {
            return error("Tell me what to remind you about.");
        }
        long epoch = resolve(when);
        if (epoch <= 0) {
            return error("I couldn't understand the time \"" + when
                    + "\". Try something like \"tomorrow 7 am\" or "
                    + "\"in 20 minutes\".");
        }

        reminders.createNow(title, epoch, "ai");

        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        ok.addProperty("title", title);
        ok.addProperty("trigger_at", epoch);
        ok.addProperty("local_time", TimeParser.describe(epoch));
        ok.addProperty("message", "Reminder set for " + TimeParser.describe(epoch));
        return ok.toString();
    }

    /** Any accepted time format → epoch millis (0 when unparseable). */
    static long resolve(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return 0L;
        }
        String value = raw.trim();

        // Absolute: "2026-12-01 18:30"
        for (String pattern : DATE_PATTERNS) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setLenient(false);
                Date parsed = format.parse(value);
                if (parsed != null) {
                    return parsed.getTime();
                }
            } catch (Exception ignored) {
                // Try the next pattern.
            }
        }

        // Relative: "in 10 minutes"
        String normalized = TextMatcher.normalize(value);
        Matcher relative = RELATIVE.matcher(normalized);
        if (relative.find()) {
            long amount = Long.parseLong(relative.group(1));
            String unit = relative.group(2).toLowerCase(Locale.ROOT);
            if (unit.startsWith("sec")) {
                return System.currentTimeMillis() + amount * 1000L;
            }
            if (unit.startsWith("hour") || unit.startsWith("hr")) {
                return System.currentTimeMillis() + amount * 60L * 60L * 1000L;
            }
            return System.currentTimeMillis() + amount * 60L * 1000L;
        }

        // Natural language: "tomorrow 7 am", "tonight 9:30"
        TimeParser.When when = TimeParser.parse(normalized);
        if (when == null || !when.timeSet) {
            return 0L;
        }
        long epoch = when.toEpoch();
        if (epoch <= System.currentTimeMillis()) {
            epoch += 24L * 60L * 60L * 1000L;
        }
        return epoch;
    }

    private static String text(JsonObject args, String key) {
        if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
            return "";
        }
        try {
            return args.get(key).getAsString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message);
        return o.toString();
    }
}
