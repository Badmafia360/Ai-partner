package com.jarvis.assistant.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.jarvis.assistant.data.entity.ChatEntity;

import java.util.List;

/** Locally persisted chat transcript. */
@Dao
public interface ChatDao {

    @Insert
    long insert(ChatEntity message);

    @Query("SELECT * FROM chats ORDER BY created_at ASC, id ASC")
    List<ChatEntity> getAll();

    @Query("SELECT * FROM chats ORDER BY created_at DESC, id DESC LIMIT :limit")
    List<ChatEntity> getRecent(int limit);

    @Query("SELECT * FROM chats WHERE content LIKE '%' || :q || '%' "
            + "ORDER BY created_at DESC")
    List<ChatEntity> search(String q);

    @Query("DELETE FROM chats WHERE id = :id")
    void delete(long id);

    @Query("DELETE FROM chats")
    void deleteAll();

    @Query("SELECT COUNT(*) FROM chats")
    int count();
}
