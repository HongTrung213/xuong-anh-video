package vn.xuong.app.video

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.min

/**
 * Chỉnh âm lượng và nhỏ dần hai đầu. Bộ có sẵn của Media3 tra bảng cho từng mẫu âm thanh nên rất chậm,
 * bộ này chỉ tính lại hệ số mỗi 64 mẫu. [fadeOutAtUs] âm nghĩa là không nhỏ dần ở cuối.
 */
@OptIn(UnstableApi::class)
class Gain(private val volume: Float, private val fadeInUs: Long = 0, private val fadeOutAtUs: Long = -1, private val fadeOutUs: Long = 0) : BaseAudioProcessor() {
    private var frames = 0L

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT && f.encoding != C.ENCODING_PCM_FLOAT) throw AudioProcessor.UnhandledAudioFormatException(f)
        return if (volume == 1f && fadeInUs == 0L && fadeOutAtUs < 0) AudioProcessor.AudioFormat.NOT_SET else f
    }

    override fun queueInput(input: ByteBuffer) {
        if (!input.hasRemaining()) return
        val out = replaceOutputBuffer(input.remaining())
        val ch = inputAudioFormat.channelCount
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        while (input.remaining() >= inputAudioFormat.bytesPerFrame) {
            val n = min(64, input.remaining() / inputAudioFormat.bytesPerFrame)
            val g = volume * fadeAt(frames * 1_000_000 / inputAudioFormat.sampleRate, fadeInUs, fadeOutAtUs, fadeOutUs)
            if (float) repeat(n * ch) { out.putFloat(input.getFloat() * g) } else repeat(n * ch) { out.putShort((input.getShort() * g).toInt().toShort()) }
            frames += n
        }
        input.position(input.limit())
        out.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) { frames = 0 }
    override fun onReset() { frames = 0 }
}

fun fadeAt(us: Long, inUs: Long, outAtUs: Long, outUs: Long): Float {
    var g = 1f
    if (inUs > 0 && us < inUs) g = us / inUs.toFloat()
    if (outAtUs >= 0 && outUs > 0 && us > outAtUs) g = min(g, 1f - (us - outAtUs) / outUs.toFloat())
    return g.coerceIn(0f, 1f)
}
