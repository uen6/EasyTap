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
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 全屏取点遮罩：半透明 + 顶部操作条（含状态栏内边距）+ 类型胶囊 + 轨迹层 + 点标记 + 倒计时。
 * WAIT 事件不渲染、不提示，完成时按锚点规则原样合并回传。
 */
public final class PointPickerOverlay extends FrameLayout {
    private static final String TAG = "PointPickerOverlay";
    private static final int MAX_EVENTS = 50;
    private static final long COUNTDOWN_SEC = 30L;
    private static final long REAPPEAR_MS = 15000L;

    /** 触摸类条目（含初始序号，供 WAIT 锚点「向前找」）。 */
    private static final class TouchEntry {
        final GestureEvent event;
        final int origOrdinal;

        TouchEntry(GestureEvent event, int origOrdinal) {
            this.event = event;
            this.origOrdinal = origOrdinal;
        }
    }

    /** 等待事件条目：锚定在它前面最近的触摸事件（origOrdinal），-1 = 无。 */
    private static final class WaitEntry {
        final GestureEvent event;
        final int anchorOrdinal;

        WaitEntry(GestureEvent event, int anchorOrdinal) {
            this.event = event;
            this.anchorOrdinal = anchorOrdinal;
        }
    }

    public interface Listener {
        void onCountChanged(int count);

        void onDone(List<GestureEvent> events);

        void onCancel();
    }

    private final Listener listener;
    private final List<TouchEntry> touch = new ArrayList<>();
    private final List<WaitEntry> waits = new ArrayList<>();
    private final List<PointMarkerView> markViews = new ArrayList<>();
    private final Deque<List<TouchEntry>> undoStack = new ArrayDeque<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int[] rootLocation = new int[2];

    private PathLayerView pathLayer;
    private LinearLayout header;
    private TextView countText;
    private TextView hintCard;
    private TextView chipClick;
    private TextView chipSwipe;

    private GestureType currentType = GestureType.CLICK;
    private float downScreenX, downScreenY;
    private long downT;
    private int hitIndex = -1;
    private long lastAddTime = 0L;
    private boolean longPressHandled = false;
    private boolean dragStarted = false;
    private boolean finished = false;

    private int remainSec = (int) COUNTDOWN_SEC;
    private boolean hintVisible = true;

