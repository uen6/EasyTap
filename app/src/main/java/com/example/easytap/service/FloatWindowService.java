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
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.lifecycle.Observer;

import com.example.easytap.R;
import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.core.OverlayWindow;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.RunnerState;
import com.example.easytap.data.model.Scheme;
import com.example.easytap.data.repo.SchemeRepository;
import com.example.easytap.data.repo.TaskCenter;
import com.example.easytap.engine.SchemeExecutor;
import com.example.easytap.permission.PermissionCenter;
import com.example.easytap.record.PointPicker;
import com.example.easytap.ui.view.CollapsedStripView;
import com.example.easytap.ui.view.FloatPanelView;

import java.util.List;

/** 悬浮窗服务：管理展开面板 / 收起长条的显示与切换。 */
public final class FloatWindowService extends Service {
    private static final String TAG = "FloatWindowService";
    private static final String CHANNEL_ID = "easytap_float";
    private static final int NOTIF_ID = 1002;
    /** 面板 8 秒无操作自动收起为长条。 */
    private static final long AUTO_COLLAPSE_MS = 8000L;

    private static FloatWindowService sInstance;

    private WindowManager wm;
    private FloatPanelView panelView;
    private CollapsedStripView stripView;
    private boolean showing = false;
    private Context appCtx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int dragDx = 0;
    private int dragDy = 0;

    private final Runnable autoCollapseTask = () -> {
        if (!showing) return;
        if (TaskCenter.get(appCtx).panelCollapsed()) return;
        TaskCenter.get(appCtx).setPanelCollapsed(true);
        renderCurrent();
    };
    private Observer<Long> currentIdObserver;

    // ---------- 静态入口 ----------

    /** 按开关、悬浮窗权限、取点状态决定是否显示；不满足时静默忽略。 */
    public static void show(Context ctx) {
        if (!TaskCenter.get(ctx).floatBallEnabled()) return;
        if (!PermissionCenter.canDrawOverlays(ctx)) return;
        if (PointPicker.isPicking()) return;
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

    /** 以 specialUse 前台服务保活（渠道 easytap_float）。 */
    public static void startForegroundSelf(Context ctx) {
        show(ctx);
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
        buildViews();
        currentIdObserver = id -> refreshPanel();
        TaskCenter.get(appCtx).currentIdLive().observeForever(currentIdObserver);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        Notification n = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notif_channel_float))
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

