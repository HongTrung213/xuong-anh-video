package vn.xuong.app.ai

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Đọc âm thanh của một file thành một kênh ở tần số [rate], từ [fromMs] tới [toMs]. */
object Pcm {
    fun read(ctx: Context, uri: Uri, rate: Int, fromMs: Long = 0, toMs: Long = 20 * 60_000L, alive: () -> Boolean = { true }): FloatArray {
        val ex = MediaExtractor(); var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return FloatArray(0)
            ex.selectTrack(i); ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val f = ex.getTrackFormat(i)
            val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(f, null, null, 0); c.start()
            var sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
            val out = FloatArray(((toMs - fromMs).coerceIn(0, 20 * 60_000L) * rate / 1000).toInt()); var top = 0
            val info = MediaCodec.BufferInfo(); var fed = false; var idle = 0
            // Mỗi mẫu ra là trung bình các mẫu gốc rơi vào nó, vừa đổi tần số vừa lọc bớt tiếng rít
            var sum = 0f; var n = 0; var cell = -1L; var last = 0f
            fun flush(next: Long) {
                if (cell >= 0 && n > 0) { last = sum / n; if (cell < out.size) { out[cell.toInt()] = last; top = maxOf(top, cell.toInt() + 1) } }
                // File có tần số thấp hơn [rate] thì lặp lại mẫu trước vào chỗ hở
                var k = maxOf(0, cell + 1); if (cell >= 0 && next - cell < 16) while (k < next && k < out.size) { out[k.toInt()] = last; k++ }
                sum = 0f; n = 0; cell = next
            }
            while (idle < 2000 && alive()) {
                if (!fed) { val b = c.dequeueInputBuffer(0); if (b >= 0) {
                    val size = ex.readSampleData(c.getInputBuffer(b)!!, 0)
                    if (size < 0 || ex.sampleTime > toMs * 1000) { c.queueInputBuffer(b, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(b, 0, size, ex.sampleTime, 0); ex.advance() }
                } }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    sr = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = c.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) && c.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (o < 0) { idle++; continue }
                idle = 0
                if (info.size > 0) {
                    val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); val sb = if (float) null else b.asShortBuffer(); val fb = if (float) b.asFloatBuffer() else null
                    val frames = (sb?.remaining() ?: fb!!.remaining()) / ch; val base = (info.presentationTimeUs - fromMs * 1000) * rate / 1_000_000.0; val k = rate / sr.toDouble()
                    for (q in 0 until frames) {
                        val at = Math.floor(base + q * k).toLong(); if (at < 0) continue
                        if (at != cell) flush(at)
                        var v = 0f; for (z in 0 until ch) v += if (sb != null) sb.get(q * ch + z) / 32768f else fb!!.get(q * ch + z)
                        sum += v / ch; n++
                    }
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            flush(Long.MAX_VALUE)
            return out.copyOf(top)
        } finally { runCatching { codec?.stop() }; codec?.release(); ex.release() }
    }
}

/** Một từ nghe được, thời gian tính từ đầu đoạn âm thanh. */
class Word(val startMs: Long, val endMs: Long, val text: String)

/** Nghe tiếng Việt bằng whisper.cpp và mô hình PhoWhisper, chạy ngay trên máy. */
class Ear(ctx: Context) : AutoCloseable {
    private val app = ctx.applicationContext
    private var h = 0L

    /** Các đoạn có tiếng nói. Chỗ ngưng ngắn hơn [gapMs] được coi là nói liền. */
    fun speech(pcm: FloatArray, gapMs: Int): List<LongRange> {
        if (pcm.size < RATE / 5) return emptyList()
        val r = speech(Brain.asset(app, "tieng-noi.bin"), pcm, Brain.threads, gapMs) ?: throw IOException("Không mở được mô hình nghe")
        return (0 until r.size / 2).map { r[it * 2]..r[it * 2 + 1] }
    }

    /** Chép lời đoạn [part] của [pcm], dài không quá 28 giây. [speech] là các chỗ có tiếng nói, để đoán giờ của từng từ. */
    fun words(pcm: FloatArray, part: LongRange, speech: List<LongRange>): List<Word> {
        if (h == 0L) { h = open(Brain.asset(app, "nghe.bin")); if (h == 0L) throw IOException("Không mở được mô hình nghe") }
        val a = (part.first * RATE / 1000).toInt().coerceIn(0, pcm.size); val b = (part.last * RATE / 1000).toInt().coerceIn(a, pcm.size)
        // Bộ nghe từ chối đoạn quá ngắn, nên thêm khoảng lặng cho đủ một giây rưỡi
        val cut = pcm.copyOfRange(a, b).let { if (it.size < RATE * 3 / 2) it.copyOf(RATE * 3 / 2) else it }
        val raw = listen(h, cut, (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 6)) ?: throw IOException("Mô hình nghe báo lỗi")
        return Lines.spread(String(raw, Charsets.UTF_8), part, speech)
    }

    override fun close() { if (h != 0L) close(h); h = 0L }

    private external fun open(model: ByteBuffer): Long
    private external fun close(h: Long)
    private external fun listen(h: Long, pcm: FloatArray, threads: Int): ByteArray?
    private external fun speech(model: ByteBuffer, pcm: FloatArray, threads: Int, gapMs: Int): LongArray?

    companion object {
        const val RATE = 16000
        init {
            // Chip từ khoảng 2018 có phép nhân số nguyên theo cụm, nghe nhanh hơn vài lần
            val f = runCatching { File("/proc/cpuinfo").readLines().filter { it.startsWith("Features") } }.getOrDefault(emptyList())
            val quick = android.os.Process.is64Bit() && f.isNotEmpty() && f.all { " asimddp" in it && " asimdhp" in it }
            try { System.loadLibrary(if (quick) "nghe_nhanh" else "nghe") } catch (_: UnsatisfiedLinkError) { System.loadLibrary("nghe") }
        }
    }
}
