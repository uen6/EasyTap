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
 * 取点层的轨迹绘制层：把 SWIPE 事件画成带箭头的线，起点/终点各有一个圆点，
 * 让用户能直观看到「按下位置 → 抬起位置」，而不只是一个序号标记。
 * 坐标与 {@link PointMarkerView} 相同，均为取点层根视图的局部坐标。
 */
public final class PathLayerView extends View {

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint endFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private List<GestureEvent> events = new ArrayList<>();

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

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (GestureEvent ev : events) {
            if (ev.type != GestureType.SWIPE || ev.points == null || ev.points.size() < 2) {
                continue;
            }
            GesturePoint p0 = ev.points.get(0);
            GesturePoint p1 = ev.points.get(ev.points.size() - 1);
            path.reset();
            path.moveTo(p0.x, p0.y);
            path.lineTo(p1.x, p1.y);
            canvas.drawPath(path, linePaint);

            // 起点：实心小圆
            canvas.drawCircle(p0.x, p0.y, dp(5), startFill);
            // 终点：白心 + 主色描边，明确「抬起位置」
            canvas.drawCircle(p1.x, p1.y, dp(7), endFill);
            canvas.drawCircle(p1.x, p1.y, dp(7), ringPaint);
            drawArrow(canvas, p0, p1);
        }
    }

    private void drawArrow(Canvas canvas, GesturePoint from, GesturePoint to) {
        float dx = to.x - from.x;
        float dy = to.y - from.y;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < dp(18)) return;
        float ux = dx / len;
        float uy = dy / len;
        float head = dp(14);
        float back = dp(11);
        // 箭头尖落在终点圆的外侧，避免遮住终点圆
        float tipX = to.x - ux * dp(8);
        float tipY = to.y - uy * dp(8);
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
