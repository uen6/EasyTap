package com.example.easytap.record;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.example.easytap.R;
import com.example.easytap.core.LogX;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.ui.view.PathLayerView;
import com.example.easytap.ui.view.PointMarkerView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 全屏取点遮罩：半透明 + 顶部操作条（含状态栏内边距）+ 类型切换胶囊 + 轨迹层 + 点标记。
 *
 * <p>坐标有两套空间，必须严格区分：
 * <ul>
 *   <li><b>屏幕坐标</b>（{@code getRawX/Y}）：写进 GestureEvent，最终交给 dispatchGesture；</li>
 *   <li><b>局部坐标</b>（屏幕坐标 − 根视图在屏幕上的位置）：用于摆放标记与轨迹，
 *       否则 overlay 窗口一旦不在屏幕原点，标记就会和手指位置错开。</li>
 * </ul>
 */
public final class PointPickerOverlay extends FrameLayout {
    private static final String TAG = "PointPickerOverlay";
    private static final long AUTO_FINISH_MS = 120_000L;

    public interface Listener {
        void onDone(List<GestureEvent> events);

        void onCancel();
    }

    private final Listener listener;
    private final List<GestureEvent> points = new ArrayList<>();
    private final List<PointMarkerView> markViews = new ArrayList<>();
    private final Deque<List<GestureEvent>> undoStack = new ArrayDeque<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int[] rootLocation = new int[2];

    private PathLayerView pathLayer;
    private LinearLayout header;
    private TextView countText;
    private TextView chipClick;
    private TextView chipSwipe;

    private GestureType currentType = GestureType.CLICK;
    private float downScreenX, downScreenY;
    private long downT;
    private int hitIndex = -1;
    private long lastAddTime = 0L;
    /** 长按删除已处理：抬手时不能再当作「新增点」。 */
    private boolean longPressHandled = false;
    private boolean finished = false;

    private final Runnable autoFinishTask = () -> {
        LogX.w(TAG, "2min no operation, auto finish");
        requestDone();
    };

