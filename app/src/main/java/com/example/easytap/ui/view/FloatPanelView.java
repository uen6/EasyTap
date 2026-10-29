package com.example.easytap.ui.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.example.easytap.R;
import com.example.easytap.data.model.Scheme;

import java.util.ArrayList;
import java.util.List;

/**
 * 悬浮窗展开态：深色信息面板
 * （当前任务 / 循环次数 / 状态 + 开始·停止·编辑点 + 切换方案·收起·关闭）。
 */
public final class FloatPanelView extends LinearLayout {

    public interface ActionListener {
        void onStart();

        void onStop();

        void onEditPoints();

        void onCollapse();

        void onClose();
    }

    /** 循环次数变更（与详情页共用 CountStepperView）。 */
    public interface LoopListener {
        void onCountChanged(int newCount);
    }

    /** 面板拖动（拖动区为「当前任务」行，按钮区不触发）。 */
    public interface DragListener {
        void onDrag(int dx, int dy);

        void onDragEnd();
    }

    /** 任意触摸都会触发，用于重置「8 秒无操作自动收起」计时。 */
    public interface InteractionListener {
        void onInteraction();
    }

    /** 方案快捷切换。 */
    public interface SchemeSwitchListener {
        void onOpenSchemeList();

        void onSchemeSelected(long schemeId);

        void onCancelSchemeList();
    }

    private final TextView taskValue;
    private final TextView statusValue;
    private final TextView startBtn;
    private final TextView stopBtn;
    private final TextView editBtn;
    private final TextView switchBtn;
    private CountStepperView loopStepper;

    private final LinearLayout taskRow;
    private final LinearLayout loopRow;
    private final LinearLayout statusRow;
    private final LinearLayout btnRow;
    private final ScrollView schemeScroll;
    private final LinearLayout schemeList;

    private ActionListener actionListener;
    private LoopListener loopListener;
    private DragListener dragListener;
    private InteractionListener interactionListener;
    private SchemeSwitchListener schemeSwitchListener;
    private boolean running = false;
    private boolean listMode = false;

    public FloatPanelView(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setPadding(dp(12), dp(10), dp(12), dp(8));
        setBackground(buildBackground());
        setElevation(dp(8));

        taskRow = buildRow(R.string.float_current_task);
        taskValue = (TextView) taskRow.getChildAt(1);
        attachDrag(taskRow);
        addView(taskRow, rowLp());

        loopRow = buildLoopRow();
        addView(loopRow, rowLp());

        statusRow = buildRow(R.string.float_status);
        statusValue = (TextView) statusRow.getChildAt(1);
        addView(statusRow, rowLp());

        btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        startBtn = makeButton(R.string.float_action_start, R.color.color_primary);
        stopBtn = makeButton(R.string.float_action_stop, R.color.color_state_danger);
        editBtn = makeButton(R.string.float_action_edit_points, -1);
        btnRow.addView(startBtn, btnLp());
        btnRow.addView(stopBtn, btnLp());
        btnRow.addView(editBtn, btnLp());
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(40));
        btnRowLp.topMargin = dp(6);
        addView(btnRow, btnRowLp);

        schemeScroll = new ScrollView(ctx);
        schemeScroll.setVerticalScrollBarEnabled(true);
        schemeList = new LinearLayout(ctx);
        schemeList.setOrientation(VERTICAL);
        schemeScroll.addView(schemeList, new ScrollView.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(220));
        scrollLp.topMargin = dp(4);
        addView(schemeScroll, scrollLp);
        schemeScroll.setVisibility(GONE);

