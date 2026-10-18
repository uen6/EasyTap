package com.example.easytap.data.model;

/** 手势类型。v3 已删除 DOUBLE_CLICK（决策 7）。 */
public enum GestureType {
    CLICK,       // 点击：按下→抬起，位移小、时长短
    LONG_PRESS,  // 长按：按下→保持→抬起
    SWIPE        // 滑动：按下→移动（多点）→抬起
}
