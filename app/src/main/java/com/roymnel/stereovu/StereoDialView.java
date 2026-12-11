package com.roymnel.stereovu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

final class StereoDialView extends View {
    private static final int[] TICKS = {-20, -10, -7, -5, -3, -2, -1, 0, 1, 2, 3};
    private static final int[] LABELS = {-20, -10, -5, 0, 3};
    private static final double REFERENCE_DBFS = -18;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pointer = new Path();
    private final Needle left = new Needle();
    private final Needle right = new Needle();
    private final RectF bezel = new RectF(2, 2, 338, 222);
    private final RectF inset = new RectF(7, 7, 333, 217);
    private final RectF face = new RectF(15, 15, 325, 209);
    private final LinearGradient metal = new LinearGradient(0, 2, 0, 222,
            new int[]{0xff6a6258, 0xff292724, 0xff4a4239}, null, Shader.TileMode.CLAMP);
    private final LinearGradient paper = new LinearGradient(0, 15, 0, 209,
            new int[]{0xffffe8b8, 0xffeec589, 0xffc68a4c}, null, Shader.TileMode.CLAMP);
    private final LinearGradient glass = new LinearGradient(0, 15, 0, 116,
            0x26ffffff, 0x00ffffff, Shader.TileMode.CLAMP);
    private long previousFrame;

    StereoDialView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setLevels(double leftDbfs, double rightDbfs) {
        left.target = position(leftDbfs - REFERENCE_DBFS);
        right.target = position(rightDbfs - REFERENCE_DBFS);
        invalidate();
    }

    private static float position(double vu) {
        double limited = Math.max(-20, Math.min(3, vu));
        return (float) (Math.log1p((limited + 20) / 5) / Math.log1p(23.0 / 5));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.nanoTime();
        float dt = previousFrame == 0 ? 0.016f : Math.min(0.025f, (now - previousFrame) / 1e9f);
        previousFrame = now;
        boolean leftMoving = left.advance(dt);
        boolean rightMoving = right.advance(dt);

        boolean stack = getWidth() < getHeight() * 1.05f;
        float width = stack ? 340 : 696;
        float height = stack ? 464 : 224;
        float scale = Math.min(getWidth() / width, getHeight() / height);
        canvas.save();
        canvas.translate((getWidth() - width * scale) / 2, (getHeight() - height * scale) / 2);
        canvas.scale(scale, scale);
        drawDial(canvas, left.value, "LEFT");
        canvas.translate(stack ? 0 : 356, stack ? 240 : 0);
        drawDial(canvas, right.value, "RIGHT");
        canvas.restore();

        if (leftMoving || rightMoving) postInvalidateOnAnimation();
        else previousFrame = 0;
    }

    private void drawDial(Canvas canvas, float value, String channel) {
        gradient(canvas, bezel, 17, metal);
        fill(0xff161616);
        canvas.drawRoundRect(inset, 14, 14, paint);
        gradient(canvas, face, 8, paper);
        canvas.save();
        canvas.clipRect(face);
        float cx = 170;
        float cy = 184;
        for (int tick : TICKS) {
            double angle = angle(position(tick));
            fill(tick >= 0 ? 0xff982d23 : 0xff352619);
            paint.setStrokeWidth(tick == 0 ? 2.7f : 1.7f);
            canvas.drawLine(x(cx, 111, angle), y(cy, 111, angle),
                    x(cx, 122, angle), y(cy, 122, angle), paint);
        }
        for (int label : LABELS) {
            double angle = angle(position(label));
            text(canvas, label > 0 ? "+" + label : Integer.toString(label),
                    x(cx, 140, angle), y(cy, 140, angle) + 5, 13,
                    label >= 0 ? 0xff982d23 : 0xff352619, Typeface.MONOSPACE);
        }
        text(canvas, "VU", cx, 128, 28, 0xff453322, Typeface.SERIF);
        text(canvas, channel, cx, 149, 11, 0xff573c28, Typeface.MONOSPACE);

        double angle = angle(value);
        float tipX = x(cx, 116, angle);
        float tipY = y(cy, 116, angle);
        fill(0x4437241b);
        paint.setStrokeWidth(4);
        canvas.drawLine(cx + 3, cy + 4, tipX + 3, tipY + 4, paint);
        pointer.rewind();
        pointer.moveTo(cx - 3, cy + 6);
        pointer.lineTo(cx + 3, cy + 6);
        pointer.lineTo(tipX, tipY);
        pointer.close();
        fill(0xff402317);
        canvas.drawPath(pointer, paint);
        paint.setStrokeWidth(1.1f);
        canvas.drawLine(cx, cy, tipX, tipY, paint);
        fill(0xff44291b);
        canvas.drawCircle(cx, cy, 7, paint);
        fill(0xffba864c);
        canvas.drawCircle(cx, cy, 3, paint);
        gradient(canvas, face, 8, glass);
        canvas.restore();
    }

    private static double angle(float position) {
        return Math.toRadians(-51 + 102 * position);
    }

    private static float x(float center, float radius, double angle) {
        return center + (float) (radius * Math.sin(angle));
    }

    private static float y(float center, float radius, double angle) {
        return center - (float) (radius * Math.cos(angle));
    }

    private void fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void gradient(Canvas canvas, RectF rect, float radius, Shader shader) {
        fill(Color.WHITE);
        paint.setShader(shader);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);
    }

    private void text(Canvas canvas, String label, float x, float y, float size,
                      int color, Typeface font) {
        fill(color);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(font);
        paint.setTextSize(size);
        canvas.drawText(label, x, y, paint);
    }

    private static final class Needle {
        private float target;
        private float value;
        private float velocity;

        boolean advance(float dt) {
            if (Math.abs(target - value) < 0.001f && Math.abs(velocity) < 0.012f) {
                value = target;
                velocity = 0;
                return false;
            }
            float omega = 13.5f;
            velocity += (omega * omega * (target - value) - 2 * 0.82f * omega * velocity) * dt;
            value = Math.max(0, Math.min(1, value + velocity * dt));
            return true;
        }
    }
}