        LinearLayout bottom = new LinearLayout(ctx);
        bottom.setOrientation(HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        switchBtn = makeTextButton(R.string.float_action_switch_scheme);
        switchBtn.setTextColor(ContextCompat.getColor(ctx, R.color.color_primary_light));
        switchBtn.setPadding(dp(8), 0, dp(8), 0);
        switchBtn.setOnClickListener(v -> {
            if (listMode) {
                hideSchemeList();
                if (schemeSwitchListener != null) schemeSwitchListener.onCancelSchemeList();
            } else if (schemeSwitchListener != null) {
                schemeSwitchListener.onOpenSchemeList();
            }
        });

        TextView collapse = makeTextButton(R.string.float_action_collapse);
        TextView close = makeTextButton(R.string.float_action_close);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(dp(52), dp(32));
        actLp.setMargins(dp(6), 0, dp(6), 0);
        collapse.setOnClickListener(v -> {
            if (actionListener != null) actionListener.onCollapse();
        });
        close.setOnClickListener(v -> {
            if (actionListener != null) actionListener.onClose();
        });
        bottom.addView(switchBtn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        bottom.addView(collapse, actLp);
        bottom.addView(close, actLp);
        addView(bottom, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(36)));

        startBtn.setOnClickListener(v -> {
            if (actionListener != null) actionListener.onStart();
        });
        stopBtn.setOnClickListener(v -> {
            if (actionListener != null) actionListener.onStop();
        });
        editBtn.setOnClickListener(v -> {
            if (actionListener != null) actionListener.onEditPoints();
        });

        loopStepper.setDark(true);
        loopStepper.setOnValueChanged(c -> {
            if (loopListener != null) loopListener.onCountChanged(c);
        });

        renderStatus(getContext().getString(R.string.float_status_idle));
        updateButtons();
    }

    // ---------- 对外 ----------

    public void setActionListener(ActionListener l) {
        this.actionListener = l;
    }

    public void setLoopListener(LoopListener l) {
        this.loopListener = l;
    }

    public void setDragListener(DragListener l) {
        this.dragListener = l;
    }

    public void setInteractionListener(InteractionListener l) {
        this.interactionListener = l;
    }

