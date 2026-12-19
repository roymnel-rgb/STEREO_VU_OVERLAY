package io.github.roymnelrgb.stereovu

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Launcher screen. Runs the three permission steps in order (overlay, microphone
 * /record-audio, screen-capture consent used for playback capture), then starts
 * MeterService and closes.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(pad, pad, pad, pad)
        }
        col.addView(TextView(this).apply {
            text = "Stereo VU Overlay"; textSize = 24f; gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            text = "Floating analogue / LED VU meter for whatever this device is playing, Bluetooth included."
            gravity = Gravity.CENTER; setPadding(0, pad, 0, pad)
        }
        col.addView(status)
        col.addView(Button(this).apply { text = "Start meter"; setOnClickListener { begin() } })
        col.addView(Button(this).apply {
            text = "Stop meter"
            setOnClickListener { startService(Intent(this@MainActivity, MeterService::class.java).setAction(MeterService.ACTION_STOP)) }
        })
        setContentView(col)
    }

    private fun begin() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = "Allow \"Display over other apps\", then press Start again."
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.RECORD_AUDIO
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty()) { requestPermissions(need.toTypedArray(), REQ_PERM); return }
        askCapture()
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        if (rc != REQ_PERM) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) askCapture()
        else status.text = "Audio permission is needed to meter what the device plays."
    }

    private fun askCapture() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE)
    }

    @Deprecated("plain Activity, no androidx")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        if (rc != REQ_CAPTURE) return
        if (res != RESULT_OK || data == null) { status.text = "Capture consent was declined."; return }
        val i = Intent(this, MeterService::class.java)
            .putExtra(MeterService.EXTRA_CODE, res).putExtra(MeterService.EXTRA_DATA, data)
        startForegroundService(i)
        finish()
    }

    companion object { private const val REQ_PERM = 1; private const val REQ_CAPTURE = 2 }
}
