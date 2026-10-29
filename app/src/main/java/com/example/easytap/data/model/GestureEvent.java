package com.example.easytap.data.model;

import java.util.List;

/** 一次原子操作事件（点击 / 滑动 / 等待）+ 轨迹点 + 时长 + 前置延迟。 */
public final class GestureEvent {
    /** 本地自增 ID，0 表示新建。 */
    public final long id;
    /** 所属方案 ID。 */
    public final long schemeId;
    /** 方案内顺序，0 起、连续唯一。 */
    public final int orderIndex;
    /** 事件类型。 */
    public final GestureType type;
    /** 轨迹点；WAIT 为空列表（不得为 null）。 */
    public final List<GesturePoint> points;
    /** 手势按压时长 / WAIT 等待时长（毫秒）。 */
    public final long durationMs;
    /** 本事件执行前的等待秒数，取点自动生成。 */
    public final float delaySeconds;

    public GestureEvent(long id, long schemeId, int orderIndex, GestureType type,
                        List<GesturePoint> points, long durationMs, float delaySeconds) {
        this.id = id;
        this.schemeId = schemeId;
        this.orderIndex = orderIndex;
        this.type = type;
        this.points = points;
        this.durationMs = durationMs;
        this.delaySeconds = delaySeconds;
    }
}
