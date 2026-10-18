package com.example.easytap.record;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.example.easytap.R;
import com.example.easytap.core.LogX;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.ui.view.PointMarkerView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** 全屏取点遮罩：半透明 + 顶部操作条 + 类型 Chip + 点标记。 */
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

    private GestureType currentType = GestureType.CLICK;
    private float downX, downY;
    private long downT;
    private int hitIndex = -1;
    private long lastAddTime = 0L;
    private TextView countText;
    private boolean finished = false;

    private final Runnable autoFinishTask = () -> {
        LogX.w(TAG, "2min no operation, auto finish");
        requestDone();
    };

    public PointPickerOverlay(Context ctx, List<GestureEvent> existing, Listener l) {
        super(ctx);
        this.listener = l;
        setBackgroundColor(0x4D000000);
        buildTopBar(ctx);
        buildChips(ctx);
        // 恢复已有标记
        if (existing != null) {
            for (GestureEvent ev : existing) {
                points.add(ev);
                if (!ev.points.isEmpty()) {
                    addMarkView(points.size() - 1, ev.points.get(0).x, ev.points.get(0).y);
                }
            }
        }
        updateCount();
        scheduleAutoFinish();
    }

    private void buildTopBar(Context ctx) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xCC1F2126);
        int pad = dp(12);
        bar.setPadding(pad, 0, pad, 0);

        countText = new TextView(ctx);
        countText.setTextColor(Color.WHITE);
        countText.setTextSize(14);

        TextView undo = new TextView(ctx);
        undo.setText(R.string.pick_undo);
        undo.setTextColor(0xFF4F7CFF);
        undo.setPadding(pad, 0, pad, 0);
        undo.setOnClickListener(v -> undoLast());

        TextView cancel = new TextView(ctx);
        cancel.setText(R.string.pick_cancel);
        cancel.setTextColor(Color.WHITE);
        cancel.setPadding(pad, 0, pad, 0);
        cancel.setOnClickListener(v -> requestCancel());

        TextView done = new TextView(ctx);
        done.setText(R.string.pick_done);
        done.setTextColor(0xFF4F7CFF);
        done.setPadding(pad, 0, pad, 0);
        done.setOnClickListener(v -> requestDone());

        bar.addView(countText, new LinearLayout.LayoutParams(0, dp(48), 1f));
        bar.addView(undo, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));
        bar.addView(cancel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));
        bar.addView(done, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));

        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(48), Gravity.TOP));
    }

    private void buildChips(Context ctx) {
        RadioGroup group = new RadioGroup(ctx);
        group.setOrientation(RadioGroup.HORIZONTAL);
        group.setGravity(Gravity.CENTER);

        RadioButton click = new RadioButton(ctx);
        click.setText(R.string.pick_click);
        click.setId(1);
        click.setChecked(true);
        RadioButton longPress = new RadioButton(ctx);
        longPress.setText(R.string.pick_long_press);
        longPress.setId(2);
        RadioButton swipe = new RadioButton(ctx);
        swipe.setText(R.string.pick_swipe);
        swipe.setId(3);

        group.addView(click);
        group.addView(longPress);
        group.addView(swipe);
        group.setOnCheckedChangeListener((g, id) -> {
            if (id == 1) currentType = GestureType.CLICK;
            else if (id == 2) currentType = GestureType.LONG_PRESS;
            else currentType = GestureType.SWIPE;
        });

        addView(group, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        FrameLayout.LayoutParams lp = (LayoutParams) group.getLayoutParams();
        lp.topMargin = dp(48);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        // 顶部操作条 + Chip 区域不参与取点
        if (ev.getY() < dp(48) + dp(48) + dp(8)) {
            return super.onTouchEvent(ev);
        }
        scheduleAutoFinish();
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX();
                downY = ev.getRawY();
                downT = System.currentTimeMillis();
                hitIndex = findMarkAt(downX, downY);
                if (hitIndex >= 0) {
                    handler.postDelayed(longPressDeleteTask, 500L);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (hitIndex >= 0) {
                    moveMark(hitIndex, ev.getRawX(), ev.getRawY());
                }
                break;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPressDeleteTask);
                if (hitIndex >= 0) {
                    float dist = dist(downX, downY, ev.getRawX(), ev.getRawY());
                    if (dist < 8f) {
                        // 原地轻点标记：暂时忽略菜单，仅提交
                    }
                    commitMove(hitIndex);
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
            Toast.makeText(getContext(), R.string.pick_delete_confirm, Toast.LENGTH_SHORT).show();
            removeMarkAt(idx);
        }
    };

    private void handleAddPoint(float upX, float upY) {
        float dist = dist(downX, downY, upX, upY);
        if (dist >= 16f) {
            // 拖动
            if (currentType == GestureType.SWIPE) {
                addSwipe(downX, downY, upX, upY, System.currentTimeMillis() - downT);
            } else {
                addSimple(downX, downY);
            }
        } else {
            // 轻点
            if (currentType == GestureType.SWIPE) {
                Toast.makeText(getContext(), R.string.pick_swipe_hint, Toast.LENGTH_SHORT).show();
                return;
            }
            addSimple(upX, upY);
        }
    }

    private void addSimple(float x, float y) {
        if (!ScreenMetrics.inScreen(getContext(), x, y)) {
            Toast.makeText(getContext(), R.string.toast_coord_out_of_screen, Toast.LENGTH_SHORT).show();
            return;
        }
        long durationMs = currentType == GestureType.LONG_PRESS ? 1000L : 80L;
        snapshot();
        float delay = computeDelay();
        List<GesturePoint> pl = new ArrayList<>();
        pl.add(new GesturePoint(x, y, 0L));
        points.add(new GestureEvent(0L, 0L, points.size(), currentType, pl, durationMs, 1, delay, 0f, null));
        addMarkView(points.size() - 1, x, y);
        updateCount();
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
        addMarkView(points.size() - 1, x1, y1);
        updateCount();
    }

    private float computeDelay() {
        if (points.isEmpty()) return 0f;
        if (lastAddTime == 0L) return 0f;
        return Math.round((System.currentTimeMillis() - lastAddTime) / 100.0) / 10.0f;
    }

    private void addMarkView(int index, float x, float y) {
        PointMarkerView mv = new PointMarkerView(getContext(), index, x, y);
        markViews.add(mv);
        int d = dp(32);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(d, d);
        lp.leftMargin = (int) (x - d / 2f);
        lp.topMargin = (int) (y - d / 2f);
        addView(mv, lp);
        lastAddTime = System.currentTimeMillis();
    }

    private int findMarkAt(float x, float y) {
        for (int i = markViews.size() - 1; i >= 0; i--) {
            PointMarkerView mv = markViews.get(i);
            if (Math.abs(mv.getCenterX() - x) < dp(24) && Math.abs(mv.getCenterY() - y) < dp(24)) {
                return i;
            }
        }
        return -1;
    }

    private void moveMark(int index, float x, float y) {
        if (index < 0 || index >= markViews.size()) return;
        PointMarkerView mv = markViews.get(index);
        mv.setCenter(x, y);
        FrameLayout.LayoutParams lp = (LayoutParams) mv.getLayoutParams();
        int d = dp(32);
        lp.leftMargin = (int) (x - d / 2f);
        lp.topMargin = (int) (y - d / 2f);
        mv.setLayoutParams(lp);
        // 更新数据点
        GestureEvent ev = points.get(index);
        if (!ev.points.isEmpty()) {
            GesturePoint p0 = ev.points.get(0);
            GestureEvent updated = new GestureEvent(ev.id, ev.schemeId, ev.orderIndex, ev.type,
                    rebuildPoints(ev, x, y), ev.durationMs, ev.repeatCount, ev.delaySeconds,
                    ev.intervalSeconds, ev.remark);
            points.set(index, updated);
        }
    }

    private void commitMove(int index) {
        if (index < 0 || index >= points.size()) return;
        // 拖动坐标已写回数据点，仅提交
    }

    private List<GesturePoint> rebuildPoints(GestureEvent ev, float x, float y) {
        List<GesturePoint> out = new ArrayList<>();
        GesturePoint first = ev.points.get(0);
        float dx = x - first.x;
        float dy = y - first.y;
        for (GesturePoint p : ev.points) {
            out.add(new GesturePoint(p.x + dx, p.y + dy, p.timeOffsetMs));
        }
        return out;
    }

    private void removeMarkAt(int index) {
        snapshot();
        points.remove(index);
        PointMarkerView mv = markViews.remove(index);
        removeView(mv);
        reindex();
        updateCount();
    }

    private void reindex() {
        for (int i = 0; i < points.size(); i++) {
            GestureEvent ev = points.get(i);
            if (ev.orderIndex != i) {
                points.set(i, new GestureEvent(ev.id, ev.schemeId, i, ev.type, ev.points,
                        ev.durationMs, ev.repeatCount, ev.delaySeconds, ev.intervalSeconds, ev.remark));
            }
            PointMarkerView mv = markViews.get(i);
            if (mv != null && mv.getMarkIndex() != i) {
                // 序号写死，重建简单视图
                markViews.set(i, new PointMarkerView(getContext(), i, mv.getCenterX(), mv.getCenterY()));
                removeView(mv);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(32), dp(32));
                lp.leftMargin = (int) (mv.getCenterX() - dp(16));
                lp.topMargin = (int) (mv.getCenterY() - dp(16));
                addView(markViews.get(i), lp);
            }
        }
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
        // 重建标记视图
        for (PointMarkerView mv : markViews) {
            removeView(mv);
        }
        markViews.clear();
        for (int i = 0; i < points.size(); i++) {
            if (!points.get(i).points.isEmpty()) {
                addMarkView(i, points.get(i).points.get(0).x, points.get(i).points.get(0).y);
            }
        }
        updateCount();
    }

    private void updateCount() {
        if (countText != null) {
            countText.setText(getContext().getString(R.string.pick_mode, points.size()));
        }
    }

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
