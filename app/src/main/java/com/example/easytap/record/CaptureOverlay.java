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
import com.example.easytap.core.ScreenMetrics;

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
    private LinearLayout topBar;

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
        // overlay 铺在状态栏下方，必须自己让出状态栏高度，否则「完成」会被系统图标压住
        bar.setPadding(pad, ScreenMetrics.statusBarHeight(ctx), pad, 0);

        countText = new TextView(ctx);
        countText.setTextColor(Color.WHITE);
        countText.setTextSize(14);
        countText.setSingleLine(true);
        countText.setText(getContext().getString(R.string.rec_recording, 0));

        TextView done = new TextView(ctx);
        done.setText(R.string.rec_done);
        done.setTextColor(0xFF4F7CFF);
        done.setTextSize(14);
        done.setGravity(Gravity.CENTER);
        done.setPadding(dp(12), 0, dp(4), 0);
        done.setClickable(true);
        done.setOnClickListener(v -> listener.onDone());

        int contentH = dp(56);
        bar.addView(countText, new LinearLayout.LayoutParams(0, contentH, 1f));
        bar.addView(done, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, contentH));

        int barH = ScreenMetrics.statusBarHeight(ctx) + contentH;
        topBar = bar;
        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, barH, Gravity.TOP));
    }

    /** 顶部操作条总高度（含状态栏内边距），此区域不参与录制采样。 */
    private int topBarHeight() {
        return topBar == null ? dp(56) : topBar.getHeight();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        // 顶部操作条区域不捕获（交给控件）
        if (ev.getY() < topBarHeight()) {
            return super.onTouchEvent(ev);
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                scheduleAutoStop();
                listener.onStrokeStart(ev.getEventTime());
                listener.onPoint(ev.getRawX(), ev.getRawY(), ev.getEventTime());
                break;
            case MotionEvent.ACTION_MOVE: {
                // 历史点只有视图局部坐标，用当前 raw/local 偏移还原为 raw，避免坐标整体偏移
                float offsetX = ev.getRawX() - ev.getX();
                float offsetY = ev.getRawY() - ev.getY();
                for (int i = 0; i < ev.getHistorySize(); i++) {
                    listener.onPoint(ev.getHistoricalX(i) + offsetX,
                            ev.getHistoricalY(i) + offsetY,
                            ev.getHistoricalEventTime(i));
                }
                listener.onPoint(ev.getRawX(), ev.getRawY(), ev.getEventTime());
                break;
            }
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
