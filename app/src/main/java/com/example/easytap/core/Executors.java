package com.example.easytap.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 线程池提供者：io（单线程串行，DB 操作）、timer（定时调度）、main（主线程 Handler）。
 * 类名与 java.util.concurrent.Executors 同名，文件内引用 JDK 类必须写全限定名。
 */
public final class Executors {
    private static final ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final ScheduledExecutorService TIMER = java.util.concurrent.Executors.newScheduledThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Executors() {
    }

    public static ExecutorService io() {
        return IO;
    }

    public static ScheduledExecutorService timer() {
        return TIMER;
    }

    public static Handler main() {
        return MAIN;
    }
}
