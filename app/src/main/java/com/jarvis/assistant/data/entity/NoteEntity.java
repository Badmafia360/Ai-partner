package com.jarvis.assistant.data.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** A note or to-do item captured by voice. */
@Entity(
        tableName = "notes",
        indices = {@Index(value = {"created_at"})}
)
public class NoteEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    public String title;

    /** Body text; empty for a plain to-do item. */
    public String body;

    /** "note" or "todo". */
    public String kind;

    /** 0 = not done. */
    @ColumnInfo(name = "done")
    public int done;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    public NoteEntity() {
    }

    @Ignore
    public NoteEntity(String title, String body, String kind) {
        this.title = title == null ? "" : title;
        this.body = body == null ? "" : body;
        this.kind = kind == null ? "note" : kind;
        this.createdAt = System.currentTimeMillis();
    }
}
