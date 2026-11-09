package com.example.easytap.engine;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.easytap.R;
import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.core.RotationWatcher;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.data.model.RunnerState;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.record.PointPicker;
import com.example.easytap.service.AutoClickAccessibilityService;
import com.example.easytap.service.RunnerForegroundService;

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
    private final MutableLiveData<RunnerState> stateLive = new MutableLiveData<>(RunnerState.idle());
    private final GestureEngine gestureEngine = new GestureEngine();

    private volatile boolean running = false;
    private volatile long runningSchemeId = 0;
    private volatile int currentRound = 0;
    private volatile int currentEventIndex = -1;
    private volatile int totalEvents = 0;
    private volatile Scheme currentScheme;
    private volatile Context appCtx;
    private StateListener stateListener;
    private CancelListener cancelListener;

    private final RotationWatcher.OnRotateListener rotateListener = deg -> {
        if (running) {
            stopForReason(R.string.run_rotate_stopped, true);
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

    private void initHooks() {
        // 服务断开 → 停止（解耦：服务通过回调通知，而非直接依赖引擎）
        AutoClickAccessibilityService.setOnDisconnectListener(() -> {
            if (running) {
                stopForReason(R.string.run_a11y_disconnected, false);
            }
        });
    }

    public LiveData<RunnerState> state() {
        return stateLive;
    }

    /**
     * 启动某方案。
     * @return true = 已受理（进入异步加载与校验）；false = 同步阶段即被拒绝。
     */
    public boolean start(Context ctx, long schemeId) {
        appCtx = ctx.getApplicationContext();
        if (running) {
            // R10-4：运行中启动另一方案 → 先停止当前再启动新的
            stopForReason(R.string.run_preempted, true);
        }
        if (!PermissionCenter.get(appCtx).current().canRun()) {
            setState(RunnerState.stopped(text(R.string.perm_a11y_missing)));
            return false;
        }
        if (PointPicker.isPicking()) {
            setState(RunnerState.stopped(text(R.string.run_picking_busy)));
            return false;
        }
        SchemeRepository repo = SchemeRepository.get(appCtx);
        Executors.io().execute(() -> {
            Scheme scheme = repo.loadScheme(schemeId);
            if (scheme == null || scheme.events.isEmpty()) {
                postState(RunnerState.stopped(text(R.string.run_empty)));
                return;
            }
            SchemeRepository.ScreenMatch m = repo.checkScreenMatch(schemeId);
            if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                    || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
                postState(RunnerState.stopped(text(R.string.run_screen_mismatch)));
                return;
            }
            for (GestureEvent e : scheme.events) {
                if (e.type == GestureType.WAIT) continue; // WAIT 跳过坐标校验
                if (e.points.isEmpty() || !ScreenMetrics.inScreen(appCtx, e.points.get(0).x, e.points.get(0).y)) {
                    postState(RunnerState.stopped(text(R.string.run_out_of_screen)));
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
        Executors.io().execute(() -> SchemeRepository.get(appCtx).touchLastRunAt(scheme.id));
        setState(RunnerState.running(scheme.id, 1, 0, totalEvents, ""));
        toast(text(R.string.run_started, scheme.name));
        LogX.i(TAG, "begin scheme=" + scheme.id + " events=" + totalEvents);
        runRound();
    }

    /** 用户停止（R10）：任意轮次立即生效。 */
    public void stop() {
        if (!running) return;
        stopForReason(R.string.run_stopped, false);
    }

    public boolean isRunning() {
        return running;
    }

    public void setStateListener(@Nullable StateListener l) {
        this.stateListener = l;
    }

    public void setCancelListener(@Nullable CancelListener l) {
        this.cancelListener = l;
    }

    // ---------- 停止逻辑 ----------

    private void stopForReason(int reasonRes, boolean externalCancel) {
        LogX.i(TAG, "stop, reasonRes=" + reasonRes);
        running = false;
        currentScheme = null;
        runningSchemeId = 0;
        currentRound = 0;
        currentEventIndex = -1;
        totalEvents = 0;
        gestureEngine.cancel();
        RunnerForegroundService.stop(appCtx);
        RotationWatcher.get(appCtx).unregister(rotateListener);
        setState(RunnerState.stopped(text(reasonRes)));
        toast(text(reasonRes));
        if (externalCancel && cancelListener != null) {
            cancelListener.onCancelled(text(reasonRes));
        }
    }

    // ---------- 轮次执行 ----------

    private final GestureEngine.Callback engineCallback = new GestureEngine.Callback() {
        @Override
        public void onEventStart(int index, GestureEvent event) {
            setState(RunnerState.running(runningSchemeId, currentRound, index, totalEvents, ""));
        }

        @Override
        public void onEventFinish(int index, GestureEvent event) {
            // 状态已由 onEventStart 维护，无需额外更新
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
        if (scheme == null) {
            finish();
            return;
        }
        if (i >= scheme.events.size()) {
            if (currentRound >= scheme.repeatCount) {
                finish();
                return;
            }
            currentRound++;
            RunnerForegroundService.updateProgress(appCtx, text(R.string.notif_runner_title, scheme.name, currentRound));
            runRound();
            return;
        }
        currentEventIndex = i;
        GestureEvent ev = scheme.events.get(i);
        // 两个触摸事件之间若没有等待事件，间隔按默认 500ms（更长的旧间隔保留）；
        // 首个事件、WAIT 事件、以及紧跟在 WAIT 之后的触摸事件都不额外延迟。
        long preDelay = 0L;
        if (ev.type != GestureType.WAIT && i > 0) {
            GestureEvent prev = scheme.events.get(i - 1);
            if (prev.type != GestureType.WAIT) {
                preDelay = Math.max(500L, Math.round(ev.delaySeconds * 1000));
            }
        }
        gestureEngine.run(ev, i, preDelay, engineCallback, () -> runEventAtIndex(i + 1));
    }

    private void finish() {
        running = false;
        currentScheme = null;
        runningSchemeId = 0;
        currentRound = 0;
        currentEventIndex = -1;
        totalEvents = 0;
        RotationWatcher.get(appCtx).unregister(rotateListener);
        RunnerForegroundService.stop(appCtx);
        setState(RunnerState.idle());
        toast(text(R.string.run_finished));
        LogX.i(TAG, "finished");
    }

    // ---------- 工具 ----------

    private void setState(RunnerState s) {
        stateLive.postValue(s);
        StateListener l = stateListener;
        if (l != null) {
            Executors.main().post(() -> l.onChanged(s));
        }
    }

    private void postState(RunnerState s) {
        Executors.main().post(() -> setState(s));
    }

    private void toast(String msg) {
        if (msg == null || msg.isEmpty()) return;
        Executors.main().post(() ->
                android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_SHORT).show());
    }

    private String text(int res) {
        return appCtx == null ? "" : appCtx.getString(res);
    }

    private String text(int res, Object... args) {
        return appCtx == null ? "" : appCtx.getString(res, args);
    }
}
