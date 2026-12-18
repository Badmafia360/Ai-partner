package com.jarvis.assistant.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.jarvis.assistant.data.entity.NotificationLogEntity;

import java.util.List;

/** Recent notification lines captured by the opt-in listener service. */
@Dao
public interface NotificationLogDao {

    @Insert
    long insert(NotificationLogEntity entry);

    @Query("SELECT * FROM notification_log ORDER BY post_time DESC LIMIT :limit")
    List<NotificationLogEntity> getRecent(int limit);

    @Query("DELETE FROM notification_log WHERE id = :id")
    void delete(long id);

    @Query("DELETE FROM notification_log")
    void deleteAll();
}
