package com.example.easytap.data.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Transaction;

import com.example.easytap.data.db.entity.GestureEventEntity;

import java.util.List;

/** 手势事件表 DAO。 */
@Dao
public interface GestureEventDao {

    @Query("SELECT * FROM gesture_events WHERE scheme_id = :schemeId ORDER BY order_index ASC")
    List<GestureEventEntity> loadEvents(long schemeId);

    @Query("DELETE FROM gesture_events WHERE scheme_id = :schemeId")
    void deleteByScheme(long schemeId);

    @Insert
    void insertAll(List<GestureEventEntity> events);

    /** 全量覆盖 + orderIndex 重排：先删后插。 */
    @Transaction
    default void replaceEvents(long schemeId, List<GestureEventEntity> events) {
        deleteByScheme(schemeId);
        insertAll(events);
    }
}
