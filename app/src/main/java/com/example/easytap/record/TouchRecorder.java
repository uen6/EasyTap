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
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.service.FloatWindowService;

import java.util.ArrayList;
import java.util.List;

/** 手势录制：捕获层 + 采样 + 事件识别。单例。 */
public final class TouchRecorder implements CaptureOverlay.Listener {
    private static final String TAG = "TouchRecorder";

    public interface RecordCallback {
        void onGestureCountChanged(int count);

        void onFinished(List<GestureEvent> events);
    }

    private static final class Stroke {
        final List<GestureRecognizer.RawPoint> points = new ArrayList<>();
        long startAt;
        long endAt;
    }

    private static TouchRecorder sInstance;

    private final List<GestureRecognizer.RawPoint> currentStroke = new ArrayList<>();
    private final List<Stroke> strokes = new ArrayList<>();
    private long currentStrokeStart = 0L;
    private boolean recording = false;
    private CaptureOverlay overlay;
    private RecordCallback callback;
    private Context appCtx;

    private TouchRecorder() {
    }

    public static TouchRecorder get() {
        if (sInstance == null) {
            synchronized (TouchRecorder.class) {
                if (sInstance == null) {
                    sInstance = new TouchRecorder();
                }
            }
        }
        return sInstance;
    }

    public boolean start(Context ctx, RecordCallback cb) {
        appCtx = ctx.getApplicationContext();
        if (recording) return false;
        if (!PermissionCenter.canDrawOverlays(appCtx)) return false;

        this.callback = cb;
        this.currentStroke.clear();
        this.strokes.clear();
        recording = true;
        SchemeExecutor.markRecording(true);

        overlay = new CaptureOverlay(appCtx, this);
        WindowManager wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
        try {
            wm.addView(overlay, buildParams());
        } catch (Exception e) {
            LogX.e(TAG, "addView failed", e);
            recording = false;
            SchemeExecutor.markRecording(false);
            overlay = null;
            return false;
        }

        FloatWindowService.showRecordingState(appCtx);
        RotationWatcher.get(appCtx).register(rotateListener);
        return true;
    }

    public void stop() {
        if (!recording) return;
        recording = false;
        SchemeExecutor.markRecording(false);
        finishCurrentStroke();
        removeOverlay();
        FloatWindowService.exitRecordingState(appCtx);
        RotationWatcher.get(appCtx).unregister(rotateListener);
        List<GestureEvent> events = buildEvents();
        if (callback != null) {
            callback.onFinished(events);
        }
    }

    public boolean isRecording() {
        return recording;
    }

    // ---------- CaptureOverlay.Listener ----------

    @Override
    public void onStrokeStart(long tMs) {
        currentStroke.clear();
        currentStrokeStart = tMs;
    }

    @Override
    public void onPoint(float x, float y, long tMs) {
        currentStroke.add(new GestureRecognizer.RawPoint(x, y, tMs));
    }

    @Override
    public void onStrokeEnd(long tMs) {
        finishCurrentStroke();
        if (callback != null) callback.onGestureCountChanged(strokes.size());
        if (overlay != null) overlay.updateCount(strokes.size());
    }

    @Override
    public void onDone() {
        stop();
    }

    // ---------- internal ----------

    private void finishCurrentStroke() {
        if (currentStroke.isEmpty()) return;
        Stroke s = new Stroke();
        s.points.addAll(currentStroke);
        s.startAt = currentStrokeStart;
        s.endAt = currentStroke.get(currentStroke.size() - 1).tMs;
        strokes.add(s);
        currentStroke.clear();
    }

    private List<GestureEvent> buildEvents() {
        List<GestureEvent> events = new ArrayList<>();
        long prevEnd = 0L;
        boolean first = true;
        int idx = 0;
        for (Stroke s : strokes) {
            GestureEvent ev = GestureRecognizer.recognize(s.points, s.startAt, s.endAt);
            if (ev == null) continue;
            float delay = 0f;
            if (!first) {
                delay = Math.round((s.startAt - prevEnd) / 100.0) / 10.0f;
            }
            first = false;
            prevEnd = s.endAt;
            events.add(new GestureEvent(0L, 0L, idx++, ev.type, ev.points, ev.durationMs,
                    1, delay, 0f, null));
        }
        return events;
    }

    private void removeOverlay() {
        if (overlay != null) {
            overlay.cancelAutoStop();
            try {
                WindowManager wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
                wm.removeView(overlay);
            } catch (IllegalArgumentException e) {
                LogX.w(TAG, "removeView failed", e);
            }
            overlay = null;
        }
    }

    private final RotationWatcher.OnRotateListener rotateListener = new RotationWatcher.OnRotateListener() {
        @Override
        public void onRotated(int newOrientationDeg) {
            if (!recording) return;
            recording = false;
            SchemeExecutor.markRecording(false);
            currentStroke.clear();
            strokes.clear();
            removeOverlay();
            FloatWindowService.exitRecordingState(appCtx);
            RotationWatcher.get(appCtx).unregister(this);
            if (callback != null) {
                callback.onFinished(new ArrayList<>());
            }
        }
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
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSPARENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        return lp;
    }
}
