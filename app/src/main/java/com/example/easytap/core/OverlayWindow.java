package com.example.easytap.core;

import android.content.Context;
import android.os.Build;
import android.view.WindowManager;

/**
 * Overlay 窗口上下文工具。
 *
 * <p>overlay 的 View 与 WindowManager 必须来自 UI Context；用 Application/Service 上下文创建
 * View 在 Android 14+ 会被 StrictMode 判为误用。API 30+ 统一用
 * {@code createWindowContext(TYPE_APPLICATION_OVERLAY)}，低版本回退到 application context。
 */
public final class OverlayWindow {

    private OverlayWindow() {
    }

    /** overlay 窗口类型（API 26+ 用 TYPE_APPLICATION_OVERLAY）。 */
    public static int type() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    /** 供 overlay 使用的 Context；View 与 WindowManager 必须来自同一个返回值。 */
    public static Context context(Context base) {
        Context app = base.getApplicationContext();
        if (Build.VERSION.SDK_INT >= 30) {
            // Application/Service 上下文没有关联 Display，createWindowContext 会抛
            // UnsupportedOperationException；先包一层 display context 再创建窗口上下文。
            try {
                return app.createWindowContext(type(), null);
            } catch (Throwable ignored) {
                // 继续尝试 display context 方案
            }
            try {
                android.hardware.display.DisplayManager dm =
                        (android.hardware.display.DisplayManager)
                                app.getSystemService(Context.DISPLAY_SERVICE);
                android.view.Display display = dm == null
                        ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
                if (display != null) {
                    Context displayCtx = app.createDisplayContext(display);
                    return displayCtx.createWindowContext(type(), null);
                }
            } catch (Throwable t) {
                LogX.w("OverlayWindow", "createWindowContext failed, fallback to app context", t);
            }
        }
        return app;
    }

    public static WindowManager windowManager(Context overlayCtx) {
        return (WindowManager) overlayCtx.getSystemService(Context.WINDOW_SERVICE);
    }
}
