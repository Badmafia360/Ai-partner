package com.jarvis.assistant.ai;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonObject;
import com.jarvis.assistant.localmodel.LocalLlm;
import com.jarvis.assistant.settings.SettingsStore;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Drives one user turn into one assistant reply.
 *
 * <p>Responsibilities:
 * <ol>
 *   <li>Trim the conversation history to the last {@value #MAX_HISTORY} messages.</li>
 *   <li>Build the request (system prompt + history + tools) and call the API
 *       on a background thread (Retrofit {@code enqueue}).</li>
 *   <li>Run the <b>tool-calling loop</b>: while the model answers with
 *       {@code stop_reason = "tool_use"}, execute each requested tool locally
 *       through {@link ToolRegistry}, append the {@code tool_result}, and call
 *       the API again — up to {@value #MAX_TOOL_ROUNDS} rounds.</li>
 *   <li>Retry 429 / 5xx twice with exponential backoff.</li>
 *   <li>Hand the final, speakable text back on the main thread.</li>
 * </ol>
 *
 * <p>When Settings switches the provider to <b>local</b>, all of the above is
 * replaced by {@link #sendLocal}: the same turn is answered by a model
 * running on the phone, with no network, no API key and no tool loop.
 */
public class ChatEngine {

    private static final String TAG = "ChatEngine";

    /** Keep the newest N messages to bound token usage. */
    private static final int MAX_HISTORY = 20;
    /** Safety valve so a misbehaving tool loop can never spin forever. */
    private static final int MAX_TOOL_ROUNDS = 5;
    /** Max automatic retries for 429/5xx (spec: 2). */
    private static final int MAX_RETRIES = 2;

    public interface Listener {
        /** Final assistant text (already flattened from content blocks). */
        void onReply(String text);

        /** True while a request or tool round is in flight. */
        void onThinking(boolean thinking);

        void onError(AiFailure failure);
    }

    private final ClaudeApiClient api;
    private final SettingsStore settings;
    private final PromptBuilder promptBuilder;
    private final ToolRegistry tools;
    private final LocalLlm localLlm;
    private final ScheduledExecutorService retryExecutor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean cancelled;

    public ChatEngine(ClaudeApiClient api,
                      SettingsStore settings,
                      PromptBuilder promptBuilder,
                      ToolRegistry tools,
                      LocalLlm localLlm) {
        this.api = api;
        this.settings = settings;
        this.promptBuilder = promptBuilder;
        this.tools = tools;
        this.localLlm = localLlm;
        this.retryExecutor = Executors.newSingleThreadScheduledExecutor();
    }

    /** Call from {@code onCleared()} so a pending retry cannot leak. */
    public void shutdown() {
        cancelled = true;
        retryExecutor.shutdownNow();
        // NOTE: the shared LocalLlm is deliberately NOT closed here — it is
        // owned by ServiceLocator and may be used by another screen.
    }

    /**
     * @param history  previous turns (owned by the caller; never mutated here)
     * @param userText the freshly spoken/typed message
     */
    public void send(final List<ApiModels.RequestMessage> history,
                     final String userText,
                     final Listener listener) {
        cancelled = false;

        // The on-device path is a completely different engine: no HTTP, no
        // tool loop, no retries — and it must work with no API key and no
        // internet connection at all.
        if (settings.isLocalProvider()) {
            sendLocal(history, userText, listener);
            return;
        }

        final List<ApiModels.RequestMessage> messages = new ArrayList<>();
        if (history != null && !history.isEmpty()) {
            int start = Math.max(0, history.size() - MAX_HISTORY);
            messages.addAll(history.subList(start, history.size()));
        }
        messages.add(new ApiModels.RequestMessage("user", userText));

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onThinking(true);
            }
        });
        round(messages, 0, 0, userText, listener);
    }

    // --------------------------------------------------------- on-device

    /**
     * One turn through the model running on this phone.
     *
     * <p>No key, no network, no tool loop: a 0.5B model cannot be trusted to
     * emit Anthropic tool JSON, so phone actions are handled by the offline
     * {@link com.jarvis.assistant.command.CommandRouter} <i>before</i> we ever
     * get here. The work itself runs on the LLM's own single thread, so the
     * UI stays responsive while it generates.
     */
    private void sendLocal(final List<ApiModels.RequestMessage> history,
                           final String userText,
                           final Listener listener) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onThinking(true);
            }
        });

        final String prompt;
        try {
            prompt = buildLocalPrompt(history, userText);
        } catch (Throwable t) {
            Log.w(TAG, "could not build the local prompt", t);
            finish(null, listener, new AiFailure(AiFailure.Code.LOCAL_MODEL_FAILED,
                    "prompt: " + t));
            return;
        }

        localLlm.generate(prompt, new LocalLlm.Callback() {
            @Override
            public void onReply(String text) {
                if (cancelled) {
                    return;
                }
                if (text == null || text.trim().isEmpty()) {
                    // A tiny model occasionally produces nothing at all.
                    finish("I didn't manage an answer for that — try again?",
                            listener);
                } else {
                    finish(text, listener);
                }
            }

            @Override
            public void onError(LocalLlm.ErrorKind kind, String detail) {
                if (cancelled) {
                    return;
                }
                Log.w(TAG, "local model error (" + kind + "): " + detail);
                AiFailure.Code code = kind == LocalLlm.ErrorKind.MODEL_MISSING
                        ? AiFailure.Code.LOCAL_MODEL_MISSING
                        : AiFailure.Code.LOCAL_MODEL_FAILED;
                finish(null, listener, new AiFailure(code, detail));
            }
        });
    }

    /**
     * Assembles the whole prompt as one plain block of text.
     *
     * <p>Everything is capped: only the last
     * {@value SettingsStore#LOCAL_HISTORY_MESSAGES} messages, each clipped to
     * {@value SettingsStore#LOCAL_MAX_MESSAGE_CHARS} characters, and the whole
     * string to {@value SettingsStore#LOCAL_MAX_PROMPT_CHARS}. The model's KV
     * cache is shared with the reply, so an unbounded transcript would push
     * generation off the end of it.
     *
     * <p>When the budget is still tight, the <b>oldest</b> context lines are
     * dropped first — the personality rules and the message being answered
     * matter far more than what was said several turns ago. (Cutting from the
     * front of the finished string instead would have thrown away exactly
     * those rules.)
     */
    private String buildLocalPrompt(List<ApiModels.RequestMessage> history,
                                    String userText) {
        String preamble = promptBuilder.buildLocal(userText);
        String current = "U: " + clip(userText, SettingsStore.LOCAL_MAX_MESSAGE_CHARS)
                + "\nA:";

        List<String> lines = new ArrayList<>();
        if (history != null && !history.isEmpty()) {
            int start = Math.max(0, history.size() - SettingsStore.LOCAL_HISTORY_MESSAGES);
            for (int i = start; i < history.size(); i++) {
                String role = "user".equals(history.get(i).role) ? "U" : "A";
                String content = flatten(history.get(i));
                if (!content.isEmpty()) {
                    lines.add(role + ": " + content);
                }
            }
        }

        String header = "\nRecent conversation, for context:\n";
        while (!lines.isEmpty()
                && preamble.length() + header.length() + current.length()
                + linesLength(lines) > SettingsStore.LOCAL_MAX_PROMPT_CHARS) {
            lines.remove(0);
        }

        StringBuilder sb = new StringBuilder(preamble.length()
                + header.length() + current.length() + linesLength(lines) + 16);
        sb.append(preamble);
        if (!lines.isEmpty()) {
            sb.append(header);
            for (String line : lines) {
                sb.append(line).append('\n');
            }
        }
        sb.append(current);
        return sb.toString();
    }

    /** Characters used by the context lines, newlines included. */
    private static int linesLength(List<String> lines) {
        int total = 0;
        for (String line : lines) {
            total += line.length() + 1;
        }
        return total;
    }

    /** Text of one history entry, whether it is a string or content blocks. */
    private static String flatten(ApiModels.RequestMessage message) {
        if (message == null || message.content == null) {
            return "";
        }
        if (message.content instanceof String) {
            return clip((String) message.content, SettingsStore.LOCAL_MAX_MESSAGE_CHARS);
        }
        if (message.content instanceof List) {
            @SuppressWarnings("unchecked")
            String text = flattenText((List<ApiModels.ContentBlock>) message.content);
            return clip(text == null ? "" : text, SettingsStore.LOCAL_MAX_MESSAGE_CHARS);
        }
        return "";
    }

    private static String clip(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String clean = text.replace('\n', ' ').trim();
        return clean.length() <= maxChars ? clean
                : clean.substring(0, maxChars) + "…";
    }

    // ------------------------------------------------------------ one round

    private void round(final List<ApiModels.RequestMessage> messages,
                       final int toolRound,
                       final int attempt,
                       final String userText,
                       final Listener listener) {
        ApiModels.MessageRequest request = new ApiModels.MessageRequest();
        request.model = settings.getModel();
        request.maxTokens = settings.getMaxTokens();
        request.system = promptBuilder.build(userText);
        request.messages = messages;
        if (tools.hasTools()) {
            request.tools = tools.definitions();
        }

        api.send(request, new ClaudeApiClient.ResponseCallback() {
            @Override
            public void onSuccess(ApiModels.MessageResponse response) {
                if (cancelled) {
                    return;
                }
                boolean wantsTool = "tool_use".equals(response.stopReason)
                        && response.content != null
                        && toolRound < MAX_TOOL_ROUNDS
                        && hasToolUse(response.content);

                if (wantsTool) {
                    runTools(messages, response, toolRound, userText, listener);
                } else {
                    finish(flattenText(response.content), listener);
                }
            }

            @Override
            public void onFailure(AiFailure failure) {
                if (cancelled) {
                    return;
                }
                boolean retryable = failure.code == AiFailure.Code.RATE_LIMITED
                        || failure.code == AiFailure.Code.SERVER_ERROR;
                if (retryable && attempt < MAX_RETRIES) {
                    long delayMs = 1000L << attempt; // 1s, 2s
                    retryExecutor.schedule(new Runnable() {
                        @Override
                        public void run() {
                            round(messages, toolRound, attempt + 1, userText, listener);
                        }
                    }, delayMs, TimeUnit.MILLISECONDS);
                } else {
                    finish(null, listener, failure);
                }
            }
        });
    }

    private void runTools(final List<ApiModels.RequestMessage> messages,
                           final ApiModels.MessageResponse response,
                           final int toolRound,
                           final String userText,
                           final Listener listener) {
        // 1. Echo the assistant's content blocks back verbatim, as the API requires.
        messages.add(new ApiModels.RequestMessage("assistant", response.content));

        // 2. Execute every requested tool locally and collect the results.
        List<ApiModels.ContentBlock> results = new ArrayList<>();
        for (ApiModels.ContentBlock block : response.content) {
            if (block.isToolUse()) {
                JsonObject args = block.input != null ? block.input : new JsonObject();
                String out = tools.execute(block.name, args);
                ApiModels.ContentBlock result = new ApiModels.ContentBlock();
                result.type = "tool_result";
                result.toolUseId = block.id;
                result.content = out;
                results.add(result);
            }
        }

        // 3. Send the results back and ask again.
        messages.add(new ApiModels.RequestMessage("user", results));
        round(messages, toolRound + 1, 0, userText, listener);
    }

    // ------------------------------------------------------------- helpers

    private static boolean hasToolUse(List<ApiModels.ContentBlock> blocks) {
        for (ApiModels.ContentBlock b : blocks) {
            if (b.isToolUse()) {
                return true;
            }
        }
        return false;
    }

    /** Concatenates the {@code text} blocks into one speakable string. */
    static String flattenText(List<ApiModels.ContentBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (ApiModels.ContentBlock b : blocks) {
            if (b.isText() && b.text != null && !b.text.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(b.text);
            }
        }
        String out = sb.toString().trim();
        return out.isEmpty() ? null : out;
    }

    private void finish(String text, Listener listener) {
        finish(text, listener, null);
    }

    private void finish(final String text, final Listener listener, final AiFailure failure) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onThinking(false);
                if (failure != null) {
                    listener.onError(failure);
                } else {
                    listener.onReply(text != null ? text : "");
                }
            }
        });
    }
}
