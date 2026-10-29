package com.example.easytap.data.model;

/** 手势事件类型。 */
public enum GestureType {
    /** 点击：单点，durationMs 固定 80。 */
    CLICK,
    /** 滑动：起点 + 终点，durationMs 为拖动时长。 */
    SWIPE,
    /** 等待：无轨迹点，durationMs 即等待毫秒。 */
    WAIT
}
