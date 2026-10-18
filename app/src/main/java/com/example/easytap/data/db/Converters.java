package com.example.easytap.data.db;

import androidx.room.TypeConverter;

import com.example.easytap.core.LogX;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.data.model.RepeatMode;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.List;

/** Room TypeConverter：所有 toXxx 不得抛异常，一行脏数据不应导致整表查询失败。 */
public class Converters {
    private static final String TAG = "Converters";
    private static final Gson GSON = new Gson();
    private static final Type POINT_LIST_TYPE = new TypeToken<List<GesturePoint>>() {
    }.getType();

    @TypeConverter
    public static String fromPointList(List<GesturePoint> list) {
        if (list == null || list.isEmpty()) return "[]";
        return GSON.toJson(list);
    }

    @TypeConverter
    public static List<GesturePoint> toPointList(String json) {
        if (json == null || json.isEmpty()) return Collections.emptyList();
        try {
            List<GesturePoint> list = GSON.fromJson(json, POINT_LIST_TYPE);
            return list == null ? Collections.emptyList() : list;
        } catch (Exception e) {
            LogX.w(TAG, "parse points_json failed: " + json, e);
            return Collections.emptyList();
        }
    }

    @TypeConverter
    public static String fromGestureType(GestureType t) {
        return t == null ? GestureType.CLICK.name() : t.name();
    }

    @TypeConverter
    public static GestureType toGestureType(String raw) {
        if (raw == null || raw.isEmpty()) return GestureType.CLICK;
        try {
            return GestureType.valueOf(raw);
        } catch (IllegalArgumentException e) {
            LogX.w(TAG, "unknown gesture type, fallback to CLICK: " + raw);
            return GestureType.CLICK;
        }
    }

    @TypeConverter
    public static String fromRepeatMode(RepeatMode m) {
        return m == null ? RepeatMode.ONCE.name() : m.name();
    }

    @TypeConverter
    public static RepeatMode toRepeatMode(String raw) {
        if (raw == null || raw.isEmpty()) return RepeatMode.ONCE;
        try {
            return RepeatMode.valueOf(raw);
        } catch (IllegalArgumentException e) {
            LogX.w(TAG, "unknown repeat mode, fallback to ONCE: " + raw);
            return RepeatMode.ONCE;
        }
    }
}
