package vn.xuong.app.video

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.net.Uri
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import vn.xuong.app.gl.Egl
import vn.xuong.app.gl.newTexture
import vn.xuong.app.gl.deleteTexture
import vn.xuong.app.gl.uploadTexture
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phát thử video đang dựng. ExoPlayer giải mã và phát tiếng, [FrameRenderer] vẽ hình ở luồng riêng.
 * Ảnh tĩnh được thay bằng một đoạn im lặng cùng độ dài nên cả dự án là một danh sách phát liền mạch.
 */
@OptIn(UnstableApi::class)
class Preview(private val ctx: Context, private val onError: (String) -> Unit) {
    var positionMs by mutableLongStateOf(0L); private set
    var playing by mutableStateOf(false); private set

    private val main = Handler(Looper.getMainLooper())
    private val player = ExoPlayer.Builder(ctx).setSeekParameters(SeekParameters.EXACT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true).build()
    private val music = ExoPlayer.Builder(ctx).build()
    private var project = Project()
    private var structure: Any? = null
    private var musicKey: Any? = null
    private val gl = GlSide()
    private var wantSeek: Long? = null
    private var lastSeekAt = 0L
    private var released = false

    init {
        gl.start { s -> main.post { if (!released) player.setVideoSurface(s) } }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) = applyClip()
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && playing) { pause(); positionMs = project.durMs; } }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying && playing && !player.playWhenReady) pause() }
            override fun onPlayerError(e: PlaybackException) {
                Log.e("Xuong", "preview", e)
                pause()
                val c = project.clips.getOrNull(player.currentMediaItemIndex)
                onError("Không phát được ${if (c != null) "clip ${project.clips.indexOf(c) + 1}" else "video"}: ${e.errorCodeName}. File gốc có thể đã bị xóa hoặc máy không hỗ trợ định dạng này.")
            }
        })
        val tick = object : Runnable {
            override fun run() { if (released) return; if (playing) step(); main.postDelayed(this, 33) }
        }
        main.post(tick)
    }

    private fun step() {
        if (player.playbackState == Player.STATE_READY) positionMs = now()
        project.music?.let { music.volume = musicGain(it, positionMs) }
        gl.show(project, positionMs, false)
    }

    private fun now(): Long {
        val i = player.currentMediaItemIndex
        val c = project.clips.getOrNull(i) ?: return positionMs
        return project.startOf(i) + (player.currentPosition / c.speed).toLong().coerceIn(0, c.durMs - 1)
    }

    private fun applyClip() {
        val c = project.clips.getOrNull(player.currentMediaItemIndex) ?: return
        if (player.playbackParameters.speed != c.speed) player.playbackParameters = PlaybackParameters(c.speed)
        player.volume = c.volume.coerceIn(0f, 1f)
    }

    fun setProject(p: Project) {
        val key = p.clips.map { listOf(it.id, it.uri, it.inMs, it.outMs, it.speed) }
        project = p
        if (key != structure) {
            structure = key
            val keep = playing
            if (keep) pause()
            val f = DefaultMediaSourceFactory(ctx)
            val list: List<MediaSource> = p.clips.map { c ->
                if (c.image) SilenceMediaSource.Factory().setDurationUs(c.durMs * 1000).createMediaSource()
                else f.createMediaSource(MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.inMs).setEndPositionMs(c.outMs).build()).build())
            }
            if (list.isEmpty()) player.clearMediaItems() else { player.setMediaSources(list); player.prepare(); seek(positionMs.coerceIn(0, p.durMs)) }
        }
        val m = p.music
        val mk = m?.let { listOf(it.uri, it.inMs, it.loop) }
        if (mk != musicKey) {
            musicKey = mk
            if (m == null) music.clearMediaItems() else {
                music.setMediaItem(MediaItem.Builder().setUri(m.uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(m.inMs).build()).build())
                music.repeatMode = if (m.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                music.prepare()
            }
        }
        applyClip()
        gl.show(p, positionMs, true)
    }

    private fun musicGain(m: Track, ms: Long): Float {
        if (!m.fade) return m.volume
        val end = project.durMs - ms
        return m.volume * minOf(1f, ms / 1000f, end / 1200f).coerceAtLeast(0f)
    }

    fun play() {
        if (project.clips.isEmpty()) return
        if (positionMs >= project.durMs - 60) seek(0)
        flushSeek()
        applyClip()
        playing = true
        player.play()
        project.music?.let { m ->
            val len = m.srcMs - m.inMs
            if (len > 0 && (m.loop || positionMs < len)) { music.seekTo(positionMs % len); music.volume = musicGain(m, positionMs); music.play() }
        }
    }

    fun pause() { playing = false; player.pause(); music.pause() }

    /** Kéo nhanh thì gộp các lần tua, chỉ giữ vị trí mới nhất. */
    fun seek(ms: Long) {
        if (playing) pause()
        positionMs = ms.coerceIn(0, project.durMs)
        val t = System.currentTimeMillis()
        val first = wantSeek == null
        wantSeek = positionMs
        if (t - lastSeekAt > 90) flushSeek() else if (first) main.postDelayed({ flushSeek() }, 90)
        gl.show(project, positionMs, true)
    }

    private fun flushSeek() {
        val ms = wantSeek ?: return
        wantSeek = null
        if (released || project.clips.isEmpty()) return
        lastSeekAt = System.currentTimeMillis()
        val i = project.indexAt(ms)
        val c = project.clips[i]
        player.seekTo(i, ((ms - project.startOf(i)) * c.speed).toLong().coerceIn(0, maxOf(0, c.outMs - c.inMs - 40)))
    }

    val listener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { gl.attach(Surface(s), w, h); gl.show(project, positionMs, true) }
        override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { gl.resize(w, h); gl.show(project, positionMs, true) }
        override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { gl.detach(); return true }
        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
    }

    fun release() {
        if (released) return
        released = true
        player.release(); music.release(); gl.stop()
    }

    private inner class GlSide {
        private val thread = HandlerThread("xuong-preview").apply { start() }
        private val h = Handler(thread.looper)
        private lateinit var egl: Egl
        private lateinit var frame: FrameRenderer
        private lateinit var st: SurfaceTexture
        private var decoder: Surface? = null
        private var oes = 0
        private val matrix = FloatArray(16)
        private var hasFrame = false
        private var window: EGLSurface? = null
        private var surface: Surface? = null
        private var vw = 1; private var vh = 1
        private var pr = Project(); private var ms = 0L
        private val images = LinkedHashMap<String, Int>()
        private val queued = AtomicBoolean(false)
        private var alive = false

        fun start(ready: (Surface) -> Unit) = h.post {
            try {
                egl = Egl(); frame = FrameRenderer(ctx)
                oes = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
                st = SurfaceTexture(oes)
                st.setOnFrameAvailableListener({ s -> s.updateTexImage(); s.getTransformMatrix(matrix); hasFrame = true; request() }, h)
                decoder = Surface(st).also(ready)
                alive = true
            } catch (e: Throwable) { Log.e("Xuong", "gl", e); main.post { onError("Máy không khởi tạo được đồ họa: ${e.message}") } }
        }

        fun show(p: Project, t: Long, force: Boolean) { h.post { pr = p; ms = t; if (force || p.clips.getOrNull(p.indexAt(t))?.let { it.image || it.fx.isNotEmpty() || p.overlays.isNotEmpty() } == true) request() } }
        private fun request() { if (queued.compareAndSet(false, true)) h.post { queued.set(false); draw() } }

        fun attach(s: Surface, w: Int, hh: Int) = h.post { if (!alive) return@post; surface = s; vw = w; vh = hh; window = egl.window(s); request() }
        fun resize(w: Int, hh: Int) = h.post { vw = w; vh = hh }
        fun detach() {
            val done = java.util.concurrent.CountDownLatch(1)
            h.post { window?.let { egl.destroy(it) }; window = null; surface?.release(); surface = null; done.countDown() }
            done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        }

        private fun draw() {
            val win = window ?: return
            if (!egl.makeCurrent(win)) return
            val p = pr
            val i = p.indexAt(ms)
            try {
                val c = p.clips.getOrNull(i)
                val src = when {
                    c == null -> null
                    c.image -> image(c.uri)?.let { Source(it, false, FrameRenderer.FLIPPED) }
                    hasFrame -> Source(oes, true, matrix)
                    else -> null
                }
                if (src == null) { if (c == null) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); egl.swap(win) }; return }
                val (w, hh) = p.outSize(640)
                val out = target(w, hh)
                frame.render(p, i, ms - p.startOf(i), src, w, hh) { out.bind() }
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glViewport(0, 0, vw, vh)
                blit.use(); blit.tex("uTex", 0, out.tex); blit.draw()
                egl.swap(win)
            } catch (e: Throwable) { Log.e("Xuong", "draw", e); main.post { onError("Lỗi vẽ khung hình: ${e.message}") } }
        }

        private val blit by lazy { vn.xuong.app.gl.Program(vn.xuong.app.gl.PLAIN_VS, "precision highp float; varying vec2 vUv; uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, vUv); }") }
        private var fbo: vn.xuong.app.gl.Fbo? = null
        private fun target(w: Int, hh: Int) = fbo?.takeIf { it.w == w && it.h == hh } ?: run { fbo?.release(); vn.xuong.app.gl.Fbo(w, hh).also { fbo = it } }

        private fun image(uri: String): Int? = images[uri] ?: run {
            val b = BitmapFactory.decodeFile(Uri.parse(uri).path, BitmapFactory.Options().apply { inSampleSize = 2 }) ?: return null
            if (images.size >= 4) { val k = images.keys.first(); deleteTexture(images.remove(k)!!) }
            uploadTexture(b).also { images[uri] = it }
        }

        fun stop() { h.post { if (alive) { alive = false; frame.release(); decoder?.release(); st.release(); window?.let { egl.destroy(it) }; egl.release() }; thread.quitSafely() } }
    }
}
