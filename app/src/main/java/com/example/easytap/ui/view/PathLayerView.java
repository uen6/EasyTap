package com.example.easytap.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;

import java.util.ArrayList;
import java.util.List;

/**
 * 取点层的轨迹绘制层：把 SWIPE 事件画成带箭头的线，起点/终点各有一个圆点。
 *
 * <p>事件里存的是<b>屏幕绝对坐标</b>（用于 dispatchGesture），而本 View 绘制在取点层根视图的
 * <b>局部坐标系</b>中。两者必须先减去根视图在屏幕上的偏移（{@link #setOrigin}）再绘制，
 * 否则取点窗口不在屏幕原点时（真机状态栏/挖孔/导航栏导致偏移），轨迹会和手指、标记整体错位。
 */
public final class PathLayerView extends View {

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint endFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private List<GestureEvent> events = new ArrayList<>();
    private int originX = 0;
    private int originY = 0;

    public PathLayerView(Context ctx) {
        super(ctx);
        setWillNotDraw(false);
        linePaint.setColor(0xE64F7CFF);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(3));
        linePaint.setStrokeCap(Paint.Cap.ROUND);

        startFill.setColor(0xFF4F7CFF);
        startFill.setStyle(Paint.Style.FILL);

        endFill.setColor(Color.WHITE);
        endFill.setStyle(Paint.Style.FILL);

        ringPaint.setColor(0xFF4F7CFF);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(2));
    }

    /** 绑定事件列表（直接持有引用，取点层内部增删后调用 {@link #invalidate()}）。 */
    public void bind(List<GestureEvent> events) {
        this.events = events == null ? new ArrayList<>() : events;
    }

    /** 设置根视图在屏幕上的偏移，用于把屏幕坐标换算成本 View 的局部坐标。 */
    public void setOrigin(int ox, int oy) {
        this.originX = ox;
        this.originY = oy;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (GestureEvent ev : events) {
            if (ev.type != GestureType.SWIPE || ev.points == null || ev.points.size() < 2) {
                continue;
            }
            GesturePoint p0 = ev.points.get(0);
            GesturePoint p1 = ev.points.get(ev.points.size() - 1);
            float x0 = p0.x - originX;
            float y0 = p0.y - originY;
            float x1 = p1.x - originX;
            float y1 = p1.y - originY;
            path.reset();
            path.moveTo(x0, y0);
            path.lineTo(x1, y1);
            canvas.drawPath(path, linePaint);

            // 起点：实心小圆
            canvas.drawCircle(x0, y0, dp(5), startFill);
            // 终点：白心 + 主色描边，明确「抬起位置」
            canvas.drawCircle(x1, y1, dp(7), endFill);
            canvas.drawCircle(x1, y1, dp(7), ringPaint);
            drawArrow(canvas, x0, y0, x1, y1);
        }
    }

    private void drawArrow(Canvas canvas, float x0, float y0, float x1, float y1) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < dp(18)) return;
        float ux = dx / len;
        float uy = dy / len;
        float head = dp(14);
        float back = dp(11);
        // 箭头尖落在终点圆的外侧，避免遮住终点圆
        float tipX = x1 - ux * dp(8);
        float tipY = y1 - uy * dp(8);
        Path arrow = new Path();
        arrow.moveTo(tipX, tipY);
        arrow.lineTo(tipX - ux * head + uy * back, tipY - uy * head - ux * back);
        arrow.moveTo(tipX, tipY);
        arrow.lineTo(tipX - ux * head - uy * back, tipY - uy * head + ux * back);
        canvas.drawPath(arrow, linePaint);
    }

    private float dp(int v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
