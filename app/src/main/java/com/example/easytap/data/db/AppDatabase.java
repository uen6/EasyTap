package com.example.easytap.data.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import com.example.easytap.data.db.entity.GestureEventEntity;
import com.example.easytap.data.db.entity.SchemeEntity;

/** Room 数据库：只有两张表。单例在 App.onCreate() 初始化。 */
@Database(
        entities = {SchemeEntity.class, GestureEventEntity.class},
        version = 1,
        exportSchema = true)
@TypeConverters(Converters.class)
public abstract class AppDatabase extends RoomDatabase {

    private static volatile AppDatabase sInstance;

    public abstract SchemeDao schemeDao();

    public abstract GestureEventDao gestureEventDao();

    /** 必须在 App.onCreate() 中调用。 */
    public static void init(Context appContext) {
        if (sInstance == null) {
            synchronized (AppDatabase.class) {
                if (sInstance == null) {
                    sInstance = Room.databaseBuilder(
                                    appContext.getApplicationContext(),
                                    AppDatabase.class,
                                    "easytap.db")
                            .fallbackToDestructiveMigration()
                            .build();
                }
            }
        }
    }

    public static AppDatabase get() {
        return sInstance;
    }
}
