package com.jarvis.assistant.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.jarvis.assistant.data.entity.NoteEntity;

import java.util.List;

/** Voice-captured notes and to-do items. */
@Dao
public interface NoteDao {

    @Insert
    long insert(NoteEntity note);

    @Query("SELECT * FROM notes ORDER BY created_at DESC")
    List<NoteEntity> getAll();

    @Query("SELECT * FROM notes WHERE kind = 'todo' AND done = 0 "
            + "ORDER BY created_at ASC")
    List<NoteEntity> getOpenTodos();

    @Query("UPDATE notes SET done = :done WHERE id = :id")
    void setDone(long id, int done);

    @Query("DELETE FROM notes WHERE id = :id")
    void delete(long id);

    @Query("DELETE FROM notes")
    void deleteAll();
}
