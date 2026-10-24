package com.example.easytap.record;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GestureType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** GestureRecognizer 核心判定算法单元测试（JVM，无 Android 依赖）。 */
public class GestureRecognizerTest {

    private List<GestureRecognizer.RawPoint> line(float x1, float y1, float x2, float y2, int n, long t0) {
        List<GestureRecognizer.RawPoint> raw = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            float t = (float) i / n;
            raw.add(new GestureRecognizer.RawPoint(
                    x1 + (x2 - x1) * t, y1 + (y2 - y1) * t, t0 + i * 10L));
        }
        return raw;
    }

    @Test
    public void click_whenSmallDisplacementAndShortDuration() {
        List<GestureRecognizer.RawPoint> raw = line(100, 100, 105, 102, 5, 0L);
        GestureEvent ev = GestureRecognizer.recognize(raw, 0L, 100L);
        assertEquals(GestureType.CLICK, ev.type);
        assertEquals(100L, ev.durationMs); // v4：保留真实按压时长（80~1000ms）
        assertEquals(1, ev.repeatCount);
    }

    @Test
    public void longPress_fallsBackToClick() {
        // v4：取消「长按」类型，按住不动也记 CLICK，但保留真实时长（上限 1000ms）
        List<GestureRecognizer.RawPoint> raw = line(100, 100, 103, 101, 10, 0L);
        GestureEvent ev = GestureRecognizer.recognize(raw, 0L, 1000L);
        assertEquals(GestureType.CLICK, ev.type);
        assertEquals(1000L, ev.durationMs);
    }

    @Test
    public void shortTap_clickUsesMinimumDuration() {
        List<GestureRecognizer.RawPoint> raw = line(100, 100, 101, 100, 3, 0L);
        GestureEvent ev = GestureRecognizer.recognize(raw, 0L, 30L);
        assertEquals(GestureType.CLICK, ev.type);
        assertEquals(80L, ev.durationMs); // 下限 80ms
    }

    @Test
    public void swipe_whenLargeDisplacement() {
        List<GestureRecognizer.RawPoint> raw = line(100, 100, 300, 500, 20, 0L);
        GestureEvent ev = GestureRecognizer.recognize(raw, 0L, 400L);
        assertEquals(GestureType.SWIPE, ev.type);
        assertEquals(400L, ev.durationMs);
    }

    @Test
    public void swipe_durationClampedToMax() {
        List<GestureRecognizer.RawPoint> raw = line(100, 100, 300, 500, 20, 0L);
        GestureEvent ev = GestureRecognizer.recognize(raw, 0L, 20000L);
        assertEquals(GestureType.SWIPE, ev.type);
        assertEquals(10000L, ev.durationMs); // 上限 10000
    }

    @Test
    public void decimate_keepsPointCountWithin60() {
        // 200 个点的大滑动，抽稀后应 ≤ 60
        List<GestureRecognizer.RawPoint> raw = line(0, 0, 1000, 1000, 200, 0L);
        GestureEvent ev = GestureRecognizer.recognize(raw, 0L, 2000L);
        assertTrue(ev.points.size() <= 60);
        // 首尾点保留
        assertEquals(0f, ev.points.get(0).x, 0.01f);
        assertEquals(1000f, ev.points.get(ev.points.size() - 1).x, 0.01f);
    }

    @Test
    public void nullInput_returnsNull() {
        assertNull(GestureRecognizer.recognize(null, 0L, 100L));
        assertNull(GestureRecognizer.recognize(new ArrayList<>(), 0L, 100L));
    }
}
