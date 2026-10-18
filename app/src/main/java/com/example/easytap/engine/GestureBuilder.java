package com.example.easytap.engine;

import android.accessibilityservice.GestureDescription;
import android.graphics.Path;

import com.example.easytap.core.LogX;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;

/** 业务模型 → 系统对象：GestureEvent → GestureDescription。 */
public final class GestureBuilder {
    private static final String TAG = "GestureBuilder";

    private GestureBuilder() {
    }

    public static GestureDescription build(GestureEvent event) {
        return build(event, 1f, 1f);
    }

    /** 按屏幕缩放（预留）。 */
    public static GestureDescription build(GestureEvent event, float scaleX, float scaleY) {
        if (event == null || event.points == null || event.points.isEmpty()) {
            throw new IllegalArgumentException("empty points");
        }
        Path path = new Path();
        GesturePoint p0 = event.points.get(0);
        path.moveTo(p0.x * scaleX, p0.y * scaleY);
        if (event.type == GestureType.SWIPE && event.points.size() > 1) {
            for (int i = 1; i < event.points.size(); i++) {
                GesturePoint p = event.points.get(i);
                path.lineTo(p.x * scaleX, p.y * scaleY);
            }
        } else {
            path.lineTo(p0.x * scaleX, p0.y * scaleY);
        }
        long d = clampDuration(event.type, event.durationMs);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, d);
        return new GestureDescription.Builder().addStroke(stroke).build();
    }

    /** v3 双层防护：UI 拦截之外，Builder 内再裁剪 durationMs（下限 1）。 */
    private static long clampDuration(GestureType type, long durationMs) {
        long max;
        switch (type) {
            case LONG_PRESS:
                max = 5000;
                break;
            case SWIPE:
                max = 10000;
                break;
            case CLICK:
            default:
                max = 1000;
                break;
        }
        long d = Math.max(1L, Math.min(durationMs, max));
        if (d != durationMs) {
            LogX.w(TAG, "durationMs clamped: " + durationMs + " -> " + d);
        }
        return d;
    }
}
