package com.jarvis.assistant.data.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** One line of the chat transcript, persisted locally. */
@Entity(
        tableName = "chats",
        indices = {@Index(value = {"created_at"})}
)
public class ChatEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    /** {@code user} or {@code assistant}. */
    public String role;

    public String content;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public ChatEntity() {
    }

    @Ignore
    public ChatEntity(String role, String content) {
        this.role = role;
        this.content = content == null ? "" : content;
        this.createdAt = System.currentTimeMillis();
    }
}
