package io.github.roymnelrgb.stereovu

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.WindowManager

/**
 * Foreground service: owns the MediaProjection, the audio capture thread and the
 * floating overlay window.
 */
class MeterService : Service() {
    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private var view: MeterView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var projection: MediaProjection? = null
    private var capture: AudioCapture? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        prefs = Prefs(this)
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_TOGGLE -> {
                if (view != null) {
                    val led = !NativeBridge.getMode()
                    NativeBridge.setMode(led, true); prefs.led = led
                }
                return START_NOT_STICKY
            }
        }
        if (view != null) return START_NOT_STICKY // already running

        startForegroundCompat()

        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(code, data)
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, null)
        projection = mp

        NativeBridge.coreCreate(AudioCapture.RATE)
        NativeBridge.setReference(prefs.reference)
        val cap = AudioCapture(mp)
        if (!cap.start()) Log.w(TAG, "playback capture unavailable; meters will idle")
        capture = cap

        showOverlay()
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showOverlay() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val aspect = NativeBridge.canvasAspect()
        val w = dp(prefs.widthDp)
        val params = WindowManager.LayoutParams(
            w, (w / aspect).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = prefs.x; y = prefs.y }
        lp = params

        val v = MeterView(
            this, prefs.quality, prefs.led,
            onMoveBy = { dx, dy -> params.x += dx; params.y += dy; wm.updateViewLayout(view, params) },
            onScale = { f ->
                val dm = resources.displayMetrics
                val nw = (params.width * f).toInt().coerceIn(dp(160), dm.widthPixels)
                params.width = nw; params.height = (nw / aspect).toInt()
                wm.updateViewLayout(view, params)
            },
            onModeChanged = { led -> prefs.led = led },
            onGestureEnd = {
                prefs.x = params.x; prefs.y = params.y
                prefs.widthDp = (params.width / resources.displayMetrics.density).toInt()
            },
        )
        view = v
        wm.addView(v, params)
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "VU meter", NotificationManager.IMPORTANCE_LOW))
        fun act(a: String, label: String, req: Int) = Notification.Action.Builder(
            null, label,
            PendingIntent.getService(this, req, Intent(this, MeterService::class.java).setAction(a),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ).build()
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle("Stereo VU overlay")
            .setContentText("Metering device audio")
            .setOngoing(true)
            .addAction(act(ACTION_TOGGLE, "Analogue/LED", 1))
            .addAction(act(ACTION_STOP, "Stop", 2))
            .build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)
    }

    override fun onDestroy() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
        capture?.stop(); capture = null
        projection?.stop(); projection = null
        NativeBridge.coreDestroy()
        super.onDestroy()
    }

    companion object {
        const val TAG = "VuService"
        const val CHANNEL = "vu"
        const val ACTION_STOP = "io.github.roymnelrgb.stereovu.STOP"
        const val ACTION_TOGGLE = "io.github.roymnelrgb.stereovu.TOGGLE"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
    }
}
