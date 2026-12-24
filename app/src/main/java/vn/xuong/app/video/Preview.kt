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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import vn.xuong.app.gl.Egl
import vn.xuong.app.gl.newTexture
import vn.xuong.app.gl.deleteTexture
import vn.xuong.app.gl.uploadTexture
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phát thử video đang dựng. Mỗi hàng là một [Deck]; ExoPlayer giải mã và phát tiếng, [FrameRenderer] vẽ hình ở luồng riêng.
 */
@OptIn(UnstableApi::class)
class Preview(private val ctx: Context, private val onError: (String) -> Unit) {
    var positionMs by mutableLongStateOf(0L); private set
    var playing by mutableStateOf(false); private set

    private val main = Handler(Looper.getMainLooper())
    private val lead = Deck(ctx, true) { muted }
    private val player = lead.player
    /** Mỗi hàng video chồng và mỗi hàng âm thanh có một trình phát riêng, chạy theo hàng chính. */
    private val films = ArrayList<Deck>()
    private val tapes = ArrayList<Deck>()
    private val decks get() = films + tapes
    private var project = Project()
    private val gl = GlSide()
    private var wantSeek: Long? = null
    private var lastSeekAt = 0L
    private var released = false
    var muted = false
        set(v) { field = v; lead.volume(positionMs); decks.forEach { it.volume(positionMs) } }
    /** Trình phát báo đang chạy sớm hơn lúc tiếng thật sự ra loa, nên hàng phụ đợi vị trí nhích khỏi mốc này. */
    private var playedFrom = 0L

