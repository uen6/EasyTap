package com.example.easytap.data.model;

import java.util.List;

/** 方案：有序事件的容器，播放与保存的最小单元。 */
public final class Scheme {
    public final long id;
    public final String name;
    public final int repeatCount;
    public final long createdAt;
    public final long updatedAt;
    /** 0 = 从未播放。 */
    public final long lastRunAt;
    /** 录入方向：0=未知，1=竖屏，2=横屏。 */
    public final int recordedOrientation;
    /** 录入时屏幕宽（px），0=未知。 */
    public final int recordedWidth;
    /** 录入时屏幕高（px），0=未知。 */
    public final int recordedHeight;
    /** 按 orderIndex 升序。 */
    public final List<GestureEvent> events;

    public Scheme(long id, String name, int repeatCount, long createdAt, long updatedAt,
                  long lastRunAt, int recordedOrientation, int recordedWidth, int recordedHeight,
                  List<GestureEvent> events) {
        this.id = id;
        this.name = name;
        this.repeatCount = repeatCount;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.lastRunAt = lastRunAt;
        this.recordedOrientation = recordedOrientation;
        this.recordedWidth = recordedWidth;
        this.recordedHeight = recordedHeight;
        this.events = events;
    }
}
