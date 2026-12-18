package com.jarvis.assistant.ai.tools;

import com.google.gson.JsonObject;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.data.repo.MemoryRepository;

/**
 * {@code save_memory} — writes a durable fact into the local memory table.
 * Those memories are injected into the system prompt on every later turn, so
 * Jarvis can recall them weeks later without any server-side storage.
 */
public class SaveMemoryTool implements ToolRegistry.LocalTool {

    private final MemoryRepository memories;

    public SaveMemoryTool(MemoryRepository memories) {
        this.memories = memories;
    }

    @Override
    public String name() {
        return "save_memory";
    }

    @Override
    public String description() {
        return "Remember a long-term fact about the owner — preferences, "
                + "birthdays, names of people they mention, recurring habits, "
                + "anything they say they want you to remember. Store facts, "
                + "not whole conversations.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject content = new JsonObject();
        content.addProperty("type", "string");
        content.addProperty("description",
                "The fact to remember, e.g. \"birthday is 5 May\".");

        JsonObject tag = new JsonObject();
        tag.addProperty("type", "string");
        tag.addProperty("description", "Optional category: person, date, preference, work.");

        JsonObject properties = new JsonObject();
        properties.add("content", content);
        properties.add("tag", tag);

        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);

        com.google.gson.JsonArray required = new com.google.gson.JsonArray();
        required.add("content");
        schema.add("required", required);
        return schema;
    }

    @Override
    public String execute(JsonObject args) {
        String content = read(args, "content");
        if (content.isEmpty()) {
            JsonObject o = new JsonObject();
            o.addProperty("ok", false);
            o.addProperty("error", "content is required");
            return o.toString();
        }
        memories.addNow(content, read(args, "tag"));

        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        ok.addProperty("remembered", content);
        return ok.toString();
    }

    private static String read(JsonObject args, String key) {
        if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
            return "";
        }
        try {
            return args.get(key).getAsString().trim();
        } catch (Exception e) {
            return "";
        }
    }
}