    public PointPickerOverlay(Context ctx, List<GestureEvent> existing, Listener l) {
        super(ctx);
        this.listener = l;
        setBackgroundColor(0x4D000000);

        pathLayer = new PathLayerView(ctx);
        pathLayer.bind(points);
        addView(pathLayer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        buildHeader(ctx);

        if (existing != null) {
            for (GestureEvent ev : existing) {
                points.add(ev);
                if (!ev.points.isEmpty()) {
                    GesturePoint p = ev.points.get(0);
                    addMarkView(points.size() - 1, p.x, p.y);
                }
            }
        }
        refreshOverlay();
        scheduleAutoFinish();
    }

    // ---------- 顶部区域 ----------

    private void buildHeader(Context ctx) {
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(0xCC1F2126);
        // overlay 窗口铺在状态栏下方，必须自己让出状态栏高度，否则「完成」会被系统图标压住
        header.setPadding(0, ScreenMetrics.statusBarHeight(ctx), 0, dp(6));

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(12);
        bar.setPadding(pad, 0, pad, 0);

        countText = new TextView(ctx);
        countText.setTextColor(Color.WHITE);
        countText.setTextSize(14);
        countText.setSingleLine(true);

        TextView undo = barButton(ctx, R.string.pick_undo, 0xFF4F7CFF);
        undo.setOnClickListener(v -> undoLast());
        TextView cancel = barButton(ctx, R.string.pick_cancel, Color.WHITE);
        cancel.setOnClickListener(v -> requestCancel());
        TextView done = barButton(ctx, R.string.pick_done, 0xFF4F7CFF);
        done.setOnClickListener(v -> requestDone());

        bar.addView(countText, new LinearLayout.LayoutParams(0, dp(48), 1f));
        bar.addView(undo, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)));
        bar.addView(cancel, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)));
        bar.addView(done, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)));
        header.addView(bar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)));

        LinearLayout chipRow = new LinearLayout(ctx);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER);
        // v4：取消「长按」类型，只保留 点击 / 滑动
        chipClick = chip(ctx, R.string.pick_click, GestureType.CLICK);
        chipSwipe = chip(ctx, R.string.pick_swipe, GestureType.SWIPE);
        chipRow.addView(chipClick);
        chipRow.addView(chipSwipe);
        header.addView(chipRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)));
        refreshChips();

        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));
    }

    private TextView barButton(Context ctx, int textRes, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(textRes);
        tv.setTextColor(color);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        int pad = dp(10);
        tv.setPadding(pad, 0, pad, 0);
        tv.setClickable(true);
        return tv;
    }

    private TextView chip(Context ctx, int textRes, GestureType type) {
        TextView tv = new TextView(ctx);
        tv.setText(textRes);
        tv.setTextSize(13);
        tv.setGravity(Gravity.CENTER);
        int h = dp(14);
        int v = dp(6);
        tv.setPadding(h, v, h, v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), 0, dp(6), 0);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(v2 -> {
            currentType = type;
            refreshChips();
        });
        return tv;
    }

    private void refreshChips() {
        styleChip(chipClick, currentType == GestureType.CLICK);
        styleChip(chipSwipe, currentType == GestureType.SWIPE);
    }

    private void styleChip(TextView tv, boolean selected) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(16));
        gd.setColor(selected ? 0xFF4F7CFF : 0x33FFFFFF);
        tv.setBackground(gd);
        tv.setTextColor(selected ? Color.WHITE : 0xCCFFFFFF);
    }

    private int headerBottom() {
        return header == null ? 0 : header.getBottom();
    }

    // ---------- 坐标换算 ----------

    private void locateRoot() {
        getLocationOnScreen(rootLocation);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // 挂载前 getLocationOnScreen 拿不到真实偏移，挂载后重摆一次标记
        post(this::rebuildMarks);
    }

    private float localX(float screenX) {
        return screenX - rootLocation[0];
    }

    private float localY(float screenY) {
        return screenY - rootLocation[1];
    }

    // ---------- 触摸 ----------

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        locateRoot();
        if (ev.getY() < headerBottom()) {
            return true;
        }
        scheduleAutoFinish();
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                downScreenX = ev.getRawX();
                downScreenY = ev.getRawY();
                downT = System.currentTimeMillis();
                longPressHandled = false;
                hitIndex = findMarkAt(localX(downScreenX), localY(downScreenY));
                if (hitIndex >= 0) {
                    handler.postDelayed(longPressDeleteTask, 500L);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (hitIndex >= 0) {
                    moveMark(hitIndex, ev.getRawX(), ev.getRawY());
                    refreshOverlay();
                }
                break;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPressDeleteTask);
                if (longPressHandled) {
                    longPressHandled = false;
                    hitIndex = -1;
                    break;
                }
                if (hitIndex >= 0) {
                    hitIndex = -1;
                    break;
                }
                handleAddPoint(ev.getRawX(), ev.getRawY());
                break;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPressDeleteTask);
                hitIndex = -1;
                break;
            default:
                break;
        }
        return true;
    }

    private final Runnable longPressDeleteTask = () -> {
        if (hitIndex >= 0) {
            int idx = hitIndex;
            hitIndex = -1;
            longPressHandled = true;
            removeMarkAt(idx);
            Toast.makeText(getContext(), R.string.pick_deleted_undo_hint, Toast.LENGTH_SHORT).show();
        }
    };

    private void handleAddPoint(float upScreenX, float upScreenY) {
        float dist = dist(downScreenX, downScreenY, upScreenX, upScreenY);
        if (dist >= 16f) {
            if (currentType == GestureType.SWIPE) {
                addSwipe(downScreenX, downScreenY, upScreenX, upScreenY,
                        System.currentTimeMillis() - downT);
            } else {
                addSimple(downScreenX, downScreenY);
            }
        } else {
            if (currentType == GestureType.SWIPE) {
                Toast.makeText(getContext(), R.string.pick_swipe_hint, Toast.LENGTH_SHORT).show();
                return;
            }
            addSimple(upScreenX, upScreenY);
        }
    }

    private void addSimple(float x, float y) {
        if (!ScreenMetrics.inScreen(getContext(), x, y)) {
            Toast.makeText(getContext(), R.string.toast_coord_out_of_screen, Toast.LENGTH_SHORT).show();
            return;
        }
        snapshot();
        float delay = computeDelay();
        List<GesturePoint> pl = new ArrayList<>();
        pl.add(new GesturePoint(x, y, 0L));
        // v4：只记录点击与滑动，长按不再作为独立类型
        points.add(new GestureEvent(0L, 0L, points.size(), GestureType.CLICK, pl, 80L, 1, delay, 0f, null));
        lastAddTime = System.currentTimeMillis();
        addMarkView(points.size() - 1, x, y);
        refreshOverlay();
    }

    private void addSwipe(float x1, float y1, float x2, float y2, long durationMs) {
        if (!ScreenMetrics.inScreen(getContext(), x1, y1)
                || !ScreenMetrics.inScreen(getContext(), x2, y2)) {
            Toast.makeText(getContext(), R.string.toast_coord_out_of_screen, Toast.LENGTH_SHORT).show();
            return;
        }
        long d = Math.max(50L, Math.min(durationMs, 10000L));
        snapshot();
        float delay = computeDelay();
        List<GesturePoint> pl = new ArrayList<>();
        pl.add(new GesturePoint(x1, y1, 0L));
        pl.add(new GesturePoint(x2, y2, d));
        points.add(new GestureEvent(0L, 0L, points.size(), GestureType.SWIPE, pl, d, 1, delay, 0f, null));
        lastAddTime = System.currentTimeMillis();
        addMarkView(points.size() - 1, x1, y1);
        refreshOverlay();
    }

    private float computeDelay() {
        if (points.isEmpty() || lastAddTime == 0L) return 0f;
        return Math.round((System.currentTimeMillis() - lastAddTime) / 100.0) / 10.0f;
    }

    // ---------- 标记 ----------

    /** 入参为屏幕坐标，内部换算成局部坐标摆放。 */
    private void addMarkView(int index, float screenX, float screenY) {
        PointMarkerView mv = new PointMarkerView(getContext(), index, localX(screenX), localY(screenY));
        markViews.add(mv);
        int d = dp(32);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(d, d);
        lp.leftMargin = (int) (localX(screenX) - d / 2f);
        lp.topMargin = (int) (localY(screenY) - d / 2f);
        addView(mv, lp);
    }

    private int findMarkAt(float localX, float localY) {
        for (int i = markViews.size() - 1; i >= 0; i--) {
            PointMarkerView mv = markViews.get(i);
            if (Math.abs(mv.getCenterX() - localX) < dp(24)
                    && Math.abs(mv.getCenterY() - localY) < dp(24)) {
                return i;
            }
        }
        return -1;
    }

    /** 入参为屏幕坐标。 */
    private void moveMark(int index, float screenX, float screenY) {
        if (index < 0 || index >= markViews.size() || index >= points.size()) return;
        float lx = localX(screenX);
        float ly = localY(screenY);
        PointMarkerView mv = markViews.get(index);
        mv.setCenter(lx, ly);
        FrameLayout.LayoutParams lp = (LayoutParams) mv.getLayoutParams();
        int d = dp(32);
        lp.leftMargin = (int) (lx - d / 2f);
        lp.topMargin = (int) (ly - d / 2f);
        mv.setLayoutParams(lp);

        GestureEvent ev = points.get(index);
        if (!ev.points.isEmpty()) {
            points.set(index, new GestureEvent(ev.id, ev.schemeId, ev.orderIndex, ev.type,
                    rebuildPoints(ev, screenX, screenY), ev.durationMs, ev.repeatCount,
                    ev.delaySeconds, ev.intervalSeconds, ev.remark));
        }
    }

    private List<GesturePoint> rebuildPoints(GestureEvent ev, float screenX, float screenY) {
        List<GesturePoint> out = new ArrayList<>();
        GesturePoint first = ev.points.get(0);
        float dx = screenX - first.x;
        float dy = screenY - first.y;
        for (GesturePoint p : ev.points) {
            out.add(new GesturePoint(p.x + dx, p.y + dy, p.timeOffsetMs));
        }
        return out;
    }

    private void removeMarkAt(int index) {
        if (index < 0 || index >= points.size()) return;
        snapshot();
        points.remove(index);
        rebuildMarks();
    }

    /** 按当前 points 重建全部标记（序号与数据保持一致）。 */
    private void rebuildMarks() {
        for (PointMarkerView mv : markViews) {
            removeView(mv);
        }
        markViews.clear();
        for (int i = 0; i < points.size(); i++) {
            GestureEvent ev = points.get(i);
            if (!ev.points.isEmpty()) {
                addMarkView(i, ev.points.get(0).x, ev.points.get(0).y);
            }
        }
        refreshOverlay();
    }

    private void snapshot() {
        List<GestureEvent> copy = new ArrayList<>();
        for (GestureEvent ev : points) {
            List<GesturePoint> pl = new ArrayList<>(ev.points);
            copy.add(new GestureEvent(ev.id, ev.schemeId, ev.orderIndex, ev.type, pl,
                    ev.durationMs, ev.repeatCount, ev.delaySeconds, ev.intervalSeconds, ev.remark));
        }
        undoStack.push(copy);
    }

    private void undoLast() {
        if (undoStack.isEmpty()) return;
        List<GestureEvent> prev = undoStack.pop();
        points.clear();
        points.addAll(prev);
        rebuildMarks();
    }

    private void refreshOverlay() {
        if (countText != null) {
            countText.setText(getContext().getString(R.string.pick_mode, points.size()));
        }
        if (pathLayer != null) {
            pathLayer.invalidate();
        }
    }

    // ---------- 结束 ----------

    public void requestDone() {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(autoFinishTask);
        handler.removeCallbacks(longPressDeleteTask);
        if (listener != null) {
            listener.onDone(normalize());
        }
    }

    public void requestCancel() {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(autoFinishTask);
        handler.removeCallbacks(longPressDeleteTask);
        if (listener != null) {
            listener.onCancel();
        }
    }

    private List<GestureEvent> normalize() {
        List<GestureEvent> out = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            GestureEvent ev = points.get(i);
            out.add(new GestureEvent(ev.id, ev.schemeId, i, ev.type, ev.points, ev.durationMs,
                    ev.repeatCount, ev.delaySeconds, ev.intervalSeconds, ev.remark));
        }
        return out;
    }

    private void scheduleAutoFinish() {
        handler.removeCallbacks(autoFinishTask);
        handler.postDelayed(autoFinishTask, AUTO_FINISH_MS);
    }

    private float dist(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
