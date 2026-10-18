package com.example.easytap.data.model;

/** 方案级别的循环模式。 */
public enum RepeatMode {
    ONCE,      // 整个方案执行 1 轮
    COUNT,     // 执行 repeatCount 轮
    INFINITE   // 无限循环，直到用户手动停止
}
