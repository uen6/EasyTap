package com.example.easytap.data.db;

import androidx.room.Embedded;
import androidx.room.Relation;

import com.example.easytap.data.db.entity.GestureEventEntity;
import com.example.easytap.data.db.entity.SchemeEntity;

import java.util.List;

/** 方案 + 其事件列表（@Relation 查询结果）。 */
public class SchemeWithEvents {
    @Embedded
    public SchemeEntity scheme;

    @Relation(parentColumn = "id", entityColumn = "scheme_id")
    public List<GestureEventEntity> events;
}
