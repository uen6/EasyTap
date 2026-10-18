package com.example.easytap.record;

import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;

import java.util.ArrayList;
import java.util.List;

/** 手势识别：原始点序列 → 单个 GestureEvent（按 R3 判定类型、抽稀、裁剪时长）。 */
public final class GestureRecognizer {

    public static final class RawPoint {
        public final float x;
        public final float y;
        public final long tMs;

        public RawPoint(float x, float y, long tMs) {
            this.x = x;
            this.y = y;
            this.tMs = tMs;
        }
    }

    private GestureRecognizer() {
    }

    /** 单个 stroke → GestureEvent；delaySeconds 由 TouchRecorder 后续计算。 */
    public static GestureEvent recognize(List<RawPoint> raw, long startAt, long endAt) {
        if (raw == null || raw.isEmpty()) return null;
        float maxDist = 0f;
        RawPoint first = raw.get(0);
        for (RawPoint p : raw) {
            maxDist = Math.max(maxDist, dist(p, first));
        }
        long duration = Math.max(0L, endAt - startAt);

        GestureType type;
        long durationMs;
        if (maxDist < 24f) {
            if (duration <= 300L) {
                type = GestureType.CLICK;
                durationMs = 80L; // 固定，不采用实际时长
            } else {
                type = GestureType.LONG_PRESS;
                durationMs = clamp(duration, 300L, 5000L);
            }
        } else {
            type = GestureType.SWIPE;
            durationMs = clamp(duration, 50L, 10000L);
        }

        List<GesturePoint> points = decimate(raw, startAt);
        return new GestureEvent(0L, 0L, 0, type, points, durationMs, 1, 0f, 0f, null);
    }

    /** 抽稀：保留首尾；相邻 <8px 且 <8ms 丢弃后点；>60 等距抽样保留 60。 */
    private static List<GesturePoint> decimate(List<RawPoint> raw, long startAt) {
        List<RawPoint> filtered = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            RawPoint p = raw.get(i);
            if (i == 0 || i == raw.size() - 1) {
                filtered.add(p);
                continue;
            }
            RawPoint prev = filtered.get(filtered.size() - 1);
            if (dist(p, prev) < 8f && (p.tMs - prev.tMs) < 8L) {
                continue; // 丢弃后点
            }
            filtered.add(p);
        }
        if (filtered.size() > 60) {
            filtered = equalSample(filtered, 60);
        }
        List<GesturePoint> points = new ArrayList<>();
        for (RawPoint p : filtered) {
            points.add(new GesturePoint(p.x, p.y, p.tMs - startAt));
        }
        return points;
    }

    private static List<RawPoint> equalSample(List<RawPoint> src, int max) {
        List<RawPoint> out = new ArrayList<>();
        int n = src.size();
        out.add(src.get(0));
        for (int i = 1; i < max - 1; i++) {
            int idx = (int) Math.round((double) i * (n - 1) / (max - 1));
            out.add(src.get(idx));
        }
        out.add(src.get(n - 1));
        return out;
    }

    private static float dist(RawPoint a, RawPoint b) {
        float dx = a.x - b.x;
        float dy = a.y - b.y;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static long clamp(long v, long min, long max) {
        return Math.max(min, Math.min(v, max));
    }
}
