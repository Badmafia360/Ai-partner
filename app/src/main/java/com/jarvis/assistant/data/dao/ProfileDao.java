package com.jarvis.assistant.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.jarvis.assistant.data.entity.ProfileEntity;

/** Single-row owner profile written by onboarding. */
@Dao
public interface ProfileDao {

    @Query("SELECT * FROM profile WHERE id = 1 LIMIT 1")
    ProfileEntity get();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(ProfileEntity profile);

    @Query("DELETE FROM profile")
    void clear();
}
