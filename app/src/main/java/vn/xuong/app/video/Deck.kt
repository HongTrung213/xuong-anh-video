package vn.xuong.app.video

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.SilenceMediaSource

/** Trình phát của một hàng. Ảnh và khoảng trống được thay bằng đoạn im lặng nên cả hàng là một danh sách liền mạch. */
@OptIn(UnstableApi::class)
class Deck(private val ctx: Context, main: Boolean = false, private val sight: Boolean = true, private val muted: () -> Boolean = { false }) {
    val player: ExoPlayer = ExoPlayer.Builder(ctx).setSeekParameters(SeekParameters.EXACT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), main)
        .setHandleAudioBecomingNoisy(main).build()
    var segs = emptyList<Seg>(); private set
    private var structure: Any? = null
    private var fixedAt = 0L
    private var wait = 2000L
    private var fails = 0
    private var failedAt = 0L
    val seg get() = segs.getOrNull(player.currentMediaItemIndex)
    val ready get() = player.playbackState == Player.STATE_READY

    init { player.addListener(object : Player.Listener { override fun onMediaItemTransition(item: MediaItem?, reason: Int) = tune() }) }

    private fun tune() { val s = seg ?: return; if (player.playbackParameters.speed != s.speed) player.playbackParameters = PlaybackParameters(s.speed) }

    /** Không giải mã thứ không dùng tới: tiếng của hàng đã tắt tiếng, hình của hàng âm thanh. */
    private fun quiet(mute: Boolean) {
        val p = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, mute).setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !sight).build()
        if (p != player.trackSelectionParameters) player.trackSelectionParameters = p
    }

    /** Trả về true nếu phải nạp lại danh sách phát, khi đó cần tua về chỗ cũ. */
    fun set(list: List<Seg>): Boolean {
        val key = list.map { listOf(it.uri, it.startMs, it.durMs, it.inMs, it.outMs, it.speed) }
        segs = list
        quiet(list.any { it.uri != null && !it.image } && list.all { it.uri == null || it.image || it.volume == 0f })
        if (key == structure) { tune(); return false }
        structure = key
        val f = DefaultMediaSourceFactory(ctx)
        if (list.isEmpty()) { player.clearMediaItems(); return false }
        player.setMediaSources(list.map { s ->
            if (s.uri == null || s.image) SilenceMediaSource.Factory().setDurationUs((s.durMs * s.speed * 1000).toLong()).createMediaSource()
            else f.createMediaSource(MediaItem.Builder().setUri(s.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.inMs).setEndPositionMs(s.outMs).build()).build())
        })
        player.prepare()
        return true
    }

    /** Bộ giải mã đôi khi chỉ bận tạm thời, nhất là lúc nhiều hàng cùng mở. Trả về false khi đã thử lại đủ số lần. */
    fun retry(h: Handler, alive: () -> Boolean): Boolean {
        val t = System.currentTimeMillis()
        if (t - failedAt > 60_000) fails = 0
        failedAt = t
        if (++fails > 3) return false
        h.postDelayed({ if (alive()) player.prepare() }, 700L * fails)
        return true
    }

    fun seek(ms: Long) {
        val i = segs.indexOfLast { it.startMs <= ms }
        if (i < 0) return
        val s = segs[i]
        player.seekTo(i, ((ms - s.startMs) * s.speed).toLong().coerceIn(0, maxOf(0, (s.durMs * s.speed).toLong() - 40)))
        tune()
    }

    fun now(): Long? = seg?.let { it.startMs + (player.currentPosition / it.speed).toLong().coerceIn(0, it.durMs - 1) }
    fun volume(ms: Long) { player.volume = if (muted()) 0f else (seg?.gainAt(ms) ?: 0f).coerceIn(0f, 1f) }

    /** Hàng phụ chỉ chạy khi hàng chính đang chạy thật: hàng chính còn nạp mà hàng phụ chạy trước là lệch tiếng. */
    fun hold() { if (player.playWhenReady) player.pause(); wait = 2000; fixedAt = 0 }

    /**
     * Giữ hàng phụ khớp với hàng chính. Vượt trước thì dừng lại chờ, rẻ hơn tua. Tụt lại thì tua tới, và giãn dần
     * các lần tua nếu máy không theo kịp, vì mỗi lần tua lại làm nó chậm thêm.
     */
    fun follow(ms: Long) {
        volume(ms)
        if (segs.isEmpty() || !ready) return
        val t = System.currentTimeMillis()
        when (chase((now() ?: return) - ms, player.playWhenReady, t - fixedAt >= wait)) {
            Chase.WAIT -> player.pause()
            Chase.JUMP -> { wait = if (fixedAt == 0L) 2000 else minOf(wait * 2, 16_000); fixedAt = t; seek(ms + 40); player.play() }
            Chase.RUN -> { if (t - fixedAt > 5000) wait = 2000; if (!player.playWhenReady) player.play() }
        }
    }
}

enum class Chase { RUN, WAIT, JUMP }

/** Hàng phụ lệch [off] mili giây so với hàng chính (dương là vượt trước) thì nên làm gì. Dưới 120 ms tai mắt khó nhận ra. */
fun chase(off: Long, running: Boolean, mayJump: Boolean): Chase = when {
    off in (if (running) 120L else 20L)..3000 -> Chase.WAIT
    (off < -120 || off > 3000) && mayJump -> Chase.JUMP
    else -> Chase.RUN
}
