package com.example.easytap.engine;

import android.accessibilityservice.GestureDescription;
import android.graphics.Path;

import com.example.easytap.core.LogX;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;

/** 业务模型 → 系统对象：GestureEvent → GestureDescription（WAIT 不经过此构建）。 */
public final class GestureBuilder {
    private static final String TAG = "GestureBuilder";

    private GestureBuilder() {
    }

    /** 单事件 → GestureDescription（一次手势，不含循环与延迟）。 */
    public static GestureDescription build(GestureEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("event is null");
        }
        if (event.type == GestureType.WAIT) {
            throw new IllegalArgumentException("WAIT has no gesture");
        }
        if (event.points == null || event.points.isEmpty()) {
            throw new IllegalArgumentException("empty points");
        }
        long duration = clampDuration(event.type, event.durationMs);
        Path path = new Path();
        GesturePoint p0 = event.points.get(0);
        path.moveTo(p0.x, p0.y);
        for (int i = 1; i < event.points.size(); i++) {
            GesturePoint p = event.points.get(i);
            path.lineTo(p.x, p.y);
        }
        if (event.points.size() == 1) {
            // CLICK 原地：按下与抬起同一点
            path.lineTo(p0.x, p0.y);
        }
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, duration);
        return new GestureDescription.Builder().addStroke(stroke).build();
    }

    /** 双层防护：UI 拦截之外，Builder 内再裁剪 durationMs（下限固定 1）。 */
    private static long clampDuration(GestureType type, long durationMs) {
        long max = type == GestureType.SWIPE ? 10000L : 1000L;
        long d = Math.max(1L, Math.min(durationMs, max));
        if (d != durationMs) {
            LogX.w(TAG, "durationMs clamped: " + durationMs + " -> " + d);
        }
        return d;
    }
}
