package com.mardous.booming.playback.processor

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class StudioMeterSinkTest {
    @Test
    fun stereoPcmPassesThroughByteForByte() {
        val processor = TeeAudioProcessor(StudioMeterSink())
        processor.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val pcm = ByteArray(1024 * 4) { (it * 17).toByte() }
        val input = ByteBuffer.allocateDirect(pcm.size).order(ByteOrder.nativeOrder())
        input.put(pcm).flip()
        processor.queueInput(input)
        val output = processor.output
        val actual = ByteArray(output.remaining())
        output.get(actual)
        assertArrayEquals(pcm, actual)
    }
}
