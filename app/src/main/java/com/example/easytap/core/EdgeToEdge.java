package com.example.easytap.core;

import android.app.Activity;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * edge-to-edge 基础设施：让 Activity 根布局自动避开系统栏（targetSdk 36 强制，无法退出）。
 * 悬浮窗与取点层不用 padding 方案，改用 ScreenMetrics.safeAreaInsets() 参与边界计算。
 */
public final class EdgeToEdge {
    private EdgeToEdge() {
    }

    public static void apply(@NonNull Activity act, @NonNull View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }
}