    public void setSchemeSwitchListener(SchemeSwitchListener l) {
        this.schemeSwitchListener = l;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && interactionListener != null) {
            interactionListener.onInteraction();
        }
        return super.dispatchTouchEvent(ev);
    }

    public void setRunning(boolean r) {
        this.running = r;
        updateButtons();
    }

    public void renderTask(String name, int count) {
        loopStepper.setValue(Math.max(1, count));
        if (name == null || name.isEmpty()) {
            taskValue.setText(R.string.common_unspecified);
            taskValue.setTextColor(ContextCompat.getColor(getContext(), R.color.float_text_label));
        } else {
            taskValue.setText(name);
            taskValue.setTextColor(ContextCompat.getColor(getContext(), R.color.white));
        }
    }

    public void renderStatus(String status) {
        statusValue.setText(status);
        if (running) {
            statusValue.setTextColor(ContextCompat.getColor(getContext(), R.color.color_state_ok));
        } else {
            statusValue.setTextColor(ContextCompat.getColor(getContext(), R.color.float_text_label));
        }
    }

    /** 展示方案列表（覆盖信息区），当前任务高亮。 */
    public void showSchemeList(List<Scheme> schemes, long currentId) {
        listMode = true;
        taskRow.setVisibility(GONE);
        loopRow.setVisibility(GONE);
        statusRow.setVisibility(GONE);
        btnRow.setVisibility(GONE);
        schemeScroll.setVisibility(VISIBLE);
        switchBtn.setText(R.string.common_back);

        schemeList.removeAllViews();
        List<Scheme> list = schemes == null ? new ArrayList<>() : schemes;
        int itemH = dp(40);
        int maxH = dp(220);
        LayoutParams scrollLp = (LayoutParams) schemeScroll.getLayoutParams();
        scrollLp.height = Math.min(maxH, Math.max(itemH, list.size() * itemH) + dp(4));
        schemeScroll.setLayoutParams(scrollLp);

        if (list.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText(R.string.float_scheme_list_empty);
            empty.setTextColor(ContextCompat.getColor(getContext(), R.color.float_text_label));
            empty.setTextSize(13);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(16), 0, dp(16));
            schemeList.addView(empty, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            return;
        }
        for (Scheme s : list) {
            TextView item = new TextView(getContext());
            boolean current = s.id == currentId;
            item.setText(current ? "✓ " + s.name : s.name);
            item.setTextColor(current
                    ? ContextCompat.getColor(getContext(), R.color.color_primary_light)
                    : ContextCompat.getColor(getContext(), R.color.white));
            item.setTextSize(13);
            item.setSingleLine(true);
            item.setEllipsize(TextUtils.TruncateAt.END);
            item.setPadding(dp(8), dp(9), dp(8), dp(9));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(8));
            bg.setColor(current ? 0x334F7CFF : Color.TRANSPARENT);
            item.setBackground(bg);
            item.setOnClickListener(v -> {
                if (schemeSwitchListener != null) {
                    schemeSwitchListener.onSchemeSelected(s.id);
                }
            });
            schemeList.addView(item, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, dp(40)));
        }
    }

    public void hideSchemeList() {
        listMode = false;
        schemeScroll.setVisibility(GONE);
        taskRow.setVisibility(VISIBLE);
        loopRow.setVisibility(VISIBLE);
        statusRow.setVisibility(VISIBLE);
        btnRow.setVisibility(VISIBLE);
        switchBtn.setText(R.string.float_action_switch_scheme);
    }

    public boolean isListMode() {
        return listMode;
    }

    // ---------- 内部 ----------

    private void updateButtons() {
        boolean startEnabled = !running;
        startBtn.setEnabled(startEnabled);
        startBtn.setAlpha(startEnabled ? 1f : 0.4f);
        stopBtn.setEnabled(running);
        stopBtn.setAlpha(running ? 1f : 0.4f);
        boolean editEnabled = !running;
        editBtn.setEnabled(editEnabled);
        editBtn.setAlpha(editEnabled ? 1f : 0.4f);
    }

    private LinearLayout buildLoopRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(getContext());
        label.setText(R.string.loop_label);
        label.setTextColor(ContextCompat.getColor(getContext(), R.color.float_text_label));
        label.setTextSize(12);
        row.addView(label, new LinearLayout.LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));

        loopStepper = new CountStepperView(getContext());
        row.addView(loopStepper, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** 返回 [标签][值] 两列的行，值是第二列。 */
    private LinearLayout buildRow(int labelRes) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(getContext());
        label.setText(labelRes);
        label.setTextColor(ContextCompat.getColor(getContext(), R.color.float_text_label));
        label.setTextSize(12);
        label.setGravity(Gravity.START);

        TextView value = new TextView(getContext());
        value.setTextColor(ContextCompat.getColor(getContext(), R.color.white));
        value.setTextSize(13);
        value.setGravity(Gravity.END);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setPadding(dp(6), 0, 0, 0);

        row.addView(label, new LinearLayout.LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));
        row.addView(value, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private LinearLayout.LayoutParams rowLp() {
        return new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(28));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachDrag(View handle) {
        handle.setOnTouchListener(new OnTouchListener() {
            private float lastX;
            private float lastY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastX = event.getRawX();
                        lastY = event.getRawY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int dx = (int) (event.getRawX() - lastX);
                        int dy = (int) (event.getRawY() - lastY);
                        if (!dragging && (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4))) {
                            dragging = true;
                        }
                        if (dragging && dragListener != null) {
                            dragListener.onDrag(dx, dy);
                        }
                        lastX = event.getRawX();
                        lastY = event.getRawY();
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging && dragListener != null) {
                            dragListener.onDragEnd();
                        }
                        dragging = false;
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private TextView makeButton(int textRes, int bgColorRes) {
        TextView tv = makeTextButton(textRes);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(8));
        if (bgColorRes < 0) {
            // 描边次级按钮
            gd.setStroke(dp(1), ContextCompat.getColor(getContext(), R.color.color_primary));
            gd.setColor(Color.TRANSPARENT);
            tv.setTextColor(ContextCompat.getColor(getContext(), R.color.color_primary_light));
        } else {
            gd.setColor(ContextCompat.getColor(getContext(), bgColorRes));
        }
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeTextButton(int textRes) {
        TextView tv = new TextView(getContext());
        tv.setText(textRes);
        tv.setTextColor(ContextCompat.getColor(getContext(), R.color.white));
        tv.setTextSize(12);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(2), dp(4), dp(2), dp(4));
        return tv;
    }

    private LinearLayout.LayoutParams btnLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        return lp;
    }

    private GradientDrawable buildBackground() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(ContextCompat.getColor(getContext(), R.color.float_panel_bg));
        gd.setCornerRadius(dp(16));
        return gd;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
