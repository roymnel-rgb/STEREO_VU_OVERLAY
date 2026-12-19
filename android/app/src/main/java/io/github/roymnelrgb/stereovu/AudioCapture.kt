package io.github.roymnelrgb.stereovu

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.util.Log

/**
 * Captures everything the device plays (speaker, wired, Bluetooth A2DP...) with
 * AudioPlaybackCapture. Capture happens before output routing, so the meter
 * follows whichever sink is active. Apps that opt out of capture are silent here.
 */
class AudioCapture(private val projection: MediaProjection) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var rec: AudioRecord? = null

    @SuppressLint("MissingPermission") // RECORD_AUDIO is requested by MainActivity
    fun start(): Boolean {
        val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val r = try {
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(cfg)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(maxOf(minBuf, RATE / 25 * 4))
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord build failed", e); return false
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        rec = r
        running = true
        thread = Thread({
            val buf = ShortArray(RATE / 100 * 2) // 10 ms stereo
            try {
                r.startRecording()
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n > 0) NativeBridge.pushS16(buf, n / 2, 2) else if (n < 0) break
                }
            } catch (e: Exception) { Log.e(TAG, "capture loop", e) }
        }, "vu-capture").also { it.priority = Thread.MAX_PRIORITY; it.start() }
        return true
    }

    fun stop() {
        running = false
        try { rec?.stop() } catch (_: Exception) {}
        thread?.join(300)
        rec?.release(); rec = null
    }

    companion object { const val RATE = 48000; private const val TAG = "VuCapture" }
}
