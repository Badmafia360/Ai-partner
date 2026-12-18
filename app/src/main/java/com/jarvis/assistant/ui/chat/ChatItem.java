package com.jarvis.assistant.ui.chat;

/**
 * One row in the chat transcript. Deliberately a plain model (not a Room
 * entity) so the adapter stays decoupled from persistence.
 */
public final class ChatItem {

    public static final int TYPE_USER = 0;
    public static final int TYPE_ASSISTANT = 1;

    public final int type;
    public final String text;

    public ChatItem(int type, String text) {
        this.type = type;
        this.text = text;
    }

    public static ChatItem user(String text) {
        return new ChatItem(TYPE_USER, text);
    }

    public static ChatItem assistant(String text) {
        return new ChatItem(TYPE_ASSISTANT, text);
    }
}
