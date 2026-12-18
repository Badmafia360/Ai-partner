package com.jarvis.assistant.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.jarvis.assistant.data.entity.MemoryEntity;

import java.util.List;

/** Long-term memories (facts the owner shares over time). */
@Dao
public interface MemoryDao {

    @Insert
    long insert(MemoryEntity memory);

    @Query("SELECT * FROM memories ORDER BY created_at DESC")
    List<MemoryEntity> getAll();

    /** Case-insensitive substring search; {@code q} is lower-cased by the repo. */
    @Query("SELECT * FROM memories WHERE content_lower LIKE '%' || :q || '%' "
            + "ORDER BY created_at DESC")
    List<MemoryEntity> search(String q);

    @Query("DELETE FROM memories WHERE id = :id")
    void delete(long id);

    @Query("DELETE FROM memories")
    void deleteAll();

    @Query("SELECT COUNT(*) FROM memories")
    int count();
}
