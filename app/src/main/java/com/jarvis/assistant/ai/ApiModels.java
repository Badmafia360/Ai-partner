package com.jarvis.assistant.ai;

import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * Gson POJOs for the Anthropic Messages API
 * (https://api.anthropic.com/v1/messages).
 *
 * <p>Only the fields Jarvis actually uses are modelled. Gson omits null fields
 * when serialising, which is exactly what the API wants for the different
 * content-block shapes (a {@code text} block has no {@code id}, a
 * {@code tool_result} block has no {@code text}, and so on).
 */
public final class ApiModels {

    private ApiModels() {
    }

    // ---------------------------------------------------------------- request
    public static final class MessageRequest {
        public String model;
        @SerializedName("max_tokens") public int maxTokens;
        public String system;
        public List<RequestMessage> messages;
        /** Tool definitions; omitted entirely (Gson skips null) when unused. */
        public List<ToolDef> tools;
    }

    /**
     * A single turn. {@code content} is either a plain {@link String} (normal
     * user/assistant text) or a {@code List<ContentBlock>} (tool use / result
     * round-trips), which matches the two shapes the API accepts.
     */
    public static final class RequestMessage {
        public String role;
        public Object content;

        public RequestMessage(String role, Object content) {
            this.role = role;
            this.content = content;
        }
    }

    public static final class ToolDef {
        public String name;
        public String description;
        @SerializedName("input_schema") public JsonObject inputSchema;

        public ToolDef(String name, String description, JsonObject inputSchema) {
            this.name = name;
            this.description = description;
            this.inputSchema = inputSchema;
        }
    }

    /** One element of a content array, in either direction. */
    public static final class ContentBlock {
        /** "text" | "tool_use" | "tool_result" | "thinking" … */
        public String type;
        public String text;
        /** tool_use id, echoed back for tool_result. */
        public String id;
        public String name;
        public JsonObject input;
        @SerializedName("tool_use_id") public String toolUseId;
        /** tool_result payload (string form). */
        public String content;
        public Boolean isError;

        public boolean isText() {
            return "text".equals(type);
        }

        public boolean isToolUse() {
            return "tool_use".equals(type);
        }

        public boolean isToolResult() {
            return "tool_result".equals(type);
        }
    }

    // --------------------------------------------------------------- response
    public static final class MessageResponse {
        public String id;
        public String type;
        public String role;
        public String model;
        public List<ContentBlock> content;
        @SerializedName("stop_reason") public String stopReason;
        @SerializedName("stop_sequence") public String stopSequence;
        public Usage usage;
        /** Present only on non-2xx bodies. */
        public ApiError error;
    }

    public static final class Usage {
        @SerializedName("input_tokens") public int inputTokens;
        @SerializedName("output_tokens") public int outputTokens;
    }

    /** Error body: {@code {"type":"error","error":{"type":…,"message":…}}} */
    public static final class ApiError {
        public String type;
        public ErrorDetail error;
    }

    public static final class ErrorDetail {
        public String type;
        public String message;
    }
}
