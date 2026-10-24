package com.example.easytap.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import androidx.core.app.NotificationCompat;
import androidx.lifecycle.Observer;

import com.example.easytap.R;
import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.RepeatMode;
import com.example.easytap.data.model.RunnerState;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.data.repo.TaskCenter;
import com.example.easytap.engine.SchemeExecutor;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.record.PointPicker;
import com.example.easytap.record.TouchRecorder;
import com.example.easytap.ui.view.CollapsedBallView;
import com.example.easytap.ui.view.FloatPanelView;

import java.util.List;

/** 悬浮窗服务：管理展开面板 / 收起圆球 / 录制中态的显示与切换。 */
public final class FloatWindowService extends Service {
    private static final String TAG = "FloatWindowService";
    private static final String CHANNEL_ID = "easytap_float";
    private static final int NOTIF_ID = 1002;
    /** 面板 8 秒无操作自动收起为圆球（06-ui-testing §4.1）。 */
    private static final long AUTO_COLLAPSE_MS = 8000L;

    private static FloatWindowService sInstance;

    private WindowManager wm;
    private FloatPanelView panelView;
    private CollapsedBallView ballView;
    private boolean showing = false;
    private boolean recordingState = false;
    private Context appCtx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autoCollapseTask = () -> {
        if (!showing || recordingState) return;
        if (TaskCenter.get(appCtx).panelCollapsed()) return;
        TaskCenter.get(appCtx).setPanelCollapsed(true);
        renderCurrent();
    };
    private Observer<Long> currentIdObserver;

    // ---------- 静态入口 ----------