    public PointPickerOverlay(Context ctx, List<GestureEvent> existing, Listener l) {
        super(ctx);
        this.listener = l;
        setBackgroundColor(0x4D000000);

        pathLayer = new PathLayerView(ctx);
        addView(pathLayer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        buildHeader(ctx);
        initExisting(existing);
        bindPathLayer();
        refreshOverlay();
        startCountdown();
    }

    private void initExisting(List<GestureEvent> existing) {
        if (existing == null) return;
        int ordinal = 0;
        for (GestureEvent ev : existing) {
            if (ev.type == GestureType.WAIT) {
                waits.add(new WaitEntry(ev, ordinal - 1));
            } else {
                touch.add(new TouchEntry(ev, ordinal));
                ordinal++;
            }
        }
        rebuildMarks();
    }

    // ---------- 顶部区域 ----------

    private void buildHeader(Context ctx) {
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(0xCC1F2126);
        header.setPadding(0, ScreenMetrics.statusBarHeight(ctx), 0, dp(6));

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(12);
        bar.setPadding(pad, 0, pad, 0);

        countText = new TextView(ctx);
        countText.setTextColor(Color.WHITE);
        countText.setTextSize(13);
        countText.setSingleLine(true);

        TextView undo = barButton(ctx, R.string.common_undo, 0xFF4F7CFF);
        undo.setOnClickListener(v -> undoLast());
        TextView cancel = barButton(ctx, R.string.common_cancel, Color.WHITE);
        cancel.setOnClickListener(v -> requestCancel());
        TextView done = barButton(ctx, R.string.pick_action_done, 0xFF4F7CFF);
        done.setOnClickListener(v -> requestDone());

        bar.addView(countText, new LinearLayout.LayoutParams(0, dp(48), 1f));
        bar.addView(undo, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)));
        bar.addView(cancel, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)));
        bar.addView(done, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)));
        header.addView(bar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)));

        LinearLayout chipRow = new LinearLayout(ctx);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER);
        chipClick = chip(ctx, R.string.pick_type_click, GestureType.CLICK);
        chipSwipe = chip(ctx, R.string.pick_type_swipe, GestureType.SWIPE);
        chipRow.addView(chipClick);
        chipRow.addView(chipSwipe);
        header.addView(chipRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)));

        TextView tip = new TextView(ctx);
        tip.setText(R.string.pick_tip_edit);
        tip.setTextColor(0xB3FFFFFF);
        tip.setTextSize(11);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(2), 0, dp(2));
        header.addView(tip, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        refreshChips();

        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));

        hintCard = new TextView(ctx);
        hintCard.setTextSize(12);
        hintCard.setSingleLine(true);
        hintCard.setClickable(false);
        hintCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC000000);
        bg.setCornerRadius(dp(12));
        hintCard.setBackground(bg);
        LayoutParams hintLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        // statusBar + 顶部条(48) + 类型胶囊(40) + 操作提示行(~22) + 间距
        hintLp.topMargin = ScreenMetrics.statusBarHeight(ctx) + dp(48) + dp(40) + dp(22) + dp(16);
        addView(hintCard, hintLp);
    }

    private TextView barButton(Context ctx, int textRes, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(textRes);
        tv.setTextColor(color);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), 0, dp(10), 0);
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
        if (pathLayer != null) {
            // 轨迹层用局部坐标绘制，必须同步根视图在屏幕上的偏移
            pathLayer.setOrigin(rootLocation[0], rootLocation[1]);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(this::rebuildMarks);
    }

    private float localX(float screenX) {
        return screenX - rootLocation[0];
    }

    private float localY(float screenY) {
        return screenY - rootLocation[1];
    }

    // ---------- 触摸 ----------

    /** 任意触摸（含顶部条按钮）都算作用户操作：重置无操作倒计时并隐藏提示。 */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && !finished) {
            onUserTouch();
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        locateRoot();
        if (ev.getY() < headerBottom()) {
            return true;
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                downScreenX = ev.getRawX();
                downScreenY = ev.getRawY();
                downT = System.currentTimeMillis();
                longPressHandled = false;
                dragStarted = false;
                hitIndex = findMarkAt(localX(downScreenX), localY(downScreenY));
                if (hitIndex >= 0) {
                    handler.postDelayed(longPressDeleteTask, 500L);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (hitIndex >= 0) {
                    // 长按后一旦开始移动，就转为「拖动调整位置」，取消删除
                    if (!dragStarted
                            && distance(downScreenX, downScreenY, ev.getRawX(), ev.getRawY()) > dp(8)) {
                        dragStarted = true;
                        handler.removeCallbacks(longPressDeleteTask);
                        snapshot();
                    }
                    if (dragStarted) {
                        moveMark(hitIndex, ev.getRawX(), ev.getRawY());
                    }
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
            toast(R.string.pick_deleted);
        }
    };

    private void handleAddPoint(float upX, float upY) {
        float dist = distance(downScreenX, downScreenY, upX, upY);
        if (currentType == GestureType.SWIPE) {
            if (dist >= 16f) {
                addSwipe(downScreenX, downScreenY, upX, upY, System.currentTimeMillis() - downT);
            } else {
                toast(R.string.pick_swipe_need_drag);
            }
        } else {
            addClick(downScreenX, downScreenY);
        }
    }

    private void addClick(float x, float y) {
        if (!checkAddable(x, y)) return;
        List<GesturePoint> points = new ArrayList<>();
        points.add(new GesturePoint(x, y, 0L));
        appendTouchEvent(GestureType.CLICK, points, 80L);
    }

    private void addSwipe(float x1, float y1, float x2, float y2, long durationMs) {
        if (!ScreenMetrics.inScreen(getContext(), x1, y1)
                || !ScreenMetrics.inScreen(getContext(), x2, y2)) {
            toast(R.string.pick_out_of_screen);
            return;
        }
        if (touch.size() >= MAX_EVENTS) {
            toast(R.string.event_limit_reached);
            return;
        }
        long d = Math.max(50L, Math.min(durationMs, 10000L));
        List<GesturePoint> points = new ArrayList<>();
        points.add(new GesturePoint(x1, y1, 0L));
        points.add(new GesturePoint(x2, y2, d));
        appendTouchEvent(GestureType.SWIPE, points, d);
    }

    /**
     * 追加一条触摸事件到列表末尾，并同步刷新标记、轨迹与计数。
     * @param type 事件类型，取 CLICK 或 SWIPE
     * @param points 轨迹点；CLICK 一个点，SWIPE 起点与终点两个点
     * @param durationMs 按压/拖动时长（毫秒），同时写入事件的 durationMs
     */
    private void appendTouchEvent(GestureType type, List<GesturePoint> points, long durationMs) {
        snapshot();
        GestureEvent ev = new GestureEvent(0L, 0L, touch.size(), type, points, durationMs, computeDelay());
        touch.add(new TouchEntry(ev, touch.size()));
        lastAddTime = System.currentTimeMillis();
        rebuildMarks();
        notifyCount();
    }

    /** 校验坐标在屏幕内且未达数量上限；不满足时提示并返回 false。 */
    private boolean checkAddable(float x, float y) {
        if (!ScreenMetrics.inScreen(getContext(), x, y)) {
            toast(R.string.pick_out_of_screen);
            return false;
        }
        if (touch.size() >= MAX_EVENTS) {
            toast(R.string.event_limit_reached);
            return false;
        }
        return true;
    }

    private float computeDelay() {
        if (touch.isEmpty() || lastAddTime == 0L) return 0f;
        return Math.round((System.currentTimeMillis() - lastAddTime) / 100.0) / 10.0f;
    }

    // ---------- 标记 ----------

    private void addMarkView(int index, float screenX, float screenY) {
        PointMarkerView mv = new PointMarkerView(getContext(), index, localX(screenX), localY(screenY));
        markViews.add(mv);
        int d = dp(32);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(d, d);
        lp.leftMargin = (int) (localX(screenX) - d / 2f);
        lp.topMargin = (int) (localY(screenY) - d / 2f);
        addView(mv, lp);
        if (header != null) header.bringToFront();
        if (hintCard != null) hintCard.bringToFront();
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

    private void moveMark(int index, float screenX, float screenY) {
        if (index < 0 || index >= markViews.size() || index >= touch.size()) return;
        float lx = localX(screenX);
        float ly = localY(screenY);
        PointMarkerView mv = markViews.get(index);
        mv.setCenter(lx, ly);
        FrameLayout.LayoutParams lp = (LayoutParams) mv.getLayoutParams();
        int d = dp(32);
        lp.leftMargin = (int) (lx - d / 2f);
        lp.topMargin = (int) (ly - d / 2f);
        mv.setLayoutParams(lp);

        TouchEntry entry = touch.get(index);
        GestureEvent ev = entry.event;
        if (!ev.points.isEmpty()) {
            touch.set(index, new TouchEntry(translate(ev, screenX, screenY), entry.origOrdinal));
            bindPathLayer();
        }
    }

    private GestureEvent translate(GestureEvent ev, float screenX, float screenY) {
        GesturePoint first = ev.points.get(0);
        float dx = screenX - first.x;
        float dy = screenY - first.y;
        List<GesturePoint> out = new ArrayList<>();
        for (GesturePoint p : ev.points) {
            out.add(new GesturePoint(p.x + dx, p.y + dy, p.timeOffsetMs));
        }
        return new GestureEvent(ev.id, ev.schemeId, ev.orderIndex, ev.type, out, ev.durationMs, ev.delaySeconds);
    }

    private void removeMarkAt(int index) {
        if (index < 0 || index >= touch.size()) return;
        snapshot();
        touch.remove(index);
        rebuildMarks();
        notifyCount();
    }

    private void rebuildMarks() {
        for (PointMarkerView mv : markViews) {
            removeView(mv);
        }
        markViews.clear();
        for (int i = 0; i < touch.size(); i++) {
            GestureEvent ev = touch.get(i).event;
            if (!ev.points.isEmpty()) {
                addMarkView(i, ev.points.get(0).x, ev.points.get(0).y);
            }
        }
        bindPathLayer();
        refreshOverlay();
    }

    private void snapshot() {
        List<TouchEntry> copy = new ArrayList<>();
        for (TouchEntry t : touch) {
            GestureEvent ev = t.event;
            List<GesturePoint> pl = new ArrayList<>(ev.points);
            copy.add(new TouchEntry(
                    new GestureEvent(ev.id, ev.schemeId, ev.orderIndex, ev.type, pl, ev.durationMs, ev.delaySeconds),
                    t.origOrdinal));
        }
        undoStack.push(copy);
    }

    private void undoLast() {
        if (undoStack.isEmpty()) return;
        List<TouchEntry> prev = undoStack.pop();
        touch.clear();
        touch.addAll(prev);
        rebuildMarks();
        notifyCount();
    }

    private void notifyCount() {
        if (listener != null) listener.onCountChanged(touch.size());
    }

    private void refreshOverlay() {
        if (countText != null) {
            countText.setText(getContext().getString(R.string.pick_title, touch.size()));
        }
        if (pathLayer != null) {
            pathLayer.invalidate();
        }
    }

    private void bindPathLayer() {
        // 先刷新根视图偏移，保证轨迹层用局部坐标绘制时与手指/标记对齐
        locateRoot();
        List<GestureEvent> events = new ArrayList<>();
        for (TouchEntry t : touch) {
            events.add(t.event);
        }
        pathLayer.bind(events);
        // 拖动/增删后必须重绘轨迹层，否则滑动箭头会停留在旧位置
        pathLayer.invalidate();
    }

    // ---------- 倒计时 ----------

    private void startCountdown() {
        updateHint();
        handler.postDelayed(tickTask, 1000L);
    }

    private final Runnable tickTask = new Runnable() {
        @Override
        public void run() {
            remainSec--;
            if (remainSec <= 0) {
                requestDone();
                return;
            }
            if (hintVisible) updateHint();
            handler.postDelayed(this, 1000L);
        }
    };

    private final Runnable reappearTask = () -> {
        hintVisible = true;
        // 提示重现即视为「无操作倒计时」再次触发起算，重新从 30 秒开始
        remainSec = (int) COUNTDOWN_SEC;
        updateHint();
    };

    private void onUserTouch() {
        // 无操作超时：每次触摸都重置为完整时长，避免用户持续操作时被计时退出
        remainSec = (int) COUNTDOWN_SEC;
        hintVisible = false;
        hintCard.setVisibility(GONE);
        handler.removeCallbacks(reappearTask);
        handler.postDelayed(reappearTask, REAPPEAR_MS);
    }

    private void updateHint() {
        if (hintCard == null) return;
        hintCard.setVisibility(VISIBLE);
        hintCard.setText(getContext().getString(R.string.pick_hint_countdown, remainSec));
        hintCard.setTextColor(remainSec <= 10 ? 0xFFEF4444 : Color.WHITE);
    }

    // ---------- 结束 ----------

    public void requestDone() {
        if (finished) return;
        finished = true;
        removeAllCallbacks();
        if (listener != null) {
            listener.onDone(merge());
        }
    }

    public void requestCancel() {
        if (finished) return;
        finished = true;
        removeAllCallbacks();
        if (listener != null) {
            listener.onCancel();
        }
    }

    private void removeAllCallbacks() {
        handler.removeCallbacks(tickTask);
        handler.removeCallbacks(reappearTask);
        handler.removeCallbacks(longPressDeleteTask);
    }

    /**
     * 合并触摸事件与等待事件：WAIT 锚定在它前面最近的触摸事件之后，找不到则置最前。
     * 同时把「相邻触摸事件之间的时间间隔」物化成 WAIT 事件，使其在列表里可见、可删除、可换位。
     */
    private List<GestureEvent> merge() {
        Map<Integer, Integer> ordToIndex = new HashMap<>();
        for (int i = 0; i < touch.size(); i++) {
            ordToIndex.put(touch.get(i).origOrdinal, i);
        }
        List<GestureEvent> out = new ArrayList<>();
        // 无锚点的 WAIT 置最前
        for (WaitEntry w : waits) {
            if (resolvedBase(w, ordToIndex) == -1) out.add(w.event);
        }
        // 触摸事件按当前顺序；相邻触摸之间的间隔转成其前面的 WAIT
        boolean firstTouch = true;
        for (int i = 0; i < touch.size(); i++) {
            GestureEvent ev = touch.get(i).event;
            if (!firstTouch && ev.delaySeconds > 0f) {
                long ms = Math.max(100L, Math.min(99900L, Math.round(ev.delaySeconds * 1000f)));
                out.add(new GestureEvent(0L, ev.schemeId, 0, GestureType.WAIT,
                        Collections.emptyList(), ms, 0f));
            }
            firstTouch = false;
            // 间隔已由 WAIT 表达，触摸事件本身不再携带 delay
            out.add(new GestureEvent(ev.id, ev.schemeId, 0, ev.type, ev.points, ev.durationMs, 0f));
            for (WaitEntry w : waits) {
                if (resolvedBase(w, ordToIndex) == i) out.add(w.event);
            }
        }
        // 统一重排 orderIndex
        List<GestureEvent> result = new ArrayList<>();
        for (int i = 0; i < out.size(); i++) {
            GestureEvent ev = out.get(i);
            result.add(new GestureEvent(ev.id, ev.schemeId, i, ev.type, ev.points, ev.durationMs, ev.delaySeconds));
        }
        LogX.i(TAG, "merged touch=" + touch.size() + " wait=" + waits.size() + " total=" + result.size());
        return result;
    }

    private int resolvedBase(WaitEntry w, Map<Integer, Integer> ordToIndex) {
        for (int k = w.anchorOrdinal; k >= 0; k--) {
            Integer idx = ordToIndex.get(k);
            if (idx != null) return idx;
        }
        return -1;
    }

    // ---------- 工具 ----------

    private void toast(int resId) {
        Toast.makeText(getContext(), resId, Toast.LENGTH_SHORT).show();
    }

    private float distance(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
