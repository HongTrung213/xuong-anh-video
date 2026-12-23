package vn.xuong.app.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES11Ext
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import vn.xuong.app.gl.newTexture
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Lấy từng khung hình của một video theo thời điểm, dùng lúc xuất cho các video chồng.
 * Thời điểm chỉ được tăng dần. [at] phải gọi trong luồng OpenGL; [close] gọi ở luồng nào cũng được.
 */
class Puller(ctx: Context, private val clip: Clip) {
    private val ex = MediaExtractor()
    private val codec: MediaCodec
    private val st: SurfaceTexture
    private val surface: Surface
    private val tex = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
    private val thread = HandlerThread("xuong-pull").apply { start() }
    private val ready = Semaphore(0)
    private val matrix = FloatArray(16)
    private val info = MediaCodec.BufferInfo()
    private var held = -1
    private var next = -1
    private var nextUs = 0L
    private var fed = false
    private var ended = false
    private var shown = false
    private var closed = false

    init {
        ex.setDataSource(ctx, Uri.parse(clip.uri), null)
        val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: throw IOException("Video chồng không có hình")
        ex.selectTrack(i)
        val f = ex.getTrackFormat(i)
        if (Build.VERSION.SDK_INT >= 31) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        ex.seekTo(clip.inMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        st = SurfaceTexture(tex)
        st.setOnFrameAvailableListener({ ready.release() }, Handler(thread.looper))
        surface = Surface(st)
        codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(f, surface, null, 0)
        codec.start()
    }

    private fun feed() {
        if (fed) return
        val i = codec.dequeueInputBuffer(0)
        if (i < 0) return
        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
    }

    private fun show(i: Int) {
        codec.releaseOutputBuffer(i, true)
        if (!ready.tryAcquire(10, TimeUnit.SECONDS)) throw IOException("Bộ giải mã video chồng không trả hình")
        st.updateTexImage(); st.getTransformMatrix(matrix); shown = true
    }

    /** Khung hình đang hiện tại [ms] tính từ đầu clip, theo thời gian đã đổi tốc độ. */
    @Synchronized fun at(ms: Long): Source? {
        if (closed) return null
        val want = (clip.inMs + (ms * clip.speed).toLong()) * 1000
        val limit = System.nanoTime() + 60_000_000_000
        while (true) {
            if (next >= 0) {
                if (nextUs > want && (held >= 0 || shown)) break
                if (held >= 0) codec.releaseOutputBuffer(held, false)
                held = next; next = -1
            }
            if (ended) break
            feed()
            val o = codec.dequeueOutputBuffer(info, 5000)
            if (o >= 0) {
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { ended = true; if (info.size == 0) { codec.releaseOutputBuffer(o, false); continue } }
                next = o; nextUs = info.presentationTimeUs
            } else if (System.nanoTime() > limit) throw IOException("Giải mã video chồng quá lâu")
        }
        if (held >= 0) { show(held); held = -1 }
        return if (shown) Source(tex, true, matrix) else null
    }

    @Synchronized fun close() {
        if (closed) return
        closed = true
        runCatching { codec.stop() }; codec.release(); surface.release(); st.release(); ex.release(); thread.quitSafely()
    }
}
