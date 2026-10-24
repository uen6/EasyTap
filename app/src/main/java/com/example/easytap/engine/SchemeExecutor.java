package com.example.easytap.engine;

import android.content.Context;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.easytap.R;
import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.core.RotationWatcher;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.RepeatMode;
import com.example.easytap.data.model.RunnerState;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.service.AutoClickAccessibilityService;
import com.example.easytap.service.RunnerForegroundService;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 方案执行器：编排整个方案的执行顺序、循环与停止。进程内单例。 */
public final class SchemeExecutor {
    private static final String TAG = "SchemeExecutor";

    public interface StateListener {
        void onChanged(RunnerState s);
    }

    public interface CancelListener {
        void onCancelled(String reason);
    }

    private static SchemeExecutor sInstance;
    /** 录制/取点互斥标志，由 TouchRecorder / PointPicker 设置，避免 B4 依赖 B5/B6b。 */
    private static final AtomicBoolean sRecording = new AtomicBoolean(false);
    private static final AtomicBoolean sPicking = new AtomicBoolean(false);

    private final MutableLiveData<RunnerState> stateLive = new MutableLiveData<>(RunnerState.idle());
    private final GestureEngine gestureEngine = new GestureEngine();

    private volatile boolean running = false;
    private volatile long runningSchemeId = 0;
    private volatile int currentRound = 0;
    private volatile int currentEventIndex = -1;
    private volatile int totalEvents = 0;
    private volatile Scheme currentScheme;
    private volatile java.util.concurrent.ScheduledFuture<?> loopFuture;
    private Context appCtx;
    private StateListener stateListener;
    private CancelListener cancelListener;
    private final RotationWatcher.OnRotateListener rotateListener = deg -> {
        if (running) {
            stop();
            RunnerForegroundService.stop(appCtx);
            if (cancelListener != null) cancelListener.onCancelled("屏幕方向已改变，播放已停止");
        }
    };

    private SchemeExecutor() {
    }

    public static SchemeExecutor get() {
        if (sInstance == null) {
            synchronized (SchemeExecutor.class) {
                if (sInstance == null) {
                    sInstance = new SchemeExecutor();
                    sInstance.initHooks();
                }
            }
        }
        return sInstance;
    }

    /** 由 TouchRecorder / PointPicker 标记录制/取点状态，用于 R6 同步互斥。 */
    public static void markRecording(boolean on) {
        sRecording.set(on);
    }

    public static void markPicking(boolean on) {
        sPicking.set(on);
    }

    /** 当前是否处于录制中（供悬浮窗互斥判断）。 */
    public static boolean isRecording() {
        return sRecording.get();
    }

    /** 当前是否处于取点中（供悬浮窗互斥判断）。 */
    public static boolean isPicking() {
        return sPicking.get();
    }

    private void initHooks() {
        // 服务断开 → 停止（解耦 B3→B4：服务通过回调通知，而非直接依赖）
        AutoClickAccessibilityService.setOnDisconnectListener(this::stop);
    }

    public LiveData<RunnerState> state() {
        return stateLive;
    }

