package com.example.easytap.record;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.easytap.R;
import com.example.easytap.core.LogX;

/** 录制透明全屏捕获层：接收触摸并采样，顶部操作条含「完成」。 */
public final class CaptureOverlay extends FrameLayout {
    private static final String TAG = "CaptureOverlay";
    private static final long AUTO_STOP_MS = 10_000L;

    public interface Listener {
        void onStrokeStart(long tMs);

        void onPoint(float x, float y, long tMs);

        void onStrokeEnd(long tMs);

        void onDone();
    }

    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autoStopTask;
    private TextView countText;

    public CaptureOverlay(Context ctx, Listener l) {
        super(ctx);
        this.listener = l;
        this.autoStopTask = () -> {
            LogX.w(TAG, "10s no operation, auto finish");
            listener.onDone();
        };
        setBackgroundColor(Color.TRANSPARENT);
        buildTopBar(ctx);
        scheduleAutoStop();
    }

    private void buildTopBar(Context ctx) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xCC000000);
        int pad = dp(12);
        bar.setPadding(pad, 0, pad, 0);

        countText = new TextView(ctx);
        countText.setTextColor(Color.WHITE);
        countText.setTextSize(14);
        countText.setText(getContext().getString(R.string.rec_recording, 0));

        Button done = new Button(ctx);
        done.setText(R.string.rec_done);
        done.setOnClickListener(v -> listener.onDone());

        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        bar.addView(countText, tvLp);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        bar.addView(done, btnLp);

        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(56), Gravity.TOP));
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        // 顶部操作条区域不捕获（交给控件）
        if (ev.getY() < dp(56)) {
            return super.onTouchEvent(ev);
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                listener.onStrokeStart(ev.getEventTime());
                listener.onPoint(ev.getRawX(), ev.getRawY(), ev.getEventTime());
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < ev.getHistorySize(); i++) {
                    listener.onPoint(ev.getHistoricalX(i), ev.getHistoricalY(i),
                            ev.getHistoricalEventTime(i));
                }
                listener.onPoint(ev.getRawX(), ev.getRawY(), ev.getEventTime());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                listener.onPoint(ev.getRawX(), ev.getRawY(), ev.getEventTime());
                listener.onStrokeEnd(ev.getEventTime());
                scheduleAutoStop();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                LogX.w(TAG, "multi-touch ignored");
                break;
            default:
                break;
        }
        return true;
    }

    public void updateCount(int n) {
        if (countText != null) {
            countText.setText(getContext().getString(R.string.rec_recording, n));
        }
    }

    public void cancelAutoStop() {
        handler.removeCallbacks(autoStopTask);
    }

    private void scheduleAutoStop() {
        handler.removeCallbacks(autoStopTask);
        handler.postDelayed(autoStopTask, AUTO_STOP_MS);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
