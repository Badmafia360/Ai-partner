package com.jarvis.assistant.ai.tools;

import com.google.gson.JsonObject;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.data.repo.NoteRepository;

/** {@code create_note} — a note or a to-do in the local Notes screen. */
public class CreateNoteTool implements ToolRegistry.LocalTool {

    private final NoteRepository notes;

    public CreateNoteTool(NoteRepository notes) {
        this.notes = notes;
    }

    @Override
    public String name() {
        return "create_note";
    }

    @Override
    public String description() {
        return "Save a short note or a to-do item on the phone (shopping "
                + "items, ideas, things to do later). Use for anything the "
                + "owner wants written down rather than remembered as a fact.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject title = new JsonObject();
        title.addProperty("type", "string");
        title.addProperty("description", "The note text, short and to the point.");

        JsonObject body = new JsonObject();
        body.addProperty("type", "string");
        body.addProperty("description", "Optional extra detail.");

        JsonObject kind = new JsonObject();
        kind.addProperty("type", "string");
        kind.addProperty("description", "\"note\" (default) or \"todo\".");
        com.google.gson.JsonArray kinds = new com.google.gson.JsonArray();
        kinds.add("note");
        kinds.add("todo");
        kind.add("enum", kinds);

        JsonObject properties = new JsonObject();
        properties.add("title", title);
        properties.add("body", body);
        properties.add("kind", kind);

        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);

        com.google.gson.JsonArray required = new com.google.gson.JsonArray();
        required.add("title");
        schema.add("required", required);
        return schema;
    }

    @Override
    public String execute(JsonObject args) {
        String title = read(args, "title");
        if (title.isEmpty()) {
            JsonObject o = new JsonObject();
            o.addProperty("ok", false);
            o.addProperty("error", "title is required");
            return o.toString();
        }
        String kind = read(args, "kind");
        if (!"todo".equals(kind)) {
            kind = "note";
        }
        com.jarvis.assistant.data.entity.NoteEntity created =
                notes.insertNow(title, read(args, "body"), kind);

        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        ok.addProperty("id", created.id);
        ok.addProperty("kind", kind);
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