    public static void show(Context ctx) {
        if (!TaskCenter.get(ctx).floatBallEnabled()) return;
        if (!PermissionCenter.canDrawOverlays(ctx)) return;
        // 取点 / 录制期间互斥，避免面板压在取点层或采集层之上
        if (SchemeExecutor.isPicking() || SchemeExecutor.isRecording()) return;
        Intent it = new Intent(ctx, FloatWindowService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(it);
            } else {
                ctx.startService(it);
            }
        } catch (Exception e) {
            LogX.w(TAG, "start service failed", e);
        }
    }

    public static void hide(Context ctx) {
        if (ctx == null) return;
        if (sInstance != null) {
            sInstance.handler.removeCallbacks(sInstance.autoCollapseTask);
            sInstance.removeViewSafe();
            sInstance.showing = false;
        }
        try {
            ctx.stopService(new Intent(ctx, FloatWindowService.class));
        } catch (Exception e) {
            LogX.w(TAG, "stop service failed", e);
        }
    }

    public static boolean isShowing() {
        return sInstance != null && sInstance.showing;
    }

    public static void startForegroundSelf(Context ctx) {
        show(ctx);
    }

    public static void showRecordingState(Context ctx) {
        if (sInstance != null && sInstance.showing) {
            sInstance.switchToRecording();
        }
    }

    public static void exitRecordingState(Context ctx) {
        if (sInstance != null) {
            sInstance.recordingState = false;
            sInstance.renderCurrent();
        }
    }

    // ---------- 生命周期 ----------

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        appCtx = getApplicationContext();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildPanelAndBall();
        currentIdObserver = id -> refreshPanel();
        TaskCenter.get(appCtx).currentIdLive().observeForever(currentIdObserver);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        Notification n = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.float_ball_switch))
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            LogX.w(TAG, "startForeground failed", e);
        }
        if (!showing) {
            showing = true;
            renderCurrent();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(autoCollapseTask);
        if (currentIdObserver != null) {
            TaskCenter.get(appCtx).currentIdLive().removeObserver(currentIdObserver);
            currentIdObserver = null;
        }
        removeViewSafe();
        showing = false;
        sInstance = null;
        stopForeground(true);
    }

    // ---------- 视图 ----------

    private void buildPanelAndBall() {
        panelView = new FloatPanelView(appCtx);
        panelView.setActionListener(new FloatPanelView.ActionListener() {
            @Override
            public void onStart() {
                scheduleAutoCollapse();
                onPanelStart();
            }

            @Override
            public void onStop() {
                scheduleAutoCollapse();
                SchemeExecutor.get().stop();
            }

            @Override
            public void onRecord() {
                onPanelRecord();
            }

            @Override
            public void onEditPoints() {
                onPanelEditPoints();
            }

            @Override
            public void onCollapse() {
                TaskCenter.get(appCtx).setPanelCollapsed(true);
                renderCurrent();
            }

            @Override
            public void onClose() {
                // 仅隐藏本次；全局开关不变（下次退出 App 仍会出现）
                hide(appCtx);
            }
        });
        panelView.setLoopListener(count -> {
            long id = TaskCenter.get(appCtx).currentId();
            if (id == 0) return;
            Executors.io().execute(() -> {
                SchemeRepository repo = SchemeRepository.get(appCtx);
                Scheme cur = repo.loadScheme(id);
                if (cur == null) return;
                RepeatMode mode = count <= 1 ? RepeatMode.ONCE : RepeatMode.COUNT;
                repo.updateSchemeConfig(id, mode, count, cur.loopIntervalSeconds);
            });
            scheduleAutoCollapse();
        });
        panelView.setDragListener(new FloatPanelView.DragListener() {
            @Override
            public void onDrag(int dx, int dy) {
                handler.removeCallbacks(autoCollapseTask);
                moveCurrentBy(dx, dy);
            }

            @Override
            public void onDragEnd() {
                snapToEdge();
                scheduleAutoCollapse();
            }
        });
        panelView.setInteractionListener(this::scheduleAutoCollapse);
        panelView.setSchemeSwitchListener(new FloatPanelView.SchemeSwitchListener() {
            @Override
            public void onOpenSchemeList() {
                loadSchemesForPanel();
            }

            @Override
            public void onSchemeSelected(long schemeId) {
                if (schemeId == TaskCenter.get(appCtx).currentId()) {
                    panelView.hideSchemeList();
                    toast(R.string.toast_already_current);
                    scheduleAutoCollapse();
                    return;
                }
                TaskCenter.get(appCtx).load(schemeId);
                panelView.hideSchemeList();
                refreshPanel();
                toast(R.string.toast_loaded);
                scheduleAutoCollapse();
            }

            @Override
            public void onCancelSchemeList() {
                scheduleAutoCollapse();
            }
        });

        ballView = new CollapsedBallView(appCtx);
        ballView.setListener(new CollapsedBallView.Listener() {
            @Override
            public void onClick() {
                if (recordingState) {
                    TouchRecorder.get().stop();
                    return;
                }
                TaskCenter.get(appCtx).setPanelCollapsed(false);
                renderCurrent();
            }

            @Override
            public void onDragStart() {
            }

            @Override
            public void onDrag(int dx, int dy) {
                moveCurrentBy(dx, dy);
            }

            @Override
            public void onDragEnd() {
                snapToEdge();
            }
        });

        // 状态监听
        SchemeExecutor.get().setStateListener(this::onRunnerState);
    }

    private void renderCurrent() {
        if (!showing) return;
        removeViewSafe();
        if (recordingState) {
            switchToRecording();
            return;
        }
        if (TaskCenter.get(appCtx).panelCollapsed()) {
            showBall();
        } else {
            showPanel();
        }
    }

    private void switchToRecording() {
        // 幂等：已在录制态时不要重复 addView，否则 WindowManager 会抛 "child already has a parent"
        if (recordingState && ballView.getParent() != null) return;
        handler.removeCallbacks(autoCollapseTask);
        removeViewSafe();
        recordingState = true;
        ballView.setRecording(true);
        int d = dp(44);
        WindowManager.LayoutParams lp = buildParams(d, d);
        positionParams(lp, d, d);
        addViewSafe(ballView, lp);
    }

    private void showPanel() {
        ballView.setRecording(false);
        int w = dp(232);
        WindowManager.LayoutParams lp = buildParams(w, WindowManager.LayoutParams.WRAP_CONTENT);
        positionParams(lp, w, -1);
        addViewSafe(panelView, lp);
        refreshPanel();
        scheduleAutoCollapse();
    }

    private void showBall() {
        ballView.setRecording(false);
        int d = dp(44);
        WindowManager.LayoutParams lp = buildParams(d, d);
        positionParams(lp, d, d);
        addViewSafe(ballView, lp);
    }

    private void scheduleAutoCollapse() {
        handler.removeCallbacks(autoCollapseTask);
        handler.postDelayed(autoCollapseTask, AUTO_COLLAPSE_MS);
    }

    /** 悬浮窗内快捷切换方案：后台读全部方案 → 面板内展示列表。 */
    private void loadSchemesForPanel() {
        Executors.io().execute(() -> {
            List<Scheme> list = SchemeRepository.get(appCtx).loadSchemesSync();
            Executors.main().post(() -> {
                panelView.showSchemeList(list, TaskCenter.get(appCtx).currentId());
                scheduleAutoCollapse();
            });
        });
    }

    private void refreshPanel() {
        if (panelView == null || recordingState) return;
        long id = TaskCenter.get(appCtx).currentId();
        Scheme cur = TaskCenter.get(appCtx).current();
        // 快照可能还是上一个任务的（load 是异步读库），id 不一致时以库为准重建
        if (cur == null || cur.id != id) {
            panelView.renderTask(null, 1, false);
            if (id != 0) {
                Executors.io().execute(() -> {
                    Scheme s = SchemeRepository.get(appCtx).loadScheme(id);
                    if (s != null) {
                        Executors.main().post(() -> {
                            if (panelView != null && !recordingState) {
                                panelView.renderTask(s.name, s.repeatCount,
                                        s.repeatMode == RepeatMode.INFINITE);
                            }
                        });
                    }
                });
            }
            return;
        }
        panelView.renderTask(cur.name, cur.repeatCount, cur.repeatMode == RepeatMode.INFINITE);
    }

    // ---------- 按钮行为 ----------

    private void onPanelStart() {
        long id = TaskCenter.get(appCtx).currentId();
        if (id == 0) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.get(appCtx).current().canRun()) {
            toast(R.string.toast_please_enable_a11y);
            return;
        }
        if (SchemeExecutor.isRecording()) {
            toast(R.string.toast_please_end_record);
            return;
        }
        if (SchemeExecutor.isPicking()) {
            toast(R.string.toast_please_end_pick);
            return;
        }
        if (!SchemeExecutor.get().start(appCtx, id)) {
            toast(R.string.toast_please_enable_a11y);
        }
    }

    private void onPanelRecord() {
        final long id = TaskCenter.get(appCtx).currentId();
        if (id == 0) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(appCtx)) {
            toast(R.string.toast_please_grant_overlay);
            return;
        }
        if (SchemeExecutor.get().isRunning()) {
            toast(R.string.toast_please_end_record);
            return;
        }
        if (SchemeExecutor.isPicking()) {
            toast(R.string.toast_please_end_pick);
            return;
        }
        boolean ok = TouchRecorder.get().start(appCtx, new TouchRecorder.RecordCallback() {
            @Override
            public void onGestureCountChanged(int count) {
            }

            @Override
            public void onFinished(List<GestureEvent> events) {
                onRecordFinished(id, events);
            }
        });
        if (ok) {
            switchToRecording();
        } else {
            toast(R.string.toast_please_grant_overlay);
        }
    }

    /** 录制结束后追加到当前任务，并恢复悬浮窗。 */
    private void onRecordFinished(long schemeId, List<GestureEvent> events) {
        recordingState = false;
        if (events == null || events.isEmpty()) {
            toast(R.string.toast_record_empty);
            restoreAfterOverlay();
            return;
        }
        Executors.io().execute(() -> {
            SchemeRepository repo = SchemeRepository.get(appCtx);
            SchemeRepository.ScreenMatch m = repo.checkScreenMatch(schemeId);
            if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                    || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
                Executors.main().post(() -> {
                    toast(R.string.toast_screen_mismatch);
                    restoreAfterOverlay();
                });
                return;
            }
            repo.appendEvents(schemeId, events);
            Executors.main().post(() -> {
                toast(R.string.toast_recorded);
                restoreAfterOverlay();
            });
        });
    }

    private void onPanelEditPoints() {
        final long id = TaskCenter.get(appCtx).currentId();
        if (id == 0) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(appCtx)) {
            toast(R.string.toast_please_grant_overlay);
            return;
        }
        if (SchemeExecutor.get().isRunning()) {
            toast(R.string.toast_please_end_record);
            return;
        }
        // 先隐藏悬浮窗（M07 §7：与取点层互斥），再用「库里的最新事件」初始化取点层
        handler.removeCallbacks(autoCollapseTask);
        removeViewSafe();
        Executors.io().execute(() -> {
            Scheme cur = SchemeRepository.get(appCtx).loadScheme(id);
            List<GestureEvent> existing = cur == null ? null : cur.events;
            Executors.main().post(() -> {
                boolean ok = PointPicker.start(appCtx, existing, new PointPicker.PickerCallback() {
                    @Override
                    public void onPointCountChanged(int count) {
                    }

                    @Override
                    public void onFinished(List<GestureEvent> events) {
                        savePicked(id, events);
                    }

                    @Override
                    public void onCancelled() {
                        restoreAfterOverlay();
                    }
                });
                if (!ok) {
                    restoreAfterOverlay();
                }
            });
        });
    }

    private void savePicked(long schemeId, List<GestureEvent> events) {
        Executors.io().execute(() -> {
            try {
                SchemeRepository.get(appCtx).saveEvents(schemeId, events);
                Executors.main().post(() -> {
                    toast(R.string.toast_saved);
                    restoreAfterOverlay();
                });
            } catch (Exception e) {
                LogX.w(TAG, "saveEvents failed", e);
                Executors.main().post(() -> {
                    toast(R.string.toast_screen_mismatch);
                    restoreAfterOverlay();
                });
            }
        });
    }

    /** 取点/录制层关闭后，按开关状态恢复悬浮窗。 */
    private void restoreAfterOverlay() {
        if (!TaskCenter.get(appCtx).floatBallEnabled()) return;
        show(appCtx);
        // 服务可能已在运行，直接重绘
        if (showing) {
            renderCurrent();
        }
    }

    // ---------- 状态同步 ----------

    private void onRunnerState(RunnerState s) {
        if (panelView == null) return;
        boolean running = s != null && s.running;
        panelView.setRunning(running);
        if (running) {
            panelView.renderStatus(getString(R.string.float_running_round, s.currentRound));
            handler.removeCallbacks(autoCollapseTask);
        } else {
            panelView.renderStatus(getString(R.string.float_idle));
        }
    }

    // ---------- 视图管理 ----------

    private WindowManager.LayoutParams buildParams(int w, int h) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h, buildType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    private int buildType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void positionParams(WindowManager.LayoutParams lp, int w, int h) {
        TaskCenter tc = TaskCenter.get(appCtx);
        int x = tc.savedX();
        int y = tc.savedY();
        if (x < 0) {
            x = ScreenMetrics.displayWidth(appCtx) - w - dp(8);
        }
        if (y < 0) {
            y = ScreenMetrics.displayHeight(appCtx) / 2;
        }
        // 夹到安全区域内，避免拖出屏幕后无法再操作
        int[] insets = ScreenMetrics.safeAreaInsets(appCtx);
        int screenW = ScreenMetrics.displayWidth(appCtx);
        int screenH = ScreenMetrics.displayHeight(appCtx);
        int viewH = h > 0 ? h : dp(180);
        x = Math.max(0, Math.min(screenW - w, x));
        y = Math.max(insets[0], Math.min(screenH - viewH - insets[1], y));
        lp.x = x;
        lp.y = y;
    }

    private void moveCurrentBy(int dx, int dy) {
        View current = currentView();
        if (current == null) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) current.getLayoutParams();
        lp.x += dx;
        lp.y += dy;
        try {
            wm.updateViewLayout(current, lp);
        } catch (Exception e) {
            LogX.w(TAG, "updateViewLayout failed", e);
        }
    }

    private void snapToEdge() {
        View current = currentView();
        if (current == null) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) current.getLayoutParams();
        int w = current.getWidth();
        int h = current.getHeight();
        if (w == 0) w = dp(44);
        if (h == 0) h = dp(180);
        int[] insets = ScreenMetrics.safeAreaInsets(appCtx);
        int screenW = ScreenMetrics.displayWidth(appCtx);
        int screenH = ScreenMetrics.displayHeight(appCtx);
        int centerX = lp.x + w / 2;
        int edge = dp(8);
        lp.x = centerX < screenW / 2 ? edge : screenW - w - edge;
        int minY = insets[0];
        int maxY = screenH - h - insets[1];
        lp.y = Math.max(minY, Math.min(maxY, lp.y));
        try {
            wm.updateViewLayout(current, lp);
        } catch (Exception e) {
            LogX.w(TAG, "snap failed", e);
        }
        TaskCenter.get(appCtx).savePosition(lp.x, lp.y);
    }

    private View currentView() {
        if (panelView != null && panelView.getParent() != null) return panelView;
        if (ballView != null && ballView.getParent() != null) return ballView;
        return null;
    }

    private void addViewSafe(View v, WindowManager.LayoutParams lp) {
        if (v.getParent() != null) return;
        try {
            wm.addView(v, lp);
        } catch (Exception e) {
            LogX.w(TAG, "addView failed", e);
        }
    }

    private void removeViewSafe() {
        View current = currentView();
        if (current != null) {
            try {
                wm.removeView(current);
            } catch (IllegalArgumentException e) {
                LogX.w(TAG, "removeView failed", e);
            }
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.float_ball_switch),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private void toast(int resId) {
        Executors.main().post(() ->
                android.widget.Toast.makeText(appCtx, resId, android.widget.Toast.LENGTH_SHORT).show());
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