    private void buildViews() {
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
                // 关闭悬浮窗时同步关闭开关，避免主页开关仍显示为开
                TaskCenter.get(appCtx).setFloatBallEnabled(false);
                hide(appCtx);
            }
        });
        panelView.setLoopListener(count -> {
            long id = TaskCenter.get(appCtx).currentId();
            if (id == 0) return;
            Executors.io().execute(() -> SchemeRepository.get(appCtx).updateSchemeCount(id, count));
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
                    toast(R.string.scheme_current_already);
                    scheduleAutoCollapse();
                    return;
                }
                TaskCenter.get(appCtx).load(schemeId);
                panelView.hideSchemeList();
                refreshPanel();
                toast(R.string.scheme_switched);
                scheduleAutoCollapse();
            }

            @Override
            public void onCancelSchemeList() {
                scheduleAutoCollapse();
            }
        });

        stripView = new CollapsedStripView(appCtx);
        stripView.setListener(new CollapsedStripView.Listener() {
            @Override
            public void onClick() {
                TaskCenter.get(appCtx).setPanelCollapsed(false);
                renderCurrent();
            }

            @Override
            public void onDragStart() {
                dragDx = 0;
                dragDy = 0;
            }

            @Override
            public void onDrag(int dx, int dy) {
                dragDx += dx;
                dragDy += dy;
                moveCurrentBy(dx, dy);
            }

            @Override
            public void onDragEnd() {
                if (shouldCloseByDrag()) {
                    hide(appCtx);
                    toast(R.string.float_closed);
                    return;
                }
                snapToEdge();
            }
        });

        SchemeExecutor.get().setStateListener(this::onRunnerState);
    }

    /** 按收起状态重建当前悬浮视图：先摘除已挂载的视图，再挂上对应形态。 */
    private void renderCurrent() {
        if (!showing) return;
        removeViewSafe();
        if (TaskCenter.get(appCtx).panelCollapsed()) {
            showStrip();
        } else {
            showPanel();
        }
    }

    private void showPanel() {
        int w = dp(232);
        WindowManager.LayoutParams lp = buildParams(w, WindowManager.LayoutParams.WRAP_CONTENT);
        positionParams(lp, w, -1);
        addViewSafe(panelView, lp);
        refreshPanel();
        scheduleAutoCollapse();
    }

    /** 收起态：按历史位置是否偏左决定贴哪一侧，纵向位置按安全区夹取。 */
    private void showStrip() {
        int w = dp(48);
        int h = dp(64);
        WindowManager.LayoutParams lp = buildParams(w, h);
        // 收起态始终贴边：按历史位置判断在左侧还是右侧，然后贴到该侧边缘
        int screenW = ScreenMetrics.displayWidth(appCtx);
        int screenH = ScreenMetrics.displayHeight(appCtx);
        int[] insets = ScreenMetrics.safeAreaInsets(appCtx);
        int savedX = TaskCenter.get(appCtx).savedX();
        boolean left = savedX >= 0 && savedX < screenW / 2;
        stripView.setSide(left ? CollapsedStripView.SIDE_LEFT : CollapsedStripView.SIDE_RIGHT);
        lp.x = left ? 0 : screenW - w;
        int savedY = TaskCenter.get(appCtx).savedY();
        int y = savedY >= 0 ? savedY : screenH / 2;
        lp.y = Math.max(insets[0], Math.min(screenH - h - insets[1], y));
        addViewSafe(stripView, lp);
        TaskCenter.get(appCtx).savePosition(lp.x, lp.y);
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

    /** 用当前任务快照刷新面板文字与循环次数；快照与指针不一致时回读数据库。 */
    private void refreshPanel() {
        if (panelView == null) return;
        long id = TaskCenter.get(appCtx).currentId();
        Scheme cur = TaskCenter.get(appCtx).current();
        // 快照可能还是上一个任务的（load 是异步读库），id 不一致时以库为准重建
        if (cur == null || cur.id != id) {
            panelView.renderTask(null, 1);
            if (id != 0) {
                Executors.io().execute(() -> {
                    Scheme s = SchemeRepository.get(appCtx).loadScheme(id);
                    if (s != null) {
                        Executors.main().post(() -> {
                            if (panelView != null) panelView.renderTask(s.name, s.repeatCount);
                        });
                    }
                });
            }
            return;
        }
        panelView.renderTask(cur.name, cur.repeatCount);
    }

    // ---------- 按钮行为 ----------

    private void onPanelStart() {
        long id = TaskCenter.get(appCtx).currentId();
        if (id == 0) {
            toast(R.string.float_no_current_hint);
            return;
        }
        if (!PermissionCenter.get(appCtx).current().canRun()) {
            toast(R.string.perm_a11y_missing);
            return;
        }
        SchemeExecutor.get().start(appCtx, id);
    }

    private void onPanelEditPoints() {
        final long id = TaskCenter.get(appCtx).currentId();
        if (id == 0) {
            toast(R.string.float_no_current_hint);
            return;
        }
        if (!PermissionCenter.canDrawOverlays(appCtx)) {
            toast(R.string.perm_overlay_missing);
            return;
        }
        if (SchemeExecutor.get().isRunning()) {
            toast(R.string.float_running_block_pick);
            return;
        }
        handler.removeCallbacks(autoCollapseTask);
        removeViewSafe();
        Executors.io().execute(() -> {
            Scheme cur = SchemeRepository.get(appCtx).loadScheme(id);
            List<GestureEvent> existing = cur == null ? null : cur.events;
            Executors.main().post(() -> {
                boolean ok = PointPicker.start(appCtx, id, existing, new PointPicker.PickerCallback() {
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
                    toast(R.string.pick_saved);
                    restoreAfterOverlay();
                });
            } catch (Exception e) {
                LogX.w(TAG, "saveEvents failed", e);
                Executors.main().post(() -> {
                    toast(R.string.pick_screen_mismatch);
                    restoreAfterOverlay();
                });
            }
        });
    }

    /** 取点层关闭后，按开关状态恢复悬浮窗。 */
    private void restoreAfterOverlay() {
        if (!TaskCenter.get(appCtx).floatBallEnabled()) return;
        show(appCtx);
        if (showing) {
            renderCurrent();
        }
    }

    // ---------- 状态同步 ----------

    /** 执行状态变化：运行中自动收起为长条，避免面板遮挡被操作的应用。 */
    private void onRunnerState(RunnerState s) {
        if (panelView == null) return;
        boolean running = s != null && s.running;
        panelView.setRunning(running);
        if (running) {
            panelView.renderStatus(getString(R.string.float_status_running, s.currentRound, s.currentEventIndex + 1));
            handler.removeCallbacks(autoCollapseTask);
            // 开始执行时立即收起为贴边长条，不遮挡被操作的应用
            if (!TaskCenter.get(appCtx).panelCollapsed()) {
                TaskCenter.get(appCtx).setPanelCollapsed(true);
                renderCurrent();
            }
        } else {
            panelView.renderStatus(getString(R.string.float_status_idle));
        }
    }

    // ---------- 视图管理 ----------

    private WindowManager.LayoutParams buildParams(int w, int h) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h, OverlayWindow.type(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    /** 把保存的位置换算成展开面板的合法窗口坐标（无历史位置时靠右侧纵向居中）。 */
    private void positionParams(WindowManager.LayoutParams lp, int w, int h) {
        TaskCenter tc = TaskCenter.get(appCtx);
        int x = tc.savedX();
        int y = tc.savedY();
        int[] insets = ScreenMetrics.safeAreaInsets(appCtx);
        int screenW = ScreenMetrics.displayWidth(appCtx);
        int screenH = ScreenMetrics.displayHeight(appCtx);
        int viewH = h > 0 ? h : dp(200);
        if (x < 0) {
            x = screenW - w - dp(12);
        }
        if (y < 0) {
            y = screenH / 2;
        }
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

    /** 拖动结束后吸附到最近一侧边缘，并把最终位置写入持久化。 */
    private void snapToEdge() {
        View current = currentView();
        if (current == null) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) current.getLayoutParams();
        int[] insets = ScreenMetrics.safeAreaInsets(appCtx);
        int screenW = ScreenMetrics.displayWidth(appCtx);
        int screenH = ScreenMetrics.displayHeight(appCtx);
        int w = current.getWidth() > 0 ? current.getWidth() : dp(48);
        boolean left = (lp.x + w / 2) < screenW / 2;

        if (current == stripView) {
            // 收起态：视觉长条贴住屏幕边缘，热区向内侧延伸
            int h = current.getHeight() > 0 ? current.getHeight() : dp(64);
            stripView.setSide(left ? CollapsedStripView.SIDE_LEFT : CollapsedStripView.SIDE_RIGHT);
            lp.x = left ? 0 : screenW - w;
            lp.y = Math.max(insets[0], Math.min(screenH - h - insets[1], lp.y));
        } else {
            // 展开面板：保留一点边距
            int h = current.getHeight() > 0 ? current.getHeight() : dp(200);
            int edge = dp(12);
            lp.x = left ? edge : screenW - w - edge;
            lp.y = Math.max(insets[0], Math.min(screenH - h - insets[1], lp.y));
        }
        try {
            wm.updateViewLayout(current, lp);
        } catch (Exception e) {
            LogX.w(TAG, "snap failed", e);
        }
        TaskCenter.get(appCtx).savePosition(lp.x, lp.y);
    }

    /** 收起态拖到底部关闭：中心距底 < 10% 屏高 且 纵向位移为主。 */
    private boolean shouldCloseByDrag() {
        View current = currentView();
        if (current == null || current != stripView) return false;
        if (!TaskCenter.get(appCtx).panelCollapsed()) return false;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) current.getLayoutParams();
        int h = current.getHeight() > 0 ? current.getHeight() : dp(64);
        int centerY = lp.y + h / 2;
        int screenH = ScreenMetrics.displayHeight(appCtx);
        boolean nearBottom = centerY > screenH - screenH / 10;
        boolean verticalDominant = Math.abs(dragDy) > Math.abs(dragDx) && dragDy > 0;
        return nearBottom && verticalDominant;
    }

    private View currentView() {
        if (panelView != null && panelView.getParent() != null) return panelView;
        if (stripView != null && stripView.getParent() != null) return stripView;
        return null;
    }

    private void addViewSafe(View v, WindowManager.LayoutParams lp) {
        if (v == null || wm == null) return;
        if (v.getParent() != null) {
            // 已挂载：直接更新布局参数，避免沿用过期的旧位置
            try {
                wm.updateViewLayout(v, lp);
                return;
            } catch (Exception e) {
                LogX.w(TAG, "updateViewLayout failed, re-add", e);
                try {
                    wm.removeView(v);
                } catch (Exception ignore) {
                    // ignore
                }
            }
        }
        try {
            wm.addView(v, lp);
        } catch (Exception e) {
            LogX.w(TAG, "addView failed", e);
        }
    }

    private void removeViewSafe() {
        if (wm == null) return;
        // 面板与长条都必须摘除，避免残留其中一个导致收起后位置不更新
        View[] views = new View[]{panelView, stripView};
        for (View v : views) {
            if (v != null && v.getParent() != null) {
                try {
                    wm.removeView(v);
                } catch (Exception e) {
                    LogX.w(TAG, "removeView failed", e);
                }
            }
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.notif_channel_float), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private void toast(int resId) {
        Executors.main().post(() -> Toast.makeText(appCtx, resId, Toast.LENGTH_SHORT).show());
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
