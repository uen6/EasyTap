package com.example.easytap.data.db.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** 方案表。列名与 02-data-model.md §4.1 一致。 */
@Entity(tableName = "schemes")
public class SchemeEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name;

    @NonNull
    public String repeat_mode;

    public int repeat_count = 1;

    public float loop_interval_seconds = 0f;

    public long created_at;

    public long updated_at;

    public long last_run_at = 0L;

    public int recorded_orientation = 0;

    public int recorded_width = 0;

    public int recorded_height = 0;
}
