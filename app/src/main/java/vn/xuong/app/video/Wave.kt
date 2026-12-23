package vn.xuong.app.video

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/** Độ to của âm thanh theo thời gian, mỗi [STEP_MS] một giá trị 0..1, để vẽ dạng sóng trên dòng thời gian. */
object Wave {
    const val STEP_MS = 40L
    private const val LIMIT_MS = 20 * 60_000L

    fun read(ctx: Context, uri: Uri): FloatArray {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return FloatArray(0)
            ex.selectTrack(i)
            val f = ex.getTrackFormat(i)
            val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(f, null, null, 0); c.start()
            var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
            val out = ArrayList<Float>(); val info = MediaCodec.BufferInfo(); var fed = false; var idle = 0
            while (idle < 2000) {
                if (!fed) { val n = c.dequeueInputBuffer(0); if (n >= 0) {
                    val size = ex.readSampleData(c.getInputBuffer(n)!!, 0)
                    if (size < 0 || ex.sampleTime > LIMIT_MS * 1000) { c.queueInputBuffer(n, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(n, 0, size, ex.sampleTime, 0); ex.advance() }
                } }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = c.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) && c.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (o < 0) { idle++; continue }
                idle = 0
                if (info.size > 0) {
                    val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    val sb = if (float) null else b.asShortBuffer(); val fb = if (float) b.asFloatBuffer() else null
                    val n = sb?.remaining() ?: fb!!.remaining()
                    // Chỉ xem một phần các mẫu: đủ để vẽ mà nhanh hơn nhiều
                    var k = 0
                    while (k < n) {
                        val v = abs(if (sb != null) sb.get(k) / 32768f else fb!!.get(k))
                        val at = ((info.presentationTimeUs / 1000 + k / ch * 1000L / rate) / STEP_MS).toInt().coerceAtLeast(0)
                        while (out.size <= at) out += 0f
                        out[at] = max(out[at], v)
                        k += 7
                    }
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return out.toFloatArray()
        } finally { runCatching { codec?.stop() }; codec?.release(); ex.release() }
    }
}
