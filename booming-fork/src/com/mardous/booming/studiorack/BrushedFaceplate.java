package com.mardous.booming.studiorack;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

final class BrushedFaceplate extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient silver;

    @Override protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        silver = new LinearGradient(0, bounds.top, 0, Math.max(bounds.top + 1, bounds.bottom),
                new int[]{0xfff1f0eb, 0xffadadaa, 0xffdeded9, 0xff969794},
                new float[]{0, 0.27f, 0.72f, 1}, Shader.TileMode.CLAMP);
    }

    @Override public void draw(Canvas canvas) {
        Rect panel = getBounds();
        paint.setShader(silver);
        canvas.drawRect(panel, paint);
        paint.setShader(null);

        for (int y = panel.top + 1; y < panel.bottom; y += 2) {
            int variation = (y * 73) & 31;
            paint.setColor((12 + variation) << 24 | ((y & 2) == 0 ? 0x00ffffff : 0x00474642));
            canvas.drawLine(panel.left, y, panel.right, y, paint);
        }
        float radius = Math.max(3, Math.min(9, panel.height() / 45f));
        float edge = radius + 3;
        screw(canvas, panel.left + edge, panel.top + edge, radius);
        screw(canvas, panel.right - edge, panel.top + edge, radius);
        screw(canvas, panel.left + edge, panel.bottom - edge, radius);
        screw(canvas, panel.right - edge, panel.bottom - edge, radius);
    }

    private void screw(Canvas canvas, float x, float y, float radius) {
        paint.setColor(0xff777976);
        canvas.drawCircle(x, y + 1, radius, paint);
        paint.setColor(0xffd9d9d4);
        canvas.drawCircle(x, y, radius * 0.82f, paint);
        paint.setColor(0xff5e625f);
        canvas.drawLine(x - radius * 0.48f, y - radius * 0.42f,
                x + radius * 0.48f, y + radius * 0.42f, paint);
    }

    @Override public void setAlpha(int alpha) { }

    @Override public void setColorFilter(ColorFilter filter) { }

    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