    init {
        gl.start(); surface(0, player)
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) = lead.volume(positionMs)
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && playing) { pause(); positionMs = project.durMs; } }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying && playing && !player.playWhenReady) pause() }
            override fun onPlayerError(e: PlaybackException) {
                Log.e("Xuong", "preview", e)
                if (lead.retry(main) { !released }) return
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

    private fun surface(k: Int, p: ExoPlayer) = gl.open(k) { s -> main.post { if (!released) p.setVideoSurface(s) } }

    private fun step() {
        if (lead.ready) {
            positionMs = lead.now() ?: positionMs
            lead.volume(positionMs)
        }
        if (player.isPlaying && positionMs > playedFrom && positionMs < project.durMs) decks.forEach { it.follow(positionMs) } else decks.forEach { it.hold() }
        gl.show(project, positionMs, false)
    }

    private fun resize(list: ArrayList<Deck>, n: Int, sight: Boolean, open: (Int, Deck) -> Unit) {
        while (list.size > n) list.removeAt(list.size - 1).player.release()
        while (list.size < n) {
            val d = Deck(ctx, sight = sight) { muted }
            d.player.addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    Log.e("Xuong", "deck", e)
                    if (d.retry(main) { !released && d in decks }) return
                    onError("Không phát được một đoạn ở hàng phụ: ${e.errorCodeName}. File gốc có thể đã bị xóa, hoặc máy không giải mã nổi từng này video cùng lúc.")
                }
            })
            list += d; open(list.size, d)
        }
    }

    fun setProject(p: Project) {
        project = p
        resize(films, p.pips.maxOfOrNull { it.lane + 1 } ?: 0, true) { k, d -> surface(k, d.player) }
        resize(tapes, p.sounds.maxOfOrNull { it.lane + 1 } ?: 0, false) { _, _ -> }
        var at = 0L
        var moved = lead.set(p.clips.map { c -> Seg(at, c.durMs, c.uri, c.inMs, c.outMs, c.speed, if (c.audio) c.volume else 0f, image = c.image).also { at += c.durMs } })
        // Hàng chỉ có ảnh thì không cần trình phát
        films.forEachIndexed { i, d -> if (d.set(p.pipSegs(i).takeIf { r -> r.any { it.uri != null && !it.image } }.orEmpty())) moved = true }
        tapes.forEachIndexed { i, d -> if (d.set(p.soundSegs(i))) moved = true }
        if (moved) { if (playing) pause(); seek(positionMs) }
        lead.volume(positionMs); decks.forEach { it.volume(positionMs) }
        gl.show(p, positionMs, true)
    }

    fun play() {
        if (project.clips.isEmpty()) return
        if (positionMs >= project.durMs - 60) seek(0)
        flushSeek()
        playing = true; playedFrom = positionMs
        player.play()
    }

    fun pause() { playing = false; player.pause(); decks.forEach { it.player.pause() } }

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
        lead.seek(ms); decks.forEach { it.seek(ms) }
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
        player.release(); decks.forEach { it.player.release() }; gl.stop()
    }

    private inner class GlSide {
        private val thread = HandlerThread("xuong-preview").apply { start() }
        private val h = Handler(thread.looper)
        private lateinit var egl: Egl
        private lateinit var frame: FrameRenderer
        /** Đầu vào số 0 là hàng chính, các số sau là hàng video chồng. */
        private inner class Input {
            val tex = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            val st = SurfaceTexture(tex)
            val matrix = FloatArray(16)
            var hasFrame = false
            val surface = Surface(st)
            init { st.setOnFrameAvailableListener({ s -> if (alive) { s.updateTexImage(); s.getTransformMatrix(matrix); hasFrame = true; request() } }, h) }
        }
        private val inputs = HashMap<Int, Input>()
        private var window: EGLSurface? = null
        private var surface: Surface? = null
        /** Khung xem vừa đổi cỡ: phải mở lại cửa sổ vẽ, nếu không khung đầu tiên vẫn vẽ lên vùng nhớ cỡ cũ. */
        private var stale = false
        private var vw = 1; private var vh = 1
        private var pr = Project(); private var ms = 0L
        private val images = LinkedHashMap<String, Int>()
        private val queued = AtomicBoolean(false)
        private var alive = false

        fun start() = h.post {
            try {
                egl = Egl(); frame = FrameRenderer(ctx)
                alive = true
            } catch (e: Throwable) { Log.e("Xuong", "gl", e); main.post { onError("Máy không khởi tạo được đồ họa: ${e.message}") } }
        }

        fun open(k: Int, ready: (Surface) -> Unit) = h.post { if (alive) ready(inputs.getOrPut(k) { Input() }.also { it.hasFrame = false }.surface) }

        fun show(p: Project, t: Long, force: Boolean) { h.post { pr = p; ms = t.coerceIn(0, (p.durMs - 1).coerceAtLeast(0)); if (force || p.clips.getOrNull(p.indexAt(t))?.let { it.image || it.fx.isNotEmpty() || p.overlays.isNotEmpty() || p.pips.isNotEmpty() } == true) request() } }
        private fun request() { if (queued.compareAndSet(false, true)) h.post { queued.set(false); draw() } }

        fun attach(s: Surface, w: Int, hh: Int) = h.post { if (!alive) return@post; surface = s; vw = w; vh = hh; window = egl.window(s); request() }
        fun resize(w: Int, hh: Int) = h.post { vw = w; vh = hh; stale = true }
        fun detach() {
            val done = java.util.concurrent.CountDownLatch(1)
            h.post { window?.let { egl.destroy(it) }; window = null; surface?.release(); surface = null; done.countDown() }
            done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        }

        private fun draw() {
            if (stale) { stale = false; window?.let { egl.destroy(it) }; window = surface?.let { egl.window(it) } }
            val win = window ?: return
            if (!egl.makeCurrent(win)) return
            val p = pr
            val i = p.indexAt(ms)
            try {
                val c = p.clips.getOrNull(i)
                val src = when {
                    c == null -> null
                    c.image -> image(c.uri)?.let { Source(it, false, FrameRenderer.FLIPPED) }
                    else -> inputs[0]?.takeIf { it.hasFrame }?.let { Source(it.tex, true, it.matrix) }
                }
                if (src == null) { if (c == null) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); egl.swap(win) }; return }
                val (w, hh) = p.outSize(640)
                val out = target(w, hh)
                val over = p.pips.filter { ms >= it.startMs && ms < it.endMs }.mapNotNull { q ->
                    (if (q.clip.image) image(q.clip.uri)?.let { Source(it, false, FrameRenderer.FLIPPED) } else inputs[q.lane + 1]?.takeIf { it.hasFrame }?.let { Source(it.tex, true, it.matrix) })?.let { q to it }
                }
                frame.render(p, i, ms - p.startOf(i), src, w, hh, over) { out.bind() }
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
            if (images.size >= 8) { val k = images.keys.first(); deleteTexture(images.remove(k)!!) }
            uploadTexture(b).also { images[uri] = it }
        }

        fun stop() { h.post { if (alive) { alive = false; frame.release(); inputs.values.forEach { it.surface.release(); it.st.release() }; window?.let { egl.destroy(it) }; egl.release() }; thread.quitSafely() } }
    }
}
