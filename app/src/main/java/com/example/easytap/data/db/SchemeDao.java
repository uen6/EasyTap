package com.example.easytap.data.db;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.example.easytap.data.db.entity.SchemeEntity;

import java.util.List;

/** 方案表 DAO。 */
@Dao
public interface SchemeDao {

    @Query("SELECT * FROM schemes ORDER BY updated_at DESC")
    LiveData<List<SchemeEntity>> observeAll();

    @Transaction
    @Query("SELECT * FROM schemes ORDER BY updated_at DESC")
    LiveData<List<SchemeWithEvents>> observeWithEvents();

    @Transaction
    @Query("SELECT * FROM schemes ORDER BY updated_at DESC")
    List<SchemeWithEvents> loadAllWithEvents();

    @Transaction
    @Query("SELECT * FROM schemes WHERE id = :id")
    SchemeWithEvents loadWithEvents(long id);

    @Query("SELECT * FROM schemes WHERE id = :id")
    SchemeEntity loadById(long id);

    @Insert
    long insert(SchemeEntity e);

    @Update
    int update(SchemeEntity e);

    @Query("DELETE FROM schemes WHERE id = :id")
    int deleteById(long id);
}
