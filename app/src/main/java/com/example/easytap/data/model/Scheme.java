package com.example.easytap.data.model;

import java.util.List;

/** 方案：一组有序手势事件的容器，是播放与保存的最小单元。 */
public final class Scheme {
    public final long id;
    public final String name;
    public final RepeatMode repeatMode;
    public final int repeatCount;
    public final float loopIntervalSeconds;
    public final long createdAt;
    public final long updatedAt;
    public final long lastRunAt;
    /** v3：录入方向（Configuration.ORIENTATION_*），0=未知。 */
    public final int recordedOrientation;
    /** v3：录入时屏幕宽（px），0=未知。 */
    public final int recordedWidth;
    /** v3：录入时屏幕高（px），0=未知。 */
    public final int recordedHeight;
    /** 有序事件列表。 */
    public final List<GestureEvent> events;

    public Scheme(long id, String name, RepeatMode repeatMode, int repeatCount,
                  float loopIntervalSeconds, long createdAt, long updatedAt, long lastRunAt,
                  int recordedOrientation, int recordedWidth, int recordedHeight,
                  List<GestureEvent> events) {
        this.id = id;
        this.name = name;
        this.repeatMode = repeatMode;
        this.repeatCount = repeatCount;
        this.loopIntervalSeconds = loopIntervalSeconds;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.lastRunAt = lastRunAt;
        this.recordedOrientation = recordedOrientation;
        this.recordedWidth = recordedWidth;
        this.recordedHeight = recordedHeight;
        this.events = events;
    }
}
