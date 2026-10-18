package com.example.easytap.data.model;

/** 手势轨迹中的一个坐标点。经 Gson 序列化为 points_json 存储。 */
public final class GesturePoint {
    /** 屏幕绝对像素 X（录入当时的屏幕方向）。 */
    public final float x;
    /** 屏幕绝对像素 Y。 */
    public final float y;
    /** 相对本次手势"按下"的时间偏移（毫秒）；仅录制产生，手工编辑为 0。 */
    public final long timeOffsetMs;

    public GesturePoint(float x, float y, long timeOffsetMs) {
        this.x = x;
        this.y = y;
        this.timeOffsetMs = timeOffsetMs;
    }
}
