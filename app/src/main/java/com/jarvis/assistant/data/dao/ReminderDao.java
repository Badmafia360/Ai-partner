package com.jarvis.assistant.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.jarvis.assistant.data.entity.ReminderEntity;

import java.util.List;

/** Reminders/alarms scheduled locally with {@code AlarmManager}. */
@Dao
public interface ReminderDao {

    /** @return the generated row id (needed for the PendingIntent request code). */
    @Insert
    long insert(ReminderEntity reminder);

    @Query("SELECT * FROM reminders ORDER BY trigger_at ASC")
    List<ReminderEntity> getAll();

    @Query("SELECT * FROM reminders WHERE fired = 0 AND trigger_at >= :now "
            + "ORDER BY trigger_at ASC")
    List<ReminderEntity> getPending(long now);

    @Query("SELECT * FROM reminders WHERE fired = 0 "
            + "ORDER BY trigger_at ASC LIMIT :limit")
    List<ReminderEntity> getUpcoming(int limit);

    @Query("UPDATE reminders SET fired = 1 WHERE id = :id")
    void markFired(long id);

    @Query("DELETE FROM reminders WHERE id = :id")
    void delete(long id);

    @Query("DELETE FROM reminders")
    void deleteAll();

    @Query("SELECT COUNT(*) FROM reminders WHERE fired = 0")
    int pendingCount();
}
