package com.example.easytap.engine;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;

import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.service.AutoClickAccessibilityService;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 单事件执行器：延迟 + 派发（或 WAIT 等待），回调驱动、串行、不阻塞主线程。 */
public final class GestureEngine {
    private static final String TAG = "GestureEngine";
    private static final long TIMEOUT_MS = 8000;

    public interface Callback {
        void onEventStart(int index, GestureEvent event);

        void onEventFinish(int index, GestureEvent event);

        void onError(int index, String reason);
    }

    private volatile boolean canceled = false;
    /** 当前挂起的延迟/等待任务，取消时一并中断，避免停止后还冒出一次点击。 */
    private volatile ScheduledFuture<?> pending;

    /** 重置取消标记。只能由 SchemeExecutor.begin() 调用一次。 */
    public void reset() {
        canceled = false;
        cancelPending();
    }

    /**
     * 执行单个事件（WAIT 只等待不派发）；已取消时直接回调 onComplete。
     * @param event 待执行事件
     * @param index 事件在方案内的序号，原样回传给回调
     * @param cb 事件开始/结束/出错回调，可为 null
     * @param onComplete 事件处理完毕后继续下一步的回调
     */
    public void run(GestureEvent event, int index, Callback cb, Runnable onComplete) {
        run(event, index, -1L, cb, onComplete);
    }

    /**
     * 同上，但可覆盖事件自带的前置延迟。
     * @param preDelayMs >=0 时使用该值作为前置延迟；<0 时使用 event.delaySeconds
     */
    public void run(GestureEvent event, int index, long preDelayMs, Callback cb, Runnable onComplete) {
        if (canceled) {
            call(onComplete);
            return;
        }
        long delayMs = preDelayMs >= 0L ? preDelayMs : Math.round(event.delaySeconds * 1000);
        schedule(() -> Executors.main().post(() -> doRun(event, index, cb, onComplete)), delayMs);
    }

    /** 请求中止：置取消标记 + cancel 掉已排期的 ScheduledFuture；不中断已派发的手势。 */
    public void cancel() {
        canceled = true;
        cancelPending();
    }

    private void doRun(GestureEvent event, int index, Callback cb, Runnable onComplete) {
        if (canceled) {
            call(onComplete);
            return;
        }
        if (event.type == GestureType.WAIT) {
            runWait(event, index, cb, onComplete);
            return;
        }
        runDispatch(event, index, cb, onComplete);
    }

    /** WAIT：只等待 durationMs，不派发手势。 */
    private void runWait(GestureEvent event, int index, Callback cb, Runnable onComplete) {
        if (cb != null) cb.onEventStart(index, event);
        long waitMs = Math.max(0L, event.durationMs);
        schedule(() -> Executors.main().post(() -> {
            if (canceled) {
                call(onComplete);
                return;
            }
            if (cb != null) cb.onEventFinish(index, event);
            call(onComplete);
        }), waitMs);
    }

    private void runDispatch(GestureEvent event, int index, Callback cb, Runnable onComplete) {
        AutoClickAccessibilityService svc = AutoClickAccessibilityService.instance();
        if (svc == null || !AutoClickAccessibilityService.isConnected()) {
            if (cb != null) cb.onError(index, "a11y disconnected");
            call(onComplete);
            return;
        }
        GestureDescription desc;
        try {
            desc = GestureBuilder.build(event);
        } catch (Exception e) {
            LogX.w(TAG, "build gesture failed", e);
            if (cb != null) cb.onError(index, "build failed");
            call(onComplete);
            return;
        }
        if (cb != null) cb.onEventStart(index, event);

        final AtomicBoolean finished = new AtomicBoolean(false);
        // 8 秒超时保护：既无 onCompleted 也无 onCancelled 时强制进入下一步，避免流程卡死。
        Executors.main().postDelayed(() -> {
            if (finished.compareAndSet(false, true)) {
                LogX.w(TAG, "dispatch timeout, force next");
                if (cb != null) cb.onEventFinish(index, event);
                call(onComplete);
            }
        }, TIMEOUT_MS);

        boolean ok = svc.dispatch(desc, new AccessibilityService.GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                if (finished.compareAndSet(false, true)) {
                    if (cb != null) cb.onEventFinish(index, event);
                    call(onComplete);
                }
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                if (finished.compareAndSet(false, true)) {
                    if (cb != null) cb.onError(index, "gesture cancelled");
                    call(onComplete);
                }
            }
        }, Executors.main());

        if (!ok) {
            if (finished.compareAndSet(false, true)) {
                if (cb != null) cb.onError(index, "dispatch failed");
                call(onComplete);
            }
        }
    }

    private void cancelPending() {
        ScheduledFuture<?> f = pending;
        if (f != null) {
            f.cancel(false);
            pending = null;
        }
    }

    private void call(Runnable r) {
        if (r != null) Executors.main().post(r);
    }

    /** 把任务排到下一次延迟执行；0 或负值视为立即执行。 */
    private void schedule(Runnable r, long delayMs) {
        pending = Executors.timer().schedule(r, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
    }
}
