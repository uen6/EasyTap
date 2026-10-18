package com.example.easytap.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** 取点层中的序号圆点标记（32dp，主色实心 + 白色序号）。 */
public final class PointMarkerView extends View {
    private final int index;
    private final Paint circlePaint;
    private final Paint textPaint;
    private float cx;
    private float cy;

    public PointMarkerView(Context ctx, int index, float x, float y) {
        super(ctx);
        this.index = index;
        this.cx = x;
        this.cy = y;
        circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        circlePaint.setColor(0xFF4F7CFF);
        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(dp(14));
    }

    public int getMarkIndex() {
        return index;
    }

    public float getCenterX() {
        return cx;
    }

    public float getCenterY() {
        return cy;
    }

    public void setCenter(float x, float y) {
        this.cx = x;
        this.cy = y;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = dp(16);
        canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, r, circlePaint);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float ty = getHeight() / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(String.valueOf(index + 1), getWidth() / 2f, ty, textPaint);
    }

    private float dp(int v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
