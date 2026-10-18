package com.example.easytap.data.db.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** 手势事件表。scheme_id 外键级联删除。 */
@Entity(
        tableName = "gesture_events",
        foreignKeys = @ForeignKey(
                entity = SchemeEntity.class,
                parentColumns = "id",
                childColumns = "scheme_id",
                onDelete = ForeignKey.CASCADE),
        indices = @Index("scheme_id"))
public class GestureEventEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    public long scheme_id;

    public int order_index;

    @NonNull
    public String type;

    @NonNull
    public String points_json;

    public long duration_ms;

    public int repeat_count = 1;

    public float delay_seconds = 0f;

    public float interval_seconds = 0f;

    @Nullable
    public String remark;
}
