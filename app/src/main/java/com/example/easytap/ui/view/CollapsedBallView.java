package com.example.easytap.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/** 悬浮窗收起态：44dp 圆球，可拖动、可点击展开、录制中态为红色脉冲圆点。 */
public final class CollapsedBallView extends View {

    public interface Listener {
        void onClick();

        void onDragStart();

        void onDrag(int dx, int dy);

        void onDragEnd();
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Listener listener;
    private boolean recording = false;
    private float downX, downY;
    private int lastX, lastY;
    private boolean dragging = false;
    private ValueAnimator pulse;

    public CollapsedBallView(Context ctx) {
        super(ctx);
        fillPaint.setColor(0xE61F2126);
        strokePaint.setColor(0xFF4F7CFF);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(1));
        iconPaint.setColor(Color.WHITE);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setRecording(boolean r) {
        this.recording = r;
        if (r) {
            startPulse();
        } else {
            stopPulse();
        }
        invalidate();
    }

    private void startPulse() {
        if (pulse != null) return;
        pulse = ValueAnimator.ofFloat(1.0f, 1.15f, 1.0f);
        pulse.setDuration(1200);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.addUpdateListener(a -> {
            float s = (float) a.getAnimatedValue();
            setScaleX(s);
            setScaleY(s);
        });
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) {
            pulse.cancel();
            pulse = null;
        }
        setScaleX(1f);
        setScaleY(1f);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopPulse();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX();
                downY = ev.getRawY();
                lastX = (int) ev.getRawX();
                lastY = (int) ev.getRawY();
                dragging = false;
                setAlpha(1f);
                return true;
            case MotionEvent.ACTION_MOVE: {
                int dx = (int) (ev.getRawX() - lastX);
                int dy = (int) (ev.getRawY() - lastY);
                if (!dragging && (Math.abs(ev.getRawX() - downX) > dp(8)
                        || Math.abs(ev.getRawY() - downY) > dp(8))) {
                    dragging = true;
                    if (listener != null) listener.onDragStart();
                }
                if (dragging && listener != null) {
                    listener.onDrag(dx, dy);
                }
                lastX = (int) ev.getRawX();
                lastY = (int) ev.getRawY();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    if (listener != null) listener.onDragEnd();
                } else {
                    if (listener != null) listener.onClick();
                }
                dragging = false;
                return true;
            default:
                return super.onTouchEvent(ev);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = getWidth() / 2f;
        canvas.drawCircle(r, r, r - dp(1), fillPaint);
        canvas.drawCircle(r, r, r - dp(1), strokePaint);
        if (recording) {
            iconPaint.setColor(0xFFFF3B30);
            canvas.drawCircle(r, r, dp(9), iconPaint);
        } else {
            iconPaint.setColor(Color.WHITE);
            Path tri = new Path();
            tri.moveTo(r - dp(6), r - dp(10));
            tri.lineTo(r - dp(6), r + dp(10));
            tri.lineTo(r + dp(11), r);
            tri.close();
            canvas.drawPath(tri, iconPaint);
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
