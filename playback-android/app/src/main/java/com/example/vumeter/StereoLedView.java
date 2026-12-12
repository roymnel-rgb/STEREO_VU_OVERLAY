package com.example.vumeter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

public final class StereoLedView extends View {
    private static final int SEGMENTS = 49;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double leftDb = MeterResponse.peakDb(0);
    private double rightDb = leftDb;

    public StereoLedView(Context context, AttributeSet attributes) {
        super(context, attributes);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setPeaks(int left, int right) {
        double nextLeft = MeterResponse.peakDb(left);
        double nextRight = MeterResponse.peakDb(right);
        if (nextLeft != leftDb || nextRight != rightDb) {
            leftDb = nextLeft;
            rightDb = nextRight;
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        paint.setColor(0xff101215);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), 5, 5, paint);
        drawChannel(canvas, "L", leftDb, getHeight() * 0.29f);
        drawChannel(canvas, "R", rightDb, getHeight() * 0.71f);
    }

    private void drawChannel(Canvas canvas, String name, double db, float center) {
        float labelWidth = getHeight() * 0.42f;
        float pitch = (getWidth() - labelWidth * 1.25f) / SEGMENTS;
        if (pitch <= 0) return;
        paint.setColor(0xffcdc9b9);
        paint.setTextSize(getHeight() * 0.23f);
        canvas.drawText(name, labelWidth * 0.3f, center + paint.getTextSize() / 3, paint);
        float halfHeight = getHeight() * 0.14f;
        for (int i = 0; i < SEGMENTS; i++) {
            double threshold = i < 12 ? -60 + 3 * i : i < 24 ? -24 + (i - 12) : -12 + (i - 24) * 0.5;
            boolean lit = db >= threshold;
            if (threshold < -12) paint.setColor(lit ? 0xff29f78c : 0xff123427);
            else if (threshold < -3) paint.setColor(lit ? 0xffffb52e : 0xff392b13);
            else paint.setColor(lit ? 0xffff4048 : 0xff401b1e);
            float x = labelWidth + i * pitch;
            canvas.drawRect(x, center - halfHeight, x + pitch * 0.82f, center + halfHeight, paint);
        }
    }
}
