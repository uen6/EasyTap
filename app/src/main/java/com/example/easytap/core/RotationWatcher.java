package com.example.easytap.core;

import android.content.Context;
import android.content.res.Configuration;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * 屏幕方向变化监听与分发（进程内单例）。R1-5「旋转即取消进行中的录制/播放/取点」的统一分发点。
 * 由 App 的 ComponentCallbacks#onConfigurationChanged 驱动；内部比较方向是否真的变了，未变则不分发。
 * 监听方用弱引用持有，避免泄漏 Activity/Service。
 */
public final class RotationWatcher {
    public interface OnRotateListener {
        void onRotated(int newOrientationDeg);
    }

    private static RotationWatcher sInstance;
    private final List<WeakReference<OnRotateListener>> listeners = new ArrayList<>();
    private int lastOrientation = -1;

    public static RotationWatcher get(Context ctx) {
        if (sInstance == null) {
            sInstance = new RotationWatcher();
        }
        return sInstance;
    }

    public void register(OnRotateListener l) {
        if (l == null) return;
        for (WeakReference<OnRotateListener> ref : listeners) {
            if (ref.get() == l) return;
        }
        listeners.add(new WeakReference<>(l));
    }

    public void unregister(OnRotateListener l) {
        for (int i = listeners.size() - 1; i >= 0; i--) {
            OnRotateListener cur = listeners.get(i).get();
            if (cur == null || cur == l) listeners.remove(i);
        }
    }

    /** 由 App 的 onConfigurationChanged 驱动。 */
    public void onConfigurationChanged(Configuration newConfig) {
        int o = newConfig.orientation;
        if (o != lastOrientation) {
            lastOrientation = o;
            int deg = orientationToDeg(o);
            for (int i = listeners.size() - 1; i >= 0; i--) {
                OnRotateListener l = listeners.get(i).get();
                if (l == null) {
                    listeners.remove(i);
                    continue;
                }
                l.onRotated(deg);
            }
        }
    }

    private static int orientationToDeg(int o) {
        if (o == Configuration.ORIENTATION_LANDSCAPE) return 90;
        if (o == Configuration.ORIENTATION_PORTRAIT) return 0;
        return -1;
    }
}
