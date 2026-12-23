package vn.xuong.app.video

import android.content.Context
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.transformer.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Media
import vn.xuong.app.gl.uploadTexture
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bộ dựng khung dùng chung cho mọi clip trong một lần xuất, để chuyển cảnh nhớ được khung cuối của clip trước.
 * Media3 giải phóng chương trình của clip cũ trước khi mở clip mới nên không được dọn theo từng clip;
 * toàn bộ texture tự mất khi Media3 hủy ngữ cảnh OpenGL lúc xuất xong.
 */
private class Session(val ctx: Context, val project: Project, val w: Int, val h: Int) {
    private var r: FrameRenderer? = null
    private var owner: EGLContext? = null

    fun renderer(): FrameRenderer {
        val now = EGL14.eglGetCurrentContext()
        if (r == null || owner != now) { r = FrameRenderer(ctx); owner = now }
        return r!!
    }

    private val pullers = HashMap<String, Puller>()
    private val images = HashMap<String, Int>()
    private var closed = false

    /** Hình của các video chồng đang hiện tại thời điểm [ms]. Bộ giải mã nào hết việc thì đóng ngay để nhường chỗ. */
    @Synchronized fun pips(ms: Long): List<Pair<Pip, Source>> {
        if (closed) return emptyList()
        val on = project.pips.filter { ms >= it.startMs && ms < it.endMs }
        pullers.keys.filter { k -> on.none { it.id == k } }.forEach { pullers.remove(it)!!.close() }
        return on.mapNotNull { q ->
            val c = q.clip
            val s = if (c.image) Source(images.getOrPut(c.uri) {
                val b = Media.load(ctx, Uri.parse(c.uri), 2160); uploadTexture(b)
            }, false, FrameRenderer.FLIPPED) else pullers.getOrPut(q.id) { Puller(ctx, c) }.at(ms - q.startMs)
            s?.let { q to it }
        }
    }

    @Synchronized fun close() { closed = true; pullers.values.forEach { it.close() }; pullers.clear() }
}

@OptIn(UnstableApi::class)
private class ClipEffect(val s: Session, val index: Int) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = object : BaseGlShaderProgram(false, 1) {
        private var first = C.TIME_UNSET

        override fun configure(inputWidth: Int, inputHeight: Int) = Size(s.w, s.h)

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            if (first == C.TIME_UNSET) first = presentationTimeUs
            val fb = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, fb, 0)
            val local = (presentationTimeUs - first) / 1000
            val over = s.pips(s.project.startOf(index) + local)
            s.renderer().render(s.project, index, local, Source(inputTexId, false, FrameRenderer.UPRIGHT), s.w, s.h, over) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]); GLES20.glViewport(0, 0, s.w, s.h)
            }
        }
    }
}

@OptIn(UnstableApi::class)
object Exporter {
    class Options(val short: Int = 1080, val fps: Int = 30)

    fun bitrate(w: Int, h: Int, fps: Int) = (w.toLong() * h * fps * 13 / 100).coerceIn(2_000_000, 60_000_000).toInt()
    fun estimateMb(p: Project, o: Options): Int { val (w, h) = p.outSize(o.short); return ((bitrate(w, h, o.fps) / 8.0 + 24_000) * p.durMs / 1000 / 1_000_000).roundToInt().coerceAtLeast(1) }

    private fun steady(speed: Float) = SpeedParameters(object : SpeedProvider {
        override fun getSpeed(timeUs: Long) = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
    }, true)

