package com.example.easytap.core;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentCallbacks;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.StrictMode;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.easytap.BuildConfig;
import com.example.easytap.data.db.AppDatabase;
import com.example.easytap.data.repo.TaskCenter;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Application：维护前后台计数、初始化数据库、校验当前任务指针、注册旋转监听与 StrictMode。
 * 必须在 Manifest 注册 android:name=".core.App"，否则 onCreate 永不执行。
 */
public final class App extends Application {
    private static App sApp;
    private final AtomicInteger foregroundCount = new AtomicInteger(0);

    public static App get() {
        return sApp;
    }

    /** > 0 视为前台；避免 A→B 跳转时悬浮窗闪烁。 */
    public static boolean isForeground() {
        return sApp != null && sApp.foregroundCount.get() > 0;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sApp = this;

        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                foregroundCount.incrementAndGet();
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                foregroundCount.decrementAndGet();
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
            }
        });

        registerComponentCallbacks(new ComponentCallbacks() {
            @Override
            public void onConfigurationChanged(@NonNull Configuration newConfig) {
                ScreenMetrics.invalidate();
                RotationWatcher.get(App.this).onConfigurationChanged(newConfig);
            }

            @Override
            public void onLowMemory() {
            }
        });

        AppDatabase.init(this);
        TaskCenter.get(this).validateOnStartup();
        if (BuildConfig.DEBUG) {
            StrictMode.enableDefaults();
        }
    }
}
