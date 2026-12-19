package io.github.roymnelrgb.stereovu

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Translucent GLES3 surface that draws the shared renderer. The view owns the
 * gestures: drag to move, pinch to resize, tap the toggle (or double-tap) to flip.
 */
class MeterView(
    ctx: Context,
    private val quality: Int,
    startLed: Boolean,
    private val onMoveBy: (dx: Int, dy: Int) -> Unit,
    private val onScale: (factor: Float) -> Unit,
    private val onModeChanged: (led: Boolean) -> Unit,
    private val onGestureEnd: () -> Unit,
) : GLSurfaceView(ctx), SensorEventListener {

    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var tx = 0f
    private var ty = 0f
    private var down = false

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        preserveEGLContextOnPause = false
        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) = NativeBridge.surfaceCreated(quality, startLed)
            override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) = NativeBridge.surfaceChanged(w, h)
            override fun onDrawFrame(gl: GL10?) = NativeBridge.drawFrame()
        })
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { onScale(d.scaleFactor); return true }
    })

    private val taps = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            // view pixels, origin top-left; the renderer maps to canvas units
            if (NativeBridge.hitToggle(e.x, e.y)) flip()
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean { flip(); return true }
    })

    private fun flip() {
        val led = !NativeBridge.getMode()
        NativeBridge.setMode(led, true)
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        onModeChanged(led)
    }

    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        scaler.onTouchEvent(ev)
        taps.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = ev.rawX; lastY = ev.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> if (!scaler.isInProgress && ev.pointerCount == 1) {
                val dx = (ev.rawX - lastX).toInt(); val dy = (ev.rawY - lastY).toInt()
                if (dragging || dx * dx + dy * dy > 64) {
                    dragging = true; lastX = ev.rawX; lastY = ev.rawY; onMoveBy(dx, dy)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onGestureEnd()
        }
        return true
    }

    // tilt-driven parallax / glass reflections
    override fun onSensorChanged(e: SensorEvent) {
        val x = (-e.values[0] / 6f).coerceIn(-1f, 1f)
        val y = (e.values[1] / 6f).coerceIn(-1f, 1f)
        tx += (x - tx) * 0.15f; ty += (y - ty) * 0.15f
        NativeBridge.setTilt(tx, ty)
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        accel?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }
    override fun onDetachedFromWindow() {
        sm.unregisterListener(this)
        super.onDetachedFromWindow()
    }
}
