package com.jarvis.assistant.data.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * A reminder / alarm created by voice, fired locally with
 * {@code AlarmManager} (no server push involved).
 */
@Entity(
        tableName = "reminders",
        indices = {@Index(value = {"trigger_at"})}
)
public class ReminderEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    public String title;

    /** Epoch millis when it should fire. */
    @ColumnInfo(name = "trigger_at")
    public long triggerAt;

    /** When it was created (epoch millis). */
    @ColumnInfo(name = "created_at")
    public long createdAt;

    /** 0 = not yet fired, 1 = fired/cancelled. */
    @ColumnInfo(name = "fired")
    public int fired;

    /** Optional tag, e.g. "sokal", "meeting". */
    public String tag;

    public ReminderEntity() {
    }

    @Ignore
    public ReminderEntity(String title, long triggerAt, String tag) {
        this.title = title == null ? "" : title;
        this.triggerAt = triggerAt;
        this.tag = tag == null ? "" : tag;
        this.createdAt = System.currentTimeMillis();
        this.fired = 0;
    }
}
