package com.mardous.booming.playback.processor

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.mardous.booming.studiorack.RackSignal
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/** Observes the read-only PCM feed. Media3 owns the buffers used for playback. */
@OptIn(UnstableApi::class)
class StudioMeterSink : TeeAudioProcessor.AudioBufferSink {
    private var format = AudioProcessor.AudioFormat.NOT_SET
    private var blockSize = 0
    private var frames = 0
    private var energyLeft = 0.0
    private var energyRight = 0.0
    private var peakLeft = 0.0
    private var peakRight = 0.0

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        resetBlock()
        RackSignal.clear()
        format = AudioProcessor.AudioFormat.NOT_SET
        if (sampleRateHz <= 0 || channelCount <= 0 || !ByteUtils.isSupportedEncoding(encoding)) return
        try {
            val next = AudioProcessor.AudioFormat(sampleRateHz, channelCount, encoding)
            if (next.bytesPerFrame <= 0) return
            blockSize = max(1, sampleRateHz * 512 / 48000)
            format = next
        } catch (error: RuntimeException) {
            disable(error)
        }
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (format == AudioProcessor.AudioFormat.NOT_SET) return
        try {
            while (buffer.remaining() >= format.bytesPerFrame) {
                val end = buffer.position() + format.bytesPerFrame
                val left = ByteUtils.readSample(buffer, format.encoding).toDouble()
                val right = if (format.channelCount == 1) left else
                    ByteUtils.readSample(buffer, format.encoding).toDouble()
                buffer.position(end)
                energyLeft += left * left
                energyRight += right * right
                peakLeft = max(peakLeft, abs(left))
                peakRight = max(peakRight, abs(right))
                if (++frames == blockSize) {
                    RackSignal.publish(
                        db(energyLeft / frames), db(energyRight / frames),
                        db(peakLeft * peakLeft), db(peakRight * peakRight),
                        frames * 1_000_000_000L / format.sampleRate
                    )
                    resetBlock()
                }
            }
        } catch (error: RuntimeException) {
            disable(error)
        }
    }

    private fun disable(error: RuntimeException) {
        format = AudioProcessor.AudioFormat.NOT_SET
        resetBlock()
        RackSignal.clear()
        Log.w("StudioRackPlayback", "Meter sampling disabled until the next audio format", error)
    }

    private fun resetBlock() {
        frames = 0
        energyLeft = 0.0
        energyRight = 0.0
        peakLeft = 0.0
        peakRight = 0.0
    }

    private fun db(power: Double) = if (power.isFinite()) max(-90.0, 10.0 * log10(power)) else -90.0
}
