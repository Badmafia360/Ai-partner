package com.jarvis.assistant.data.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Who the owner is. Exactly one row (id = 1).
 *
 * <p>This is the record written by first-run onboarding: name, preferred
 * language and the assistant's own name.
 */
@Entity(tableName = "profile")
public class ProfileEntity {

    /** Singleton key — this table always holds exactly one row. */
    @PrimaryKey
    public int id = 1;

    @ColumnInfo(name = "user_name")
    public String userName = "";

    /** One of {@code en}, {@code bn}, {@code mixed}. */
    @ColumnInfo(name = "language")
    public String language = "mixed";

    @ColumnInfo(name = "assistant_name")
    public String assistantName = "Jarvis";

    @ColumnInfo(name = "created_at")
    public long createdAt = 0L;

    public ProfileEntity() {
    }
}
