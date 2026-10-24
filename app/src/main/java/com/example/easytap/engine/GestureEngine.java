package com.example.easytap.engine;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.os.Handler;

import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.service.AutoClickAccessibilityService;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 单事件执行器：含 repeatCount 与 intervalSeconds，回调驱动、串行、不阻塞主线程。 */
public final class GestureEngine {
    private static final String TAG = "GestureEngine";
    private static final long TIMEOUT_MS = 8000;

    public interface Callback {
        void onEventStart(int index, GestureEvent event);

        void onEventProgress(int index, int done, int total);

        void onEventFinish(int index, GestureEvent event);

        void onError(int index, String reason);
    }

    private volatile boolean canceled = false;
    /** 当前挂起的下一次派发任务，取消时一并中断，避免停止后还冒出一次点击。 */
    private volatile java.util.concurrent.ScheduledFuture<?> pending;

    /** 开始执行一个新方案前重置取消标记（只能由方案级编排调用，不能每个事件都重置）。 */
    public void reset() {
        canceled = false;
        cancelPending();
    }

    /** 执行单个事件（含 repeatCount 与 intervalSeconds）。 */
    public void run(GestureEvent event, int index, Callback cb, Runnable onComplete) {
        if (canceled) {
            call(onComplete);
            return;
        }
        long delayMs = Math.round(event.delaySeconds * 1000);
        schedule(() -> Executors.main().post(() -> doRun(event, index, 0, cb, onComplete)), delayMs);
    }

    /** 请求中止（不中断已派发的手势，仅阻止后续派发）。 */
    public void cancel() {
        canceled = true;
        cancelPending();
        LogX.i(TAG, "cancelled");
    }

    private void cancelPending() {
        java.util.concurrent.ScheduledFuture<?> f = pending;
        if (f != null) {
            f.cancel(false);
            pending = null;
        }
    }

    private void doRun(GestureEvent event, int index, int done, Callback cb, Runnable onComplete) {
        if (canceled) {
            call(onComplete);
            return;
        }
        AutoClickAccessibilityService svc = AutoClickAccessibilityService.instance();
        if (svc == null || !AutoClickAccessibilityService.isConnected()) {
            if (cb != null) cb.onError(index, "无障碍服务已断开");
            call(onComplete);
            return;
        }
        if (cb != null) cb.onEventStart(index, event);

        GestureDescription desc;
        try {
            desc = GestureBuilder.build(event);
        } catch (Exception e) {
            if (cb != null) cb.onError(index, "手势构造失败");
            call(onComplete);
            return;
        }

        final Handler main = Executors.main();
        final AtomicBoolean finished = new AtomicBoolean(false);

        // 8 秒超时保护：既无 onCompleted 也无 onCancelled 时强制进入下一步，避免流程卡死。
        main.postDelayed(() -> {
            if (finished.compareAndSet(false, true)) {
                LogX.w(TAG, "dispatch timeout, force next");
                onRepDone(event, index, done, cb, onComplete);
            }
        }, TIMEOUT_MS);

        boolean ok = svc.dispatch(desc, new AccessibilityService.GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                if (finished.compareAndSet(false, true)) {
                    onRepDone(event, index, done, cb, onComplete);
                }
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                if (finished.compareAndSet(false, true)) {
                    if (cb != null) cb.onError(index, "手势被系统取消");
                    onRepDone(event, index, done, cb, onComplete);
                }
            }
        }, main);

        if (!ok) {
            if (finished.compareAndSet(false, true)) {
                if (cb != null) cb.onError(index, "派发失败");
                onRepDone(event, index, done, cb, onComplete);
            }
        }
    }

    private void onRepDone(GestureEvent event, int index, int done, Callback cb, Runnable onComplete) {
        int completed = done + 1;
        if (cb != null) cb.onEventProgress(index, completed, event.repeatCount);
        if (canceled || completed >= event.repeatCount) {
            if (!canceled && cb != null) cb.onEventFinish(index, event);
            call(onComplete);
            return;
        }
        long intervalMs = Math.round(event.intervalSeconds * 1000);
        schedule(() -> Executors.main().post(() -> doRun(event, index, completed, cb, onComplete)), intervalMs);
    }

    private void call(Runnable r) {
        if (r != null) Executors.main().post(r);
    }

    private void schedule(Runnable r, long delayMs) {
        if (delayMs <= 0) {
            pending = Executors.timer().schedule(r, 0, TimeUnit.MILLISECONDS);
        } else {
            pending = Executors.timer().schedule(r, delayMs, TimeUnit.MILLISECONDS);
        }
    }
}
