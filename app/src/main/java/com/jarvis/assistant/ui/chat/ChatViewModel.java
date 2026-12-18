package com.jarvis.assistant.ui.chat;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.jarvis.assistant.ai.ApiModels;
import com.jarvis.assistant.ai.AiFailure;
import com.jarvis.assistant.ai.ChatEngine;
import com.jarvis.assistant.data.entity.ChatEntity;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.settings.SettingsStore;
import com.jarvis.assistant.voice.TtsManager;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * MVVM holder for the chat screen: owns the transcript shown by the adapter,
 * the API-side conversation history, and the "status/error" one-shot events.
 *
 * <p>Survives configuration changes (rotation) — the engine callback re-enters
 * here rather than the Activity, so an in-flight reply is never lost.
 */
public class ChatViewModel extends ViewModel {

    private static final String STATUS_THINKING = "Thinking…";
    /** How many messages to restore from Room when the screen opens. */
    private static final int RECENT_LIMIT = 40;

    private final List<ChatItem> transcript = new ArrayList<>();
    private final List<ApiModels.RequestMessage> history = new ArrayList<>();

    private final MutableLiveData<List<ChatItem>> items =
            new MutableLiveData<>(new ArrayList<ChatItem>());
    private final MutableLiveData<String> status = new MutableLiveData<>(null);
    private final MutableLiveData<String> error = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);

    private final ChatEngine engine;
    private final SettingsStore settings;
    private final TtsManager tts;
    private final com.jarvis.assistant.data.repo.ChatRepository chats;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean awaitingReply;

    public ChatViewModel() {
        ServiceLocator sl = ServiceLocator.get();
        this.engine = sl.newChatEngine();
        this.settings = sl.settings();
        this.tts = sl.tts();
        this.chats = sl.chats();
        loadRecentHistory();
    }

    /**
     * Restores the last messages so the conversation (and the model's
     * context) survives a process restart. Runs on the DB executor and the
     * mutations are posted back to the main thread, so all mutation of
     * {@link #transcript}/{@link #history} stays single-threaded.
     */
    private void loadRecentHistory() {
        chats.recent(RECENT_LIMIT, list -> mainHandler.post(() -> {
            if (list == null || list.isEmpty()) {
                return;
            }
            // Stored newest-first; replay oldest → newest.
            List<ChatItem> loaded = new ArrayList<>(list.size());
            List<ApiModels.RequestMessage> loadedHistory = new ArrayList<>(list.size());
            for (int i = list.size() - 1; i >= 0; i--) {
                ChatEntity entity = list.get(i);
                if (entity.content == null || entity.content.trim().isEmpty()) {
                    continue;
                }
                boolean mine = "user".equals(entity.role);
                loaded.add(new ChatItem(
                        mine ? ChatItem.TYPE_USER : ChatItem.TYPE_ASSISTANT, entity.content));
                loadedHistory.add(new ApiModels.RequestMessage(entity.role, entity.content));
            }
            transcript.addAll(0, loaded);
            history.addAll(0, loadedHistory);
            items.setValue(new ArrayList<>(transcript));
        }));
    }

    // ------------------------------------------------------------- observables
    public LiveData<List<ChatItem>> getItems() {
        return items;
    }

    public LiveData<String> getStatus() {
        return status;
    }

    public LiveData<String> getError() {
        return error;
    }

    public LiveData<Boolean> getBusy() {
        return busy;
    }

    /** Call after the UI has displayed the current error. */
    public void acknowledgeError() {
        error.setValue(null);
    }

    // ----------------------------------------------------------------- actions
    /**
     * Sends a spoken/typed message.
     *
     * @return false if a request was already in flight (caller should ignore).
     */
    public boolean send(String text) {
        if (text == null || text.trim().isEmpty() || Boolean.TRUE.equals(busy.getValue())) {
            return false;
        }
        final String clean = text.trim();
        append(ChatItem.user(clean));
        awaitingReply = true;
        busy.setValue(true);
        status.setValue(STATUS_THINKING);

        engine.send(history, clean, new ChatEngine.Listener() {
            @Override
            public void onReply(String reply) {
                awaitingReply = false;
                if (reply.isEmpty()) {
                    reply = "I didn't have an answer for that — try rephrasing?";
                }
                // Keep both turns so the next request has full context.
                history.add(new ApiModels.RequestMessage("user", clean));
                history.add(new ApiModels.RequestMessage("assistant", reply));
                // …and persist them so the History screen can show them later.
                chats.save("user", clean);
                chats.save("assistant", reply);
                append(ChatItem.assistant(reply));
                busy.setValue(false);
                status.setValue(null);
                tts.speak(reply);
            }

            @Override
            public void onThinking(boolean thinking) {
                if (thinking) {
                    status.setValue(STATUS_THINKING);
                } else {
                    status.setValue(null);
                }
            }

            @Override
            public void onError(AiFailure failure) {
                awaitingReply = false;
                busy.setValue(false);
                status.setValue(null);
                error.setValue(describe(failure));
            }
        });
        return true;
    }

    /** {@code true} while a reply is pending (used by the mic button). */
    public boolean isAwaitingReply() {
        return awaitingReply;
    }

    /**
     * Records an <b>offline</b> command exchange (torch, volume, call, …)
     * in the transcript without contacting the API. The turns are still
     * added to the request history, so the AI knows what just happened.
     */
    public void appendLocal(String userText, String reply) {
        if (userText == null || userText.trim().isEmpty()) {
            return;
        }
        String clean = userText.trim();
        String answer = reply == null ? "" : reply;
        append(ChatItem.user(clean));
        append(ChatItem.assistant(answer));
        history.add(new ApiModels.RequestMessage("user", clean));
        history.add(new ApiModels.RequestMessage("assistant", answer));
        chats.save("user", clean);
        chats.save("assistant", answer);
    }

    /** Human-readable, speakable failure text. */
    private static String describe(AiFailure failure) {
        if (failure == null) {
            return null;
        }
        switch (failure.code) {
            case NO_INTERNET:
                return "I can't reach the internet right now. Local commands like torch, "
                        + "volume and alarms still work.";
            case NO_API_KEY:
                return "I don't have an API key yet. Open Settings and paste your Anthropic key.";
            case UNAUTHORIZED:
                return "That API key was rejected. Please check it in Settings.";
            case RATE_LIMITED:
                return "I'm being rate limited by the API. Give me a few seconds and try again.";
            case SERVER_ERROR:
                return "The AI service had a problem. Please try again in a moment.";
            case TIMEOUT:
                return "That took too long — the request timed out.";
            case MALFORMED:
                return "I got an unexpected reply from the API.";
            case LOCAL_MODEL_MISSING:
                return "The on-device model isn't downloaded yet. Open Settings, choose "
                        + "the local model, then press Download.";
            case LOCAL_MODEL_FAILED:
                return "The on-device model couldn't answer that. Try once more, or "
                        + "switch back to Claude in Settings.";
            default:
                return "Something went wrong. Please try again.";
        }
    }

    private void append(ChatItem item) {
        transcript.add(item);
        items.setValue(new ArrayList<>(transcript));
    }

    /** Clears the on-screen transcript and the API context (memories stay). */
    public void clearChat() {
        transcript.clear();
        history.clear();
        items.setValue(new ArrayList<ChatItem>());
    }

    @Override
    protected void onCleared() {
        engine.shutdown();
        super.onCleared();
    }
}