    /**
     * 启动方案。true = 已受理（进入异步加载校验），false = 同步阶段即被拒绝。
     * 最终成败以 state() 的 RunnerState 为准。
     */
    public boolean start(Context ctx, long schemeId) {
        appCtx = ctx.getApplicationContext();
        if (running) stop();
        if (!PermissionCenter.get(appCtx).current().canRun()) {
            setState(RunnerState.stopped("请先开启无障碍服务"));
            return false;
        }
        if (sRecording.get()) {
            setState(RunnerState.stopped("请先结束录制"));
            return false;
        }
        if (sPicking.get()) {
            setState(RunnerState.stopped("请先结束取点"));
            return false;
        }
        SchemeRepository repo = SchemeRepository.get(appCtx);
        Executors.io().execute(() -> {
            Scheme scheme = repo.loadScheme(schemeId);
            if (scheme == null || scheme.events.isEmpty()) {
                Executors.main().post(() -> setState(RunnerState.stopped("方案为空")));
                return;
            }
            SchemeRepository.ScreenMatch m = repo.checkScreenMatch(schemeId);
            if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                    || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
                Executors.main().post(() ->
                        setState(RunnerState.stopped("方案坐标与当前屏幕不匹配，请在录入时的方向/尺寸下播放")));
                return;
            }
            for (GestureEvent e : scheme.events) {
                if (e.points == null || e.points.isEmpty()) {
                    Executors.main().post(() -> setState(RunnerState.stopped("存在超出屏幕的坐标")));
                    return;
                }
                GesturePoint p = e.points.get(0);
                if (!ScreenMetrics.inScreen(appCtx, p.x, p.y)) {
                    Executors.main().post(() -> setState(RunnerState.stopped("存在超出屏幕的坐标")));
                    return;
                }
            }
            Executors.main().post(() -> begin(scheme));
        });
        return true;
    }

    private void begin(Scheme scheme) {
        currentScheme = scheme;
        runningSchemeId = scheme.id;
        running = true;
        currentRound = 1;
        currentEventIndex = 0;
        totalEvents = scheme.events.size();
        gestureEngine.reset();
        RotationWatcher.get(appCtx).register(rotateListener);
        RunnerForegroundService.start(appCtx, scheme.name);
        setState(RunnerState.running(scheme.id, 1, 0, totalEvents,
                "第 1 轮 · 事件 1/" + totalEvents));
        toast(appCtx.getString(R.string.toast_started_named, scheme.name));
        LogX.i(TAG, "begin scheme=" + scheme.id + " events=" + totalEvents);
        runRound();
    }

    public void stop() {
        if (!running) return;
        LogX.i(TAG, "stop requested, round=" + currentRound);
        running = false;
        currentScheme = null;
        cancelLoopTask();
        gestureEngine.cancel();
        RunnerForegroundService.stop(appCtx);
        RotationWatcher.get(appCtx).unregister(rotateListener);
        setState(RunnerState.stopped("已停止"));
    }

    public boolean isRunning() {
        return running;
    }

    public void setStateListener(StateListener l) {
        this.stateListener = l;
    }

    public void setCancelListener(CancelListener l) {
        this.cancelListener = l;
    }

    private final GestureEngine.Callback engineCallback = new GestureEngine.Callback() {
        @Override
        public void onEventStart(int index, GestureEvent event) {
            setState(RunnerState.running(runningSchemeId, currentRound, index, totalEvents,
                    "第 " + currentRound + " 轮 · 事件 " + (index + 1) + "/" + totalEvents));
        }

        @Override
        public void onEventProgress(int index, int done, int total) {
            // 无需更新
        }

        @Override
        public void onEventFinish(int index, GestureEvent event) {
            // 无需更新
        }

        @Override
        public void onError(int index, String reason) {
            LogX.w(TAG, "event " + index + " error: " + reason);
        }
    };

    private void runRound() {
        if (!running) {
            finish();
            return;
        }
        runEventAtIndex(0);
    }

    private void runEventAtIndex(int i) {
        if (!running) {
            finish();
            return;
        }
        Scheme scheme = currentScheme;
        if (i >= scheme.events.size()) {
            boolean more = scheme.repeatMode == RepeatMode.INFINITE
                    || (scheme.repeatMode == RepeatMode.COUNT && currentRound < scheme.repeatCount);
            if (!more) {
                finish();
                return;
            }
            currentRound++;
            RunnerForegroundService.updateProgress(appCtx, "第 " + currentRound + " 轮");
            long loopMs = Math.round(scheme.loopIntervalSeconds * 1000);
            cancelLoopTask();
            if (loopMs <= 0) {
                Executors.main().post(this::runRound);
            } else {
                loopFuture = Executors.timer().schedule(
                        () -> Executors.main().post(this::runRound),
                        loopMs, TimeUnit.MILLISECONDS);
            }
            return;
        }
        currentEventIndex = i;
        GestureEvent ev = scheme.events.get(i);
        gestureEngine.run(ev, i, engineCallback, () -> runEventAtIndex(i + 1));
    }

    private void finish() {
        running = false;
        currentScheme = null;
        runningSchemeId = 0;
        currentRound = 0;
        currentEventIndex = -1;
        totalEvents = 0;
        cancelLoopTask();
        RotationWatcher.get(appCtx).unregister(rotateListener);
        RunnerForegroundService.stop(appCtx);
        setState(RunnerState.idle());
        toast(appCtx.getString(R.string.toast_finished));
        LogX.i(TAG, "finished");
    }

    private void cancelLoopTask() {
        java.util.concurrent.ScheduledFuture<?> f = loopFuture;
        if (f != null) {
            f.cancel(false);
            loopFuture = null;
        }
    }

    private void toast(String msg) {
        Executors.main().post(() ->
                android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_SHORT).show());
    }

    private void setState(RunnerState s) {
        stateLive.postValue(s);
        StateListener l = stateListener;
        if (l != null) {
            Executors.main().post(() -> l.onChanged(s));
        }
    }
}
