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
    private static final double MIN_AMPLITUDE = Math.pow(10, -20.0 / 20);
    private static final double MAX_AMPLITUDE = Math.pow(10, 3.0 / 20);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pointer = new Path();
    private final Needle left = new Needle();
    private final Needle right = new Needle();
    private final RectF bezel = new RectF(2, 2, 338, 222);
    private final RectF inset = new RectF(7, 7, 333, 217);
    private final RectF face = new RectF(15, 15, 325, 209);
    private final LinearGradient metal = new LinearGradient(0, 2, 0, 222,
            new int[]{0xff797c7e, 0xff242526, 0xff777775}, null, Shader.TileMode.CLAMP);
    private final LinearGradient paper = new LinearGradient(0, 15, 0, 209,
            new int[]{0xffb8b7a9, 0xff989a8e, 0xff3b5369}, null, Shader.TileMode.CLAMP);
    private final LinearGradient glass = new LinearGradient(0, 15, 0, 116,
            0x26ffffff, 0x00ffffff, Shader.TileMode.CLAMP);
    private static final float BANK_WIDTH = 696;
    private static final float BANK_HEIGHT = 224;
    private long previousFrame;

    static int instrumentWidth(int width, int height) {
        return Math.round(BANK_WIDTH * scaleFor(width, height));
    }

    private static float scaleFor(int width, int height) {
        return Math.min(width / BANK_WIDTH, height / BANK_HEIGHT);
    }

    StereoDialView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private static float position(double vu) {
        double amplitude = Math.pow(10, Math.max(-20, Math.min(6, vu)) / 20);
        return (float) ((amplitude - MIN_AMPLITUDE) / (MAX_AMPLITUDE - MIN_AMPLITUDE));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        CaptureService.Reading reading = CaptureService.reading;
        left.target = position(reading.left() - REFERENCE_DBFS);
        right.target = position(reading.right() - REFERENCE_DBFS);
        long now = System.nanoTime();
        float dt = previousFrame == 0 ? 0.016f : Math.min(0.05f, (now - previousFrame) / 1e9f);
        previousFrame = now;
        boolean leftMoving = left.advance(dt);
        boolean rightMoving = right.advance(dt);

        float width = BANK_WIDTH;
        float height = BANK_HEIGHT;
        float scale = scaleFor(getWidth(), getHeight());
        canvas.save();
        canvas.translate((getWidth() - width * scale) / 2, getHeight() - height * scale);
        canvas.scale(scale, scale);
        drawDial(canvas, left.value, "LEFT");
        canvas.translate(356, 0);
        drawDial(canvas, right.value, "RIGHT");
        canvas.restore();

        if (reading.active() || leftMoving || rightMoving) postInvalidateOnAnimation();
        else previousFrame = 0;
    }

    private void drawDial(Canvas canvas, float value, String channel) {
        gradient(canvas, bezel, 4, metal);
        fill(0xff161616);
        canvas.drawRoundRect(inset, 3, 3, paint);
        gradient(canvas, face, 2, paper);
        canvas.save();
        canvas.clipRect(face);
        float cx = 170;
        float cy = 184;
        for (int tick : TICKS) {
            double angle = angle(position(tick));
            fill(tick >= 0 ? 0xff8a261e : 0xff174a9a);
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
        text(canvas, "VU", cx, 128, 28, 0xff163f83, Typeface.SERIF);
        text(canvas, channel, cx, 149, 11, 0xffc3e5ff, Typeface.MONOSPACE);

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
        fill(0xff17191b);
        canvas.drawPath(pointer, paint);
        paint.setStrokeWidth(1.1f);
        canvas.drawLine(cx, cy, tipX, tipY, paint);
        fill(0xff20262a);
        canvas.drawCircle(cx, cy, 7, paint);
        fill(0xffc4d0da);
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
            // Match the reference VU meter's spring frequency and damping.
            // Solve the damped oscillator over the elapsed frame time.
            double omega = 13;
            double decay = 0.8 * omega;
            double dampedOmega = Math.sqrt(omega * omega - decay * decay);
            double offset = value - target;
            double sine = Math.sin(dampedOmega * dt);
            double cosine = Math.cos(dampedOmega * dt);
            double envelope = Math.exp(-decay * dt);
            double coefficient = (velocity + decay * offset) / dampedOmega;
            double displacement = offset * cosine + coefficient * sine;
            double nextPosition = target + envelope * displacement;
            double nextVelocity = envelope * (dampedOmega * (coefficient * cosine - offset * sine)
                    - decay * displacement);

            value = (float) Math.max(-0.06, Math.min(1.08, nextPosition));
            velocity = value <= -0.06f ? (float) Math.max(0, nextVelocity)
                    : value >= 1.08f ? (float) Math.min(0, nextVelocity) : (float) nextVelocity;

            return Math.abs(value - Math.min(target, 1.08f)) > 0.0005f
                    || Math.abs(velocity) > 0.005f;
        }
    }
}
