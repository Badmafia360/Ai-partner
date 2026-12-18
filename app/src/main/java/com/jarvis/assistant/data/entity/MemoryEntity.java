package com.jarvis.assistant.data.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * One long-term fact Jarvis has learned about its owner, e.g.
 * "amar birthday 5 May" or "my mom's number is 01711…".
 *
 * <p>Stored locally only — never uploaded anywhere except, potentially, as
 * part of the system prompt inside a request to the Claude API.
 */
@Entity(
        tableName = "memories",
        indices = {@Index(value = {"created_at"})}
)
public class MemoryEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    /** The fact, in the user's own words. */
    public String content;

    /** Lower-cased copy used for keyword search (kept in sync by the DAO). */
    @ColumnInfo(name = "content_lower")
    public String contentLower = "";

    /** Optional category, e.g. "birthday", "contact", "preference". */
    public String tag = "";

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public MemoryEntity() {
    }

    @Ignore
    public MemoryEntity(String content, String tag) {
        setContent(content);
        this.tag = tag == null ? "" : tag;
        this.createdAt = System.currentTimeMillis();
    }

    public void setContent(String content) {
        this.content = content == null ? "" : content;
        this.contentLower = this.content.toLowerCase(java.util.Locale.ROOT);
    }
}
