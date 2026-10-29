package com.example.easytap.data.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Converters 往返序列化 + 脏数据降级测试。 */
public class ConvertersTest {

    @Test
    public void pointList_roundTrip() {
        List<GesturePoint> src = new ArrayList<>();
        src.add(new GesturePoint(100.5f, 200.5f, 0L));
        src.add(new GesturePoint(300.5f, 400.5f, 80L));
        String json = Converters.fromPointList(src);
        List<GesturePoint> back = Converters.toPointList(json);
        assertEquals(2, back.size());
        assertEquals(100.5f, back.get(0).x, 0.01f);
        assertEquals(80L, back.get(1).timeOffsetMs);
    }

    @Test
    public void emptyList_roundTrip() {
        assertEquals("[]", Converters.fromPointList(null));
        assertTrue(Converters.toPointList("").isEmpty());
        assertTrue(Converters.toPointList("bad json").isEmpty()); // 解析失败不抛异常
    }

    @Test
    public void gestureType_unknownFallsBackToClick() {
        assertEquals(GestureType.CLICK, Converters.toGestureType("DOUBLE_CLICK"));
        assertEquals(GestureType.CLICK, Converters.toGestureType(null));
        assertEquals(GestureType.SWIPE, Converters.toGestureType("SWIPE"));
        assertEquals(GestureType.WAIT, Converters.toGestureType("WAIT"));
    }

    @Test
    public void gestureType_roundTrip() {
        assertEquals("WAIT", Converters.fromGestureType(GestureType.WAIT));
        assertEquals(GestureType.CLICK, Converters.toGestureType(Converters.fromGestureType(GestureType.CLICK)));
    }
}
