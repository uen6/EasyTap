package com.example.easytap.ui.view;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.example.easytap.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 循环次数步进控件：[−] [数字] [+]，详情页与悬浮窗共用。 */
public final class CountStepperView extends LinearLayout {

    /** 值变化回调（已 clamp 到 1~99）。 */
    public interface Listener {
        void onValueChanged(int newCount);
    }

    private static final int MIN = 1;
    private static final int MAX = 99;

    private final TextView minusBtn;
    private final TextView valueText;
    private final TextView plusBtn;
    private int value = 1;
    private boolean enabled = true;
    private boolean dark = false;
    private Listener listener;

    public CountStepperView(Context ctx) {
        this(ctx, null);
    }

    public CountStepperView(Context ctx, android.util.AttributeSet attrs) {
        this(ctx, attrs, 0);
    }

    public CountStepperView(Context ctx, android.util.AttributeSet attrs, int defStyleAttr) {
        super(ctx, attrs, defStyleAttr);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);

        minusBtn = makeButton("−", v -> change(-1));
        valueText = makeButton("1", v -> showInputDialog());
        plusBtn = makeButton("+", v -> change(+1));

        addView(minusBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));
        addView(valueText, new LinearLayout.LayoutParams(dp(48), dp(36)));
        addView(plusBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));
        applyColors();
    }

    public void setValue(int v) {
        this.value = clamp(v);
        valueText.setText(String.valueOf(value));
    }

    public int getValue() {
        return value;
    }

    public void setOnValueChanged(Listener l) {
        this.listener = l;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        applyColors();
        minusBtn.setEnabled(enabled);
        valueText.setEnabled(enabled);
        plusBtn.setEnabled(enabled);
    }

    /** 悬浮窗深色面板下使用浅色文字。 */
    public void setDark(boolean dark) {
        this.dark = dark;
        applyColors();
    }

    private TextView makeButton(String label, OnClickListener onClick) {
        TextView tv = new TextView(getContext());
        tv.setText(label);
        tv.setTextSize(16);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private void change(int delta) {
        int next = value + delta;
        if (next > MAX) {
            toast(R.string.loop_limit);
            return;
        }
        if (next < MIN) {
            toast(R.string.loop_min);
            return;
        }
        value = next;
        valueText.setText(String.valueOf(value));
        notifyChanged();
    }

    private void showInputDialog() {
        if (!enabled) return;
        Context ctx = getContext();
        boolean overlay = !(ctx instanceof Activity);

        final EditText input = new EditText(ctx);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        input.setText(String.valueOf(value));
        input.setSelectAllOnFocus(true);
        input.setHint(R.string.loop_input_hint);

        MaterialAlertDialogBuilder builder =
                new MaterialAlertDialogBuilder(ctx, com.google.android.material.R.style.ThemeOverlay_Material3_MaterialAlertDialog);
        builder.setTitle(R.string.loop_input_title);
        builder.setView(input);
        builder.setPositiveButton(R.string.common_ok, (d, w) -> commitInput(input.getText().toString()));
        builder.setNegativeButton(R.string.common_cancel, null);
        Dialog dialog = builder.create();
        if (overlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        }
        dialog.show();
        input.requestFocus();
    }

    private void commitInput(String raw) {
        try {
            int n = Integer.parseInt(raw.trim());
            if (n < MIN || n > MAX) {
                toast(R.string.loop_invalid);
                return;
            }
            value = n;
            valueText.setText(String.valueOf(value));
            notifyChanged();
        } catch (NumberFormatException e) {
            toast(R.string.loop_invalid);
        }
    }

    private void notifyChanged() {
        if (listener != null) listener.onValueChanged(value);
    }

    private int clamp(int v) {
        return Math.max(MIN, Math.min(MAX, v));
    }

    private void applyColors() {
        int color = enabled
                ? ContextCompat.getColor(getContext(), dark ? R.color.white : R.color.text_primary)
                : ContextCompat.getColor(getContext(), dark ? R.color.float_text_label : R.color.text_secondary);
        minusBtn.setTextColor(color);
        valueText.setTextColor(color);
        plusBtn.setTextColor(color);
    }

    private void toast(int resId) {
        Toast.makeText(getContext(), resId, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
