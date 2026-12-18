package com.jarvis.assistant.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Registry of the local (on-device, offline) tools the Claude API is allowed
 * to call via tool use. Every tool is implemented in Java inside the app —
 * nothing is executed on a server.
 *
 * <p>The app owns the tool-calling loop (see {@link ChatEngine}): the model
 * answers with {@code stop_reason = "tool_use"}, the matching
 * {@link LocalTool#execute(JsonObject)} runs locally, and its JSON result is
 * sent back as a {@code tool_result} message until the model produces the
 * final text reply.
 */
public class ToolRegistry {

    /** One on-device capability exposed to the model. */
    public interface LocalTool {
        /** Stable tool name, e.g. {@code set_reminder}. */
        String name();

        /** One-line description so the model knows when to use it. */
        String description();

        /** JSON Schema for the arguments ({@code type:object, properties…}). */
        JsonObject inputSchema();

        /**
         * Runs the action on this device.
         *
         * @return a JSON string that will be handed back to the model as the
         *         {@code tool_result} content. Must never throw.
         */
        String execute(JsonObject args);
    }

    private final List<LocalTool> tools = new ArrayList<>();

    public synchronized void register(LocalTool tool) {
        if (tool == null) {
            return;
        }
        tools.add(tool);
    }

    public synchronized boolean hasTools() {
        return !tools.isEmpty();
    }

    public synchronized List<ApiModels.ToolDef> definitions() {
        if (tools.isEmpty()) {
            return null;
        }
        List<ApiModels.ToolDef> out = new ArrayList<>(tools.size());
        for (LocalTool t : tools) {
            out.add(new ApiModels.ToolDef(t.name(), t.description(), t.inputSchema()));
        }
        return Collections.unmodifiableList(out);
    }

    /** @return JSON string result, never null. */
    public synchronized String execute(String name, JsonObject args) {
        if (args == null) {
            args = new JsonObject();
        }
        for (LocalTool t : tools) {
            if (t.name().equals(name)) {
                try {
                    String result = t.execute(args);
                    return result == null ? okJson() : result;
                } catch (Throwable error) {
                    JsonObject o = new JsonObject();
                    o.addProperty("ok", false);
                    o.addProperty("error", String.valueOf(error));
                    return o.toString();
                }
            }
        }
        JsonObject unknown = new JsonObject();
        unknown.addProperty("ok", false);
        unknown.addProperty("error", "Unknown tool: " + name);
        return unknown.toString();
    }

    private static String okJson() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        return o.toString();
    }

    /** Helper for tool implementations: parse a JSON string safely. */
    public static JsonObject parseObject(String json) {
        try {
            return JsonParser.parseString(json).getAsJsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }
}
