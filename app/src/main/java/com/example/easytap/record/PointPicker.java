package com.example.easytap.record;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowManager;

import com.example.easytap.core.LogX;
import com.example.easytap.core.RotationWatcher;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.engine.SchemeExecutor;

import java.util.List;

/** 全屏取点入口。start/stop/cancel/isPicking 均为静态。 */
public final class PointPicker {
    private static final String TAG = "PointPicker";

    public interface PickerCallback {
        void onPointCountChanged(int count);

        void onFinished(List<GestureEvent> events);

        void onCancelled();
    }

    private static PointPickerOverlay sOverlay;
    private static PickerCallback sCallback;
    private static Context sCtx;

    private PointPicker() {
    }

    public static boolean start(Context ctx, List<GestureEvent> existing, PickerCallback cb) {
        if (sOverlay != null) return false;
        sCtx = ctx.getApplicationContext();
        sCallback = cb;
        SchemeExecutor.markPicking(true);

        PointPickerOverlay overlay = new PointPickerOverlay(sCtx, existing, new PointPickerOverlay.Listener() {
            @Override
            public void onDone(List<GestureEvent> events) {
                cleanup();
                if (sCallback != null) sCallback.onFinished(events);
            }

            @Override
            public void onCancel() {
                cleanup();
                if (sCallback != null) sCallback.onCancelled();
            }
        });
        sOverlay = overlay;
        WindowManager wm = (WindowManager) sCtx.getSystemService(Context.WINDOW_SERVICE);
        try {
            wm.addView(overlay, buildParams());
        } catch (Exception e) {
            LogX.e(TAG, "addView failed", e);
            cleanup();
            return false;
        }
        RotationWatcher.get(sCtx).register(rotateListener);
        return true;
    }

    public static void stop() {
        if (sOverlay != null) sOverlay.requestDone();
    }

    public static void cancel() {
        if (sOverlay != null) sOverlay.requestCancel();
    }

    public static boolean isPicking() {
        return sOverlay != null;
    }

    private static void cleanup() {
        if (sOverlay != null) {
            try {
                WindowManager wm = (WindowManager) sCtx.getSystemService(Context.WINDOW_SERVICE);
                wm.removeView(sOverlay);
            } catch (IllegalArgumentException e) {
                LogX.w(TAG, "removeView failed", e);
            }
            sOverlay = null;
        }
        SchemeExecutor.markPicking(false);
        RotationWatcher.get(sCtx).unregister(rotateListener);
    }

    private static final RotationWatcher.OnRotateListener rotateListener = deg -> {
        if (sOverlay != null) sOverlay.requestCancel();
    };

    private static WindowManager.LayoutParams buildParams() {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                PixelFormat.TRANSPARENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }
}
