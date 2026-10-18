package com.example.easytap.ui.view;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.easytap.R;

/** 悬浮窗展开态：深色信息面板（当前任务 / 循环次数 / 状态 + 开始·停止·编辑点·录制 + 收起·关闭）。 */
public final class FloatPanelView extends LinearLayout {

    public interface ActionListener {
        void onStart();

        void onStop();

        void onRecord();

        void onEditPoints();

        void onCollapse();

        void onClose();
    }

    public interface LoopListener {
        void onLoopChanged(int newCount);
    }

    private final TextView taskValue;
    private final TextView loopValue;
    private final TextView statusValue;
    private final TextView startBtn;
    private final TextView stopBtn;
    private final TextView recordBtn;
    private final TextView editBtn;

    private ActionListener actionListener;
    private LoopListener loopListener;
    private int repeatCount = 1;
    private boolean infinite = false;
    private boolean running = false;
    private boolean recording = false;

    public FloatPanelView(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        setPadding(dp(12), dp(12), dp(12), dp(12));
        setBackground(buildBackground());

        taskValue = addRow(R.string.float_current_task, true);
        LinearLayout loopRow = addLoopRow();
        loopValue = (TextView) loopRow.getChildAt(1);
        statusValue = addRow(R.string.float_status, true);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        startBtn = makeButton(R.string.float_start, 0xFF4F7CFF);
        stopBtn = makeButton(R.string.float_stop, 0xFFEF4444);
        editBtn = makeButton(R.string.float_edit_points, Color.TRANSPARENT);
        recordBtn = makeButton(R.string.float_record, Color.TRANSPARENT);
        btnRow.addView(startBtn, btnLp());
        btnRow.addView(stopBtn, btnLp());
        btnRow.addView(editBtn, btnLp());
        btnRow.addView(recordBtn, btnLp());
        addView(btnRow);

        LinearLayout bottom = new LinearLayout(ctx);
        bottom.setOrientation(HORIZONTAL);
        bottom.setGravity(Gravity.END);
        TextView collapse = makeTextButton(R.string.float_collapse);
        TextView close = makeTextButton(R.string.float_close);
        collapse.setOnClickListener(v -> { if (actionListener != null) actionListener.onCollapse(); });
        close.setOnClickListener(v -> { if (actionListener != null) actionListener.onClose(); });
        bottom.addView(collapse);
        bottom.addView(close);
        addView(bottom);

        startBtn.setOnClickListener(v -> { if (actionListener != null) actionListener.onStart(); });
        stopBtn.setOnClickListener(v -> { if (actionListener != null) actionListener.onStop(); });
        editBtn.setOnClickListener(v -> { if (actionListener != null) actionListener.onEditPoints(); });
        recordBtn.setOnClickListener(v -> { if (actionListener != null) actionListener.onRecord(); });

        renderStatus(getContext().getString(R.string.float_idle));
    }

    public void setActionListener(ActionListener l) {
        this.actionListener = l;
    }

    public void setLoopListener(LoopListener l) {
        this.loopListener = l;
    }

    public void setRunning(boolean r) {
        this.running = r;
        updateButtons();
    }

    public void setRecording(boolean r) {
        this.recording = r;
        updateButtons();
    }

    public void renderTask(String name, int count, boolean isInfinite) {
        this.repeatCount = count;
        this.infinite = isInfinite;
        if (name == null || name.isEmpty()) {
            taskValue.setText(R.string.float_not_selected);
        } else {
            taskValue.setText(name);
        }
        loopValue.setText(isInfinite ? getContext().getString(R.string.float_infinite)
                : String.valueOf(count));
    }

    public void renderStatus(String status) {
        statusValue.setText(status);
    }

    private void updateButtons() {
        boolean startEnabled = !running && !recording;
        startBtn.setEnabled(startEnabled);
        startBtn.setAlpha(startEnabled ? 1f : 0.4f);
        stopBtn.setEnabled(running);
        stopBtn.setAlpha(running ? 1f : 0.4f);
        boolean recordEnabled = !running && !recording;
        recordBtn.setEnabled(recordEnabled);
        recordBtn.setAlpha(recordEnabled ? 1f : 0.4f);
    }

    private TextView addRow(int labelRes, boolean bold) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(getContext());
        label.setText(labelRes);
        label.setTextColor(0x99FFFFFF);
        label.setTextSize(12);
        label.setGravity(Gravity.START);

        TextView value = new TextView(getContext());
        value.setTextColor(Color.WHITE);
        value.setTextSize(14);
        value.setGravity(Gravity.END);

        row.addView(label, new LinearLayout.LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));
        row.addView(value, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return value;
    }

    private LinearLayout addLoopRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(getContext());
        label.setText(R.string.float_loop_count);
        label.setTextColor(0x99FFFFFF);
        label.setTextSize(12);
        row.addView(label, new LinearLayout.LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));

        TextView minus = new TextView(getContext());
        minus.setText("−");
        minus.setTextColor(Color.WHITE);
        minus.setTextSize(16);
        minus.setGravity(Gravity.CENTER);
        minus.setOnClickListener(v -> changeLoop(-1));

        TextView value = new TextView(getContext());
        value.setTextColor(Color.WHITE);
        value.setTextSize(14);
        value.setGravity(Gravity.CENTER);

        TextView plus = new TextView(getContext());
        plus.setText("+");
        plus.setTextColor(Color.WHITE);
        plus.setTextSize(16);
        plus.setGravity(Gravity.CENTER);
        plus.setOnClickListener(v -> changeLoop(+1));

        row.addView(minus, new LinearLayout.LayoutParams(dp(28), LayoutParams.WRAP_CONTENT));
        row.addView(value, new LinearLayout.LayoutParams(dp(40), LayoutParams.WRAP_CONTENT));
        row.addView(plus, new LinearLayout.LayoutParams(dp(28), LayoutParams.WRAP_CONTENT));
        addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void changeLoop(int delta) {
        if (infinite) return;
        int next = repeatCount + delta;
        if (next < 1) next = 1;
        if (next > 9999) next = 9999;
        repeatCount = next;
        loopValue.setText(String.valueOf(repeatCount));
        if (loopListener != null) {
            loopListener.onLoopChanged(repeatCount);
        }
    }

    private TextView makeButton(int textRes, int bgColor) {
        TextView tv = makeTextButton(textRes);
        if (bgColor != Color.TRANSPARENT) {
            tv.setBackgroundColor(bgColor);
        }
        return tv;
    }

    private TextView makeTextButton(int textRes) {
        TextView tv = new TextView(getContext());
        tv.setText(textRes);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(13);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(6), dp(6), dp(6));
        return tv;
    }

    private LinearLayout.LayoutParams btnLp() {
        return new LinearLayout.LayoutParams(0, dp(40), 1f);
    }

    private GradientDrawable buildBackground() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xCC1F2126);
        gd.setCornerRadius(dp(16));
        return gd;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
