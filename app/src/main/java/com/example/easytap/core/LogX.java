package com.example.easytap.core;

import android.util.Log;

import com.example.easytap.BuildConfig;

/** 日志封装：release 仅输出 w/e，d/i 受 BuildConfig.DEBUG 控制。 */
public final class LogX {
    private static final String PREFIX = "EasyTap";

    private LogX() {
    }

    public static void d(String tag, String msg) {
        if (BuildConfig.DEBUG) Log.d(PREFIX + "/" + tag, msg);
    }

    public static void i(String tag, String msg) {
        if (BuildConfig.DEBUG) Log.i(PREFIX + "/" + tag, msg);
    }

    public static void w(String tag, String msg) {
        Log.w(PREFIX + "/" + tag, msg);
    }

    public static void w(String tag, String msg, Throwable t) {
        Log.w(PREFIX + "/" + tag, msg, t);
    }

    public static void e(String tag, String msg, Throwable t) {
        Log.e(PREFIX + "/" + tag, msg, t);
    }
}
