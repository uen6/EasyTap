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
import android.os.IBinder;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import androidx.core.app.NotificationCompat;

import com.example.easytap.R;
import com.example.easytap.core.App;
import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.core.ScreenMetrics;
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

import java.util.ArrayList;

/** 悬浮窗服务：管理展开面板 / 收起圆球 / 录制中态的显示与切换。 */
public final class FloatWindowService extends Service {
    private static final String TAG = "FloatWindowService";
    private static final String CHANNEL_ID = "easytap_float";
    private static final int NOTIF_ID = 1002;

    private static FloatWindowService sInstance;

    private WindowManager wm;
    private FloatPanelView panelView;
    private CollapsedBallView ballView;
    private boolean showing = false;
    private boolean recordingState = false;
    private Context appCtx;

    // ---------- 静态入口 ----------

    public static void show(Context ctx) {
        if (!TaskCenter.get(ctx).floatBallEnabled()) return;
        if (!PermissionCenter.canDrawOverlays(ctx)) return;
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
        if (sInstance != null) {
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
                onPanelStart();
            }

            @Override
            public void onStop() {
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
                removeViewSafe();
                showing = false;
            }
        });
        panelView.setLoopListener(count -> {
            long id = TaskCenter.get(appCtx).currentId();
            if (id != 0) {
                Executors.io().execute(() ->
                        SchemeRepository.get(appCtx).updateSchemeConfig(id, RepeatMode.COUNT, count, 0f));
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
        int w = dp(220);
        WindowManager.LayoutParams lp = buildParams(w, WindowManager.LayoutParams.WRAP_CONTENT);
        positionParams(lp, w, -1);
        addViewSafe(panelView, lp);
        refreshPanel();
    }

    private void showBall() {
        ballView.setRecording(false);
        int d = dp(44);
        WindowManager.LayoutParams lp = buildParams(d, d);
        positionParams(lp, d, d);
        addViewSafe(ballView, lp);
    }

    private void refreshPanel() {
        Scheme cur = TaskCenter.get(appCtx).current();
        if (cur == null) {
            panelView.renderTask(null, 1, false);
        } else {
            panelView.renderTask(cur.name, cur.repeatCount, cur.repeatMode == RepeatMode.INFINITE);
        }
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
        SchemeExecutor.get().start(appCtx, id);
    }

    private void onPanelRecord() {
        long id = TaskCenter.get(appCtx).currentId();
        if (id == 0) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(appCtx)) {
            toast(R.string.toast_please_grant_overlay);
            return;
        }
        boolean ok = TouchRecorder.get().start(appCtx, new TouchRecorder.RecordCallback() {
            @Override
            public void onGestureCountChanged(int count) {
            }

            @Override
            public void onFinished(java.util.List<com.example.easytap.data.model.GestureEvent> events) {
                if (events == null || events.isEmpty()) {
                    toast(R.string.toast_rotated_rec_cancelled);
                    return;
                }
                long cid = TaskCenter.get(appCtx).currentId();
                if (cid == 0) return;
                Executors.io().execute(() -> {
                    SchemeRepository repo = SchemeRepository.get(appCtx);
                    SchemeRepository.ScreenMatch m = repo.checkScreenMatch(cid);
                    if (m == SchemeRepository.ScreenMatch.MISMATCH_ORIENTATION
                            || m == SchemeRepository.ScreenMatch.MISMATCH_SIZE) {
                        Executors.main().post(() -> toast(R.string.toast_screen_mismatch));
                        return;
                    }
                    repo.appendEvents(cid, events);
                });
            }
        });
        if (ok) {
            switchToRecording();
        }
    }

    private void onPanelEditPoints() {
        long id = TaskCenter.get(appCtx).currentId();
        Scheme cur = TaskCenter.get(appCtx).current();
        if (cur == null) {
            toast(R.string.toast_please_load_scheme);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(appCtx)) {
            toast(R.string.toast_please_grant_overlay);
            return;
        }
        removeViewSafe();
        showing = false;
        PointPicker.start(appCtx, cur.events, new PointPicker.PickerCallback() {
            @Override
            public void onPointCountChanged(int count) {
            }

            @Override
            public void onFinished(java.util.List<com.example.easytap.data.model.GestureEvent> events) {
                long cid = TaskCenter.get(appCtx).currentId();
                if (cid == 0) return;
                Executors.io().execute(() -> SchemeRepository.get(appCtx).saveEvents(cid, events));
            }

            @Override
            public void onCancelled() {
                toast(R.string.toast_rotated_pick_cancelled);
            }
        });
    }

    // ---------- 状态同步 ----------

    private void onRunnerState(RunnerState s) {
        if (panelView != null) {
            panelView.setRunning(s.running);
            if (s.running) {
                panelView.renderStatus(getString(R.string.float_running_round, s.currentRound));
            } else {
                panelView.renderStatus(getString(R.string.float_idle));
            }
        }
    }

    // ---------- 视图管理 ----------

    private WindowManager.LayoutParams buildParams(int w, int h) {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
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
        if (h == 0) h = dp(44);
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
