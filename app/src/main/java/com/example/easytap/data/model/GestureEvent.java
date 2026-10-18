package com.example.easytap.data.model;

import java.util.List;

/** 一次原子手势事件（点击/长按/滑动）+ 重复次数 + 延迟。 */
public final class GestureEvent {
    /** 本地自增 ID，0 表示新建。 */
    public final long id;
    /** 所属方案 ID。 */
    public final long schemeId;
    /** 在方案中的顺序，从 0 开始。 */
    public final int orderIndex;
    /** 手势类型。 */
    public final GestureType type;
    /** 轨迹点；CLICK/LONG_PRESS 只需 1 个点。 */
    public final List<GesturePoint> points;
    /** 手势持续时间（毫秒）。 */
    public final long durationMs;
    /** 该事件连续触发次数，1~9999。 */
    public final int repeatCount;
    /** 执行本事件之前等待的秒数，0~3600。 */
    public final float delaySeconds;
    /** 同一事件多次 repeat 之间的间隔（秒），默认 0。 */
    public final float intervalSeconds;
    /** 用户备注，可空。 */
    public final String remark;

    public GestureEvent(long id, long schemeId, int orderIndex, GestureType type,
                        List<GesturePoint> points, long durationMs, int repeatCount,
                        float delaySeconds, float intervalSeconds, String remark) {
        this.id = id;
        this.schemeId = schemeId;
        this.orderIndex = orderIndex;
        this.type = type;
        this.points = points;
        this.durationMs = durationMs;
        this.repeatCount = repeatCount;
        this.delaySeconds = delaySeconds;
        this.intervalSeconds = intervalSeconds;
        this.remark = remark;
    }
}
