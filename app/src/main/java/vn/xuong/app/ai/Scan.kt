package vn.xuong.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** Đọc lướt một video thành các khung hình nhỏ để phân tích, nhanh hơn nhiều so với xin từng ảnh từ hệ thống. */
object Scan {
    /**
     * Gọi [each] với từng khung cách nhau ít nhất [stepMs], cạnh dài [side], đã xoay đúng chiều. Trả về false để dừng.
     * Bước dài hơn khoảng cách khung khóa thì nhảy thẳng tới khung khóa, khỏi giải mã phần ở giữa.
     */
    fun frames(ctx: Context, uri: Uri, fromMs: Long, toMs: Long, stepMs: Long, side: Int, each: (Long, Bitmap) -> Boolean) {
        val ex = MediaExtractor(); var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: throw IOException("File không có hình")
            ex.selectTrack(i)
            val f = ex.getTrackFormat(i); val turn = if (f.containsKey(MediaFormat.KEY_ROTATION)) f.getInteger(MediaFormat.KEY_ROTATION) else 0
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            if (Build.VERSION.SDK_INT >= 31) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(f, null, null, 0); c.start()
            val jump = stepMs >= 700
            ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info = MediaCodec.BufferInfo(); var fed = false; var next = fromMs; var idle = 0; var lastKey = -1L
            while (idle < 1000) {
                if (!fed) { val b = c.dequeueInputBuffer(0); if (b >= 0) {
                    if (jump && lastKey >= 0) {
                        // Xin khung khóa kế tiếp cách khung vừa đọc ít nhất một bước
                        ex.seekTo((lastKey + stepMs) * 1000, MediaExtractor.SEEK_TO_NEXT_SYNC)
                    }
                    val n = ex.readSampleData(c.getInputBuffer(b)!!, 0); val t = ex.sampleTime
                    if (n < 0 || t > toMs * 1000 || (jump && lastKey >= 0 && t / 1000 <= lastKey)) { c.queueInputBuffer(b, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { c.queueInputBuffer(b, 0, n, t, 0); if (jump) lastKey = t / 1000 else ex.advance() }
                } }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o < 0) { idle++; continue }
                idle = 0
                val ms = info.presentationTimeUs / 1000
                val go = if (info.size > 0 && (jump || ms >= next) && ms <= toMs) { next = ms + stepMs; c.getOutputImage(o)?.use { each(ms, small(it, side, turn)) } ?: throw IOException("Bộ giải mã không trả hình") } else true
                c.releaseOutputBuffer(o, false)
                if (!go || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
            throw IOException("Đọc video quá lâu")
        } finally { runCatching { codec?.stop() }; codec?.release(); ex.release() }
    }

    private fun small(im: Image, side: Int, turn: Int): Bitmap {
        val r = im.cropRect; val k = side / max(r.width(), r.height()).toFloat()
        val sw = max(1, (r.width() * k).roundToInt()); val sh = max(1, (r.height() * k).roundToInt())
        val odd = turn % 180 != 0; val w = if (odd) sh else sw; val h = if (odd) sw else sh
        val (yp, up, vp) = im.planes; val yb = yp.buffer; val ub = up.buffer; val vb = vp.buffer
        // Video 10 bit: mỗi giá trị hai byte, byte sau là phần cao
        val deep = im.format == ImageFormat.YCBCR_P010; val hi = if (deep) 1 else 0
        val px = IntArray(w * h); val tap = max(1, (1 / k / 2).toInt()).coerceAtMost(8)
        for (y in 0 until sh) for (x in 0 until sw) {
            val a = r.left + ((x + .5f) / k).toInt().coerceAtMost(r.width() - 1); val b = r.top + ((y + .5f) / k).toInt().coerceAtMost(r.height() - 1)
            // Bốn điểm quanh tâm ô để bớt răng cưa
            var l = 0
            for (q in 0..3) { val xx = (a + if (q and 1 == 0) -tap / 2 else tap / 2).coerceIn(r.left, r.right - 1); val yy = (b + if (q < 2) -tap / 2 else tap / 2).coerceIn(r.top, r.bottom - 1); l += yb.get(yy * yp.rowStride + xx * yp.pixelStride + hi).toInt() and 255 }
            val co = b / 2 * up.rowStride + a / 2 * up.pixelStride + hi; val cv = b / 2 * vp.rowStride + a / 2 * vp.pixelStride + hi
            val yy = 1.164f * (l / 4f - 16); val u = (ub.get(co).toInt() and 255) - 128; val v = (vb.get(cv).toInt() and 255) - 128
            val rr = (yy + 1.793f * v).toInt().coerceIn(0, 255); val gg = (yy - .213f * u - .533f * v).toInt().coerceIn(0, 255); val bb = (yy + 2.112f * u).toInt().coerceIn(0, 255)
            val to = when (turn) { 90 -> x * w + (w - 1 - y); 180 -> (h - 1 - y) * w + (w - 1 - x); 270 -> (h - 1 - x) * w + y; else -> y * w + x }
            px[to] = -0x1000000 or (rr shl 16) or (gg shl 8) or bb
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Biểu đồ màu 4 x 4 x 4, tổng bằng 1. */
    fun histogram(px: IntArray): FloatArray { val o = FloatArray(64); for (c in px) o[(c shr 22 and 3) * 16 + (c shr 14 and 3) * 4 + (c shr 6 and 3)] += 1f / px.size; return o }
}
