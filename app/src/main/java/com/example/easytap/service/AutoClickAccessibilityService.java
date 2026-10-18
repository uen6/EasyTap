package com.example.easytap.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.os.Handler;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.Nullable;

import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.permission.PermissionCenter;

/** 无障碍服务：持有 dispatchGesture 能力，不持有任何业务逻辑。 */
public final class AutoClickAccessibilityService extends AccessibilityService {
    private static final String TAG = "A11yService";
    private static volatile AutoClickAccessibilityService sInstance;
    private static volatile boolean sConnected;
    private static volatile Runnable sOnDisconnect;

    public static boolean isConnected() {
        return sInstance != null && sConnected;
    }

    public static AutoClickAccessibilityService instance() {
        return sInstance;
    }

    /** 注册「服务断开」回调；B4 由 SchemeExecutor 注册。传 null 注销。 */
    public static void setOnDisconnectListener(@Nullable Runnable l) {
        sOnDisconnect = l;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        sConnected = true;
        PermissionCenter.get(this).refresh();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 空实现，仅判活
    }

    @Override
    public void onInterrupt() {
        LogX.w(TAG, "onInterrupt");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        sInstance = null;
        sConnected = false;
        Runnable l = sOnDisconnect;
        if (l != null) Executors.main().post(l);
        PermissionCenter.get(this).refresh();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        sInstance = null;
        sConnected = false;
        Runnable l = sOnDisconnect;
        if (l != null) Executors.main().post(l);
        super.onDestroy();
    }

    /**
     * 注入一个手势（必须在主线程调用）。
     * @return false 表示服务未就绪 / 参数非法 / 抛异常，调用方应视为失败。
     */
    public boolean dispatch(GestureDescription desc,
                            GestureResultCallback cb,
                            Handler handler) {
        if (sInstance == null || !sConnected) return false;
        if (desc == null) return false;
        try {
            boolean ok = sInstance.dispatchGesture(desc,
                    cb,
                    handler == null ? Executors.main() : handler);
            if (!ok) LogX.w(TAG, "dispatchGesture returned false");
            return ok;
        } catch (IllegalStateException e) {
            LogX.e(TAG, "dispatchGesture IllegalStateException", e);
            return false;
        }
    }
}
