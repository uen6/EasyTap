package com.example.easytap.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.example.easytap.R;

/**
 * 悬浮窗收起态：16×44dp 圆角长条，热区 48×64dp，可拖动、可点击展开。
 * 长条贴向所在的一侧边缘，热区向屏幕内侧延伸以便抓取。
 */
public final class CollapsedStripView extends View {

    /** 长条贴左边缘。 */
    public static final int SIDE_LEFT = 0;
    /** 长条贴右边缘。 */
    public static final int SIDE_RIGHT = 1;

    public interface Listener {
        void onClick();

        void onDragStart();

        void onDrag(int dx, int dy);

        void onDragEnd();
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable fadeTask = () -> setAlpha(0.55f);

    private Listener listener;
    private float downX, downY;
    private int lastX, lastY;
    private boolean dragging = false;
    private int side = SIDE_RIGHT;

    public CollapsedStripView(Context ctx) {
        super(ctx);
        fillPaint.setColor(ContextCompat.getColor(ctx, R.color.float_strip_bg));
        strokePaint.setColor(ContextCompat.getColor(ctx, R.color.color_primary));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(1));
        linePaint.setColor(ContextCompat.getColor(ctx, R.color.color_primary));
        linePaint.setStrokeWidth(dp(2));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    /** 设置贴边方向：长条绘制在热区的对应侧，视觉上紧贴屏幕边缘。 */
    public void setSide(int side) {
        this.side = side;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // 热区 48×64dp，视觉内容（16×44dp）居中绘制；加宽便于拖动、避免误触侧滑
        setMeasuredDimension(dp(48), dp(64));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.postDelayed(fadeTask, 3000);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(fadeTask);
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
                handler.removeCallbacks(fadeTask);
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
                handler.postDelayed(fadeTask, 3000);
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
        // 视觉内容 16×44dp，贴向所在侧边绘制（热区其余部分作为向内的抓取余量）
        float cw = dp(16);
        float ch = dp(44);
        float inset = dp(2);
        float left = side == SIDE_RIGHT ? getWidth() - cw - inset : inset;
        float top = (getHeight() - ch) / 2f;
        float radius = dp(4);
        canvas.drawRoundRect(left, top, left + cw, top + ch, radius, radius, fillPaint);
        canvas.drawRoundRect(left, top, left + cw, top + ch, radius, radius, strokePaint);
        // 长条中间一条主色竖线
        float cx = left + cw / 2f;
        float lineH = dp(16);
        canvas.drawLine(cx, getHeight() / 2f - lineH / 2f, cx, getHeight() / 2f + lineH / 2f, linePaint);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
