package com.mardous.booming.playback.processor

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.mardous.booming.studiorack.RackSignal
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/** Reads decoded PCM and forwards the original bytes to the audio sink. */
@OptIn(UnstableApi::class)
class StudioMeterProcessor : BaseAudioProcessor() {
    private var frames = 0
    private var energyLeft = 0.0
    private var energyRight = 0.0
    private var peakLeft = 0.0
    private var peakRight = 0.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.channelCount > 0 && inputAudioFormat.bytesPerFrame > 0 &&
            ByteUtils.isSupportedEncoding(inputAudioFormat.encoding)
        ) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val data = inputBuffer.duplicate().order(inputBuffer.order())
        val blockSize = max(1, format.sampleRate * 512 / 48000)
        while (data.remaining() >= format.bytesPerFrame) {
            val end = data.position() + format.bytesPerFrame
            val left = ByteUtils.readSample(data, format.encoding).toDouble()
            val right = if (format.channelCount == 1) left else
                ByteUtils.readSample(data, format.encoding).toDouble()
            data.position(end)
            energyLeft += left * left
            energyRight += right * right
            peakLeft = max(peakLeft, abs(left))
            peakRight = max(peakRight, abs(right))
            if (++frames == blockSize) {
                RackSignal.publish(
                    db(energyLeft / frames), db(energyRight / frames),
                    db(peakLeft * peakLeft), db(peakRight * peakRight)
                )
                resetBlock()
            }
        }
        val output = replaceOutputBuffer(inputBuffer.remaining())
        output.put(inputBuffer)
        output.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        resetBlock()
        RackSignal.clear()
    }

    override fun onReset() {
        resetBlock()
        RackSignal.clear()
    }

    private fun resetBlock() {
        frames = 0
        energyLeft = 0.0
        energyRight = 0.0
        peakLeft = 0.0
        peakRight = 0.0
    }

    private fun db(power: Double) = max(-90.0, 10.0 * log10(power))
}