    /** Hàng âm thanh phụ: tiếng của video chồng hoặc các đoạn nhạc, chèn khoảng lặng vào chỗ trống. */
    private fun audioRow(list: List<Seg>): EditedMediaItemSequence? {
        if (list.none { it.uri != null && it.volume > 0f }) return null
        val b = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        for (s in list) {
            if (s.uri == null || s.volume == 0f) { b.addGap(s.durMs * 1000); continue }
            // Bộ chỉnh âm lượng chạy trước khi đổi tốc độ nên mốc nhỏ dần tính theo thời gian của file gốc
            val gain = Gain(s.volume, (s.fadeInMs * 1000 * s.speed).toLong(), if (s.fadeOutMs > 0) ((s.durMs - s.fadeOutMs) * 1000 * s.speed).toLong() else -1, (s.fadeOutMs * 1000 * s.speed).toLong())
            b.addItem(EditedMediaItem.Builder(MediaItem.Builder().setUri(s.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.inMs).setEndPositionMs(s.outMs).build()).build())
                .setRemoveVideo(true).setEffects(Effects(listOf(gain), emptyList())).apply { if (s.speed != 1f) setSpeed(steady(s.speed)) }.build())
        }
        return b.build()
    }

    private fun composition(ctx: Context, p: Project, o: Options, session: Session): Composition {
        val sound = p.clips.any { it.audio && it.volume > 0f }
        val items = p.clips.mapIndexed { i, c ->
            val media = MediaItem.Builder().setUri(c.uri)
            if (c.image) media.setImageDurationMs(c.durMs).setMimeType(if (c.uri.endsWith(".png")) MimeTypes.IMAGE_PNG else MimeTypes.IMAGE_JPEG)
            else media.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.inMs).setEndPositionMs(c.outMs).build())
            EditedMediaItem.Builder(media.build())
                .setRemoveAudio(c.image || !c.audio || c.volume == 0f)
                .setFrameRate(o.fps)
                .setEffects(Effects(if (c.volume == 1f) emptyList() else listOf(Gain(c.volume)), listOf(ClipEffect(session, i))))
                .apply {
                    if (c.speed != 1f && !c.image) setSpeed(steady(c.speed))
                }.build()
        }
        val types = if (sound) setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO) else setOf(C.TRACK_TYPE_VIDEO)
        val seqs = arrayListOf(EditedMediaItemSequence.Builder(types).addItems(items).build())
        for (l in 0..(p.pips.maxOfOrNull { it.lane } ?: -1)) audioRow(p.pipSegs(l))?.let { seqs += it }
        for (l in 0..(p.sounds.maxOfOrNull { it.lane } ?: -1)) audioRow(p.soundSegs(l))?.let { seqs += it }
        return Composition.Builder(seqs).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
    }

    /** Xuất ra file tạm rồi mới đưa vào Thư viện. Hủy giữa chừng thì không để lại file dở. */
    suspend fun export(ctx: Context, p: Project, o: Options, progress: (Float) -> Unit): Uri {
        val dir = File(ctx.cacheDir, "export").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val need = estimateMb(p, o) * 2_200_000L + 50_000_000
        if (dir.usableSpace < need) throw IOException("Máy còn ${dir.usableSpace / 1_000_000} MB trống, cần khoảng ${need / 1_000_000} MB")
        val out = File(dir, "out.mp4")
        try {
            withContext(Dispatchers.Main) { run(ctx, p, o, out, progress) }
            return withContext(Dispatchers.IO) { Media.publish(ctx, true, "Xuong_${Media.stamp()}.mp4", "video/mp4") { os -> out.inputStream().use { it.copyTo(os, 1 shl 18) } } }
        } finally { out.delete() }
    }

    suspend fun run(ctx: Context, p: Project, o: Options, out: File, progress: (Float) -> Unit) = suspendCancellableCoroutine { k ->
        val (w, h) = p.outSize(o.short)
        val session = Session(ctx, p, w, h)
        val main = Handler(Looper.getMainLooper())
        var poll: Runnable? = null
        val t = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setPortraitEncodingEnabled(true)
            // Máy yếu xuất 4K có thể mất hơn mức mặc định 25 giây giữa hai mẫu
            .setMaxDelayBetweenMuxerSamplesMs(180_000)
            .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate(w, h, o.fps)).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { poll?.let(main::removeCallbacks); session.close(); progress(1f); if (k.isActive) k.resume(exportResult) }
                override fun onError(composition: Composition, exportResult: ExportResult, e: ExportException) {
                    poll?.let(main::removeCallbacks); session.close(); if (k.isActive) k.resumeWithException(IOException("Lỗi ${e.errorCodeName}: ${e.cause?.message ?: e.message}", e))
                }
            }).build()
        t.start(composition(ctx, p, o, session), out.path)
        val holder = ProgressHolder()
        poll = object : Runnable {
            var best = 0f
            override fun run() {
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) { best = max(best, holder.progress / 100f); progress(min(best, .99f)) }
                main.postDelayed(this, 250)
            }
        }.also { main.post(it) }
        k.invokeOnCancellation { main.post { main.removeCallbacks(poll); t.cancel(); session.close() } }
    }
}
