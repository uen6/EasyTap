package com.example.easytap.record;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowManager;

import com.example.easytap.core.LogX;
import com.example.easytap.core.OverlayWindow;
import com.example.easytap.core.RotationWatcher;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.permission.PermissionCenter;

import java.util.List;

/** 全屏取点入口。start/stop/cancel/isPicking 均为静态。 */
public final class PointPicker {
    private static final String TAG = "PointPicker";

    public interface PickerCallback {
        /** 触摸类事件数（不含 WAIT）。 */
        void onPointCountChanged(int count);

        /** 含原样保留的 WAIT 事件。 */
        void onFinished(List<GestureEvent> events);

        void onCancelled();
    }

    private static PointPickerOverlay sOverlay;
    private static PickerCallback sCallback;
    private static Context sCtx;

    private PointPicker() {
    }

    /**
     * 进入取点模式。
     * @return false = 权限或前置条件不满足（调用方负责提示）。
     */
    public static boolean start(Context ctx, long schemeId, List<GestureEvent> existing, PickerCallback cb) {
        if (sOverlay != null) return false;
        if (!PermissionCenter.canDrawOverlays(ctx)) return false;
        sCtx = OverlayWindow.context(ctx);
        sCallback = cb;

        PointPickerOverlay overlay = new PointPickerOverlay(sCtx, existing, new PointPickerOverlay.Listener() {
            @Override
            public void onCountChanged(int count) {
                if (sCallback != null) sCallback.onPointCountChanged(count);
            }

            @Override
            public void onDone(List<GestureEvent> events) {
                // 先回调：此时取点遮罩仍可见，调用方拉起 Activity / 前台服务时享有
                // 「本应用存在可见窗口」豁免，规避 Android 12+ 的后台启动限制；随后再移除遮罩。
                if (sCallback != null) sCallback.onFinished(events);
                cleanup();
            }

            @Override
            public void onCancel() {
                if (sCallback != null) sCallback.onCancelled();
                cleanup();
            }
        });
        sOverlay = overlay;
        WindowManager wm = OverlayWindow.windowManager(sCtx);
        try {
            wm.addView(overlay, buildParams());
        } catch (Exception e) {
            LogX.e(TAG, "addView failed", e);
            cleanup();
            return false;
        }
        RotationWatcher.get(ctx.getApplicationContext()).register(rotateListener);
        LogX.i(TAG, "picker started, schemeId=" + schemeId + " existing=" + (existing == null ? 0 : existing.size()));
        return true;
    }

    /** 等同点「完成」：移除遮罩并回调 onFinished，保存由调用方执行。 */
    public static void stop() {
        if (sOverlay != null) sOverlay.requestDone();
    }

    /** 放弃本次取点，移除遮罩，回调 onCancelled()。 */
    public static void cancel() {
        if (sOverlay != null) sOverlay.requestCancel();
    }

    public static boolean isPicking() {
        return sOverlay != null;
    }

    private static void cleanup() {
        if (sOverlay != null) {
            try {
                WindowManager wm = OverlayWindow.windowManager(sCtx);
                wm.removeView(sOverlay);
            } catch (IllegalArgumentException e) {
                LogX.w(TAG, "removeView failed", e);
            }
            sOverlay = null;
        }
        RotationWatcher.get(sCtx).unregister(rotateListener);
        LogX.i(TAG, "picker stopped");
    }

    private static final RotationWatcher.OnRotateListener rotateListener = deg -> {
        if (sOverlay != null) sOverlay.requestCancel();
    };

    private static WindowManager.LayoutParams buildParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                OverlayWindow.type(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                PixelFormat.TRANSPARENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) {
            // 覆盖到挖孔区域，保证窗口原点为屏幕 (0,0)；否则真机上窗口被内缩会让坐标整体偏移
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }
}
