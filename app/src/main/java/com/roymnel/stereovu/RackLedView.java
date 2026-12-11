package com.roymnel.stereovu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

final class RackLedView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double left = -90;
    private double right = -90;

    RackLedView(Context context) {
        super(context);
        setContentDescription("Stereo signal levels");
    }

    void setLevels(double left, double right) {
        this.left = left;
        this.right = right;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        paint.setColor(0xff0b100d);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), 5, 5, paint);
        drawChannel(canvas, "L", left, 0.31f);
        drawChannel(canvas, "R", right, 0.69f);
    }

    private void drawChannel(Canvas canvas, String name, double level, float row) {
        float center = getHeight() * row;
        float label = getHeight() * 0.33f;
        paint.setTextSize(getHeight() * 0.21f);
        paint.setColor(0xffdbdbc9);
        canvas.drawText(name, label * 0.25f, center + paint.getTextSize() / 3, paint);
        float step = (getWidth() - label * 1.4f) / 16;
        if (step <= 0) return;
        for (int i = 0; i < 16; i++) {
            double threshold = -60 + i * 4;
            paint.setColor(level < threshold ? 0xff263129
                    : i >= 14 ? 0xffe66344 : i >= 10 ? 0xffffbd55 : 0xff85df65);
            float x = label + i * step;
            canvas.drawRect(x, center - getHeight() * 0.09f,
                    x + step * 0.78f, center + getHeight() * 0.09f, paint);
        }
    }
}
