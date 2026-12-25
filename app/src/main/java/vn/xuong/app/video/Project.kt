package vn.xuong.app.video

import kotlinx.serialization.Serializable
import vn.xuong.app.core.FxUse
import vn.xuong.app.core.Grade
import vn.xuong.app.core.Route
import vn.xuong.app.core.TextSpec
import vn.xuong.app.photo.newId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Aspect(val label: String, val w: Int, val h: Int) {
    ORIGINAL("Gốc", 0, 0), TALL("9:16", 9, 16), WIDE("16:9", 16, 9), SQUARE("1:1", 1, 1), P45("4:5", 4, 5), P34("3:4", 3, 4), CINE("21:9", 21, 9)
}

enum class Fit(val label: String) { BLUR("Nền mờ"), BLACK("Nền đen"), WHITE("Nền trắng"), FILL("Lấp đầy") }

enum class Anim(val label: String) {
    NONE("Không"), FADE("Hiện dần"), POP("Bật nảy"), UP("Trượt lên"), LEFT("Trượt ngang"), ZOOM("Phóng to"), SPIN("Xoay vào"),
    SHAKE("Rung"), PULSE("Đập nhịp"), BLINK("Nhấp nháy"), SWING("Đung đưa"),
}

/** Máy quay giả: khung hình chậm rãi phóng hoặc lia trong suốt clip. */
enum class Move(val label: String) { NONE("Đứng yên"), IN("Phóng vào"), OUT("Lùi ra"), LEFT("Lia trái"), RIGHT("Lia phải"), UP("Lia lên"), DOWN("Lia xuống") }

/** Tách người khỏi nền trong video. */
enum class Cut(val label: String) { NONE("Giữ nền"), BLUR("Làm mờ nền"), REMOVE("Xóa nền người") }

@Serializable
data class Clip(
    val uri: String,
    val image: Boolean,
    val srcMs: Long,
    val w: Int,
    val h: Int,
    val audio: Boolean = false,
    val inMs: Long = 0,
    val outMs: Long = srcMs,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val grade: Grade = Grade(),
    val fx: List<FxUse> = emptyList(),
    val fit: Fit = Fit.BLUR,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val turns: Int = 0,
    val flip: Boolean = false,
    /** Chuyển cảnh lúc bắt đầu clip này, từ clip liền trước. */
    val trans: String? = null,
    val transMs: Long = 600,
    val move: Move = Move.NONE,
    /** Chỗ cần giữ trong khung khi lấp đầy, từng bộ ba: mili giây của file gốc, x, y theo tỉ lệ hình. */
    val focus: List<Float> = emptyList(),
    val cut: Cut = Cut.NONE,
    val id: String = newId(),
) {
    /** Tâm nhìn tại thời điểm [ms] của file gốc, null nếu không đặt. */
    fun focusAt(ms: Long): Pair<Float, Float>? {
        val n = focus.size / 3; if (n == 0) return null
        val t = ms.toFloat(); var i = 0; while (i < n - 1 && focus[(i + 1) * 3] <= t) i++
        val j = minOf(n - 1, i + 1); val a = focus[i * 3]; val b = focus[j * 3]; val k = if (b > a) ((t - a) / (b - a)).coerceIn(0f, 1f) else 0f
        return focus[i * 3 + 1] + (focus[j * 3 + 1] - focus[i * 3 + 1]) * k to focus[i * 3 + 2] + (focus[j * 3 + 2] - focus[i * 3 + 2]) * k
    }

    /**
     * Phóng và độ dời của khung sau [localMs]: phần người dùng đặt cộng với máy quay giả và tâm nhìn.
     * Độ dời tính theo bề rộng và chiều cao khung [ow] x [oh].
     */
    fun shot(localMs: Long, ow: Float, oh: Float): Triple<Float, Float, Float> {
        val p = (localMs / durMs.toFloat()).coerceIn(0f, 1f); var z = zoom; var x = 0f; var y = 0f
        when (move) {
            Move.NONE -> {}
            Move.IN -> z *= 1 + .16f * p
            Move.OUT -> z *= 1.16f - .16f * p
            Move.LEFT -> { z *= 1.14f; x = .07f * (1 - 2 * p) }
            Move.RIGHT -> { z *= 1.14f; x = -.07f * (1 - 2 * p) }
            Move.UP -> { z *= 1.14f; y = .07f * (1 - 2 * p) }
            Move.DOWN -> { z *= 1.14f; y = -.07f * (1 - 2 * p) }
        }
        val f = if (fit == Fit.FILL && turns == 0) focusAt(inMs + (localMs * speed).toLong()) else null
        if (move == Move.NONE && f == null) return Triple(z, panX, panY)
        val odd = turns % 2 == 1; val vw = (if (odd) h else w).toFloat(); val vh = (if (odd) w else h).toFloat()
        val k = (if (fit == Fit.FILL) max(ow / vw, oh / vh) else min(ow / vw, oh / vh)) * z
        if (f != null) { x += -(if (flip) .5f - f.first else f.first - .5f) * vw * k / ow; y += -(f.second - .5f) * vh * k / oh }
        // Không để lộ mép hình khi đang lấp đầy khung
        if (fit == Fit.FILL) { val mx = max(0f, (vw * k / ow - 1) / 2); val my = max(0f, (vh * k / oh - 1) / 2); x = x.coerceIn(-mx, mx); y = y.coerceIn(-my, my) }
        return Triple(z, x + panX, y + panY)
    }

    val durMs get() = max(1L, ((outMs - inMs) / speed).toLong())
}

@Serializable
data class Overlay(
    val spec: TextSpec? = null,
    val image: String? = null,
    /** Vị trí tâm theo tỉ lệ khung; cỡ theo tỉ lệ cạnh ngắn. */
    val cx: Float = .5f,
    val cy: Float = .5f,
    val size: Float = .1f,
    val rot: Float = 0f,
    val opacity: Float = 1f,
    val startMs: Long = 0,
    val endMs: Long = 3000,
    val anim: Anim = Anim.NONE,
    /** Nét mà cả khối di chuyển theo, bắt đầu từ vị trí đang đặt. */
    val route: Route? = null,
    val id: String = newId(),
)

@Serializable
data class Track(val uri: String, val name: String, val srcMs: Long, val inMs: Long = 0, val volume: Float = .6f, val fade: Boolean = true, val loop: Boolean = true)

/** Một đoạn nằm ở hàng phụ của dòng thời gian. Các đoạn cùng hàng không được đè nhau. */
interface Bar {
    val id: String
    val startMs: Long
    val lane: Int
    fun len(total: Long): Long
}

/** Video hoặc ảnh chồng lên video chính. Hàng số lớn hơn nằm trên. */
@Serializable
data class Pip(
    val clip: Clip,
    override val startMs: Long = 0,
    override val lane: Int = 0,
    val cx: Float = .5f,
    val cy: Float = .5f,
    /** Cạnh dài của hình so với cạnh ngắn của khung. */
    val size: Float = .7f,
    val rot: Float = 0f,
    val opacity: Float = 1f,
    /** Bo góc: 0 là vuông, 1 là tròn hẳn. */
    val round: Float = 0f,
    /** Màu phông cần xóa, null là giữ nguyên. */
    val key: Int? = null,
    val keyAmt: Float = .4f,
    val anim: Anim = Anim.NONE,
    val route: Route? = null,
) : Bar {
    override val id get() = clip.id
    override fun len(total: Long) = clip.durMs
    val endMs get() = startMs + clip.durMs

    /** Tỉ lệ hai cạnh sau khi quay, cạnh dài bằng 1. */
    val box: Pair<Float, Float> get() {
        val odd = clip.turns % 2 == 1
        val a = (if (odd) clip.h else clip.w).toFloat(); val b = (if (odd) clip.w else clip.h).toFloat(); val m = max(1f, max(a, b))
        return a / m to b / m
    }

    /** Đặt giữa khung: [cover] thì phủ kín, không thì vừa khít bên trong. */
    fun fill(w: Int, h: Int, cover: Boolean): Pip {
        val (a, b) = box; val s = min(w, h).toFloat()
        return copy(cx = .5f, cy = .5f, rot = 0f, size = if (cover) max(w / a, h / b) / s else min(w / a, h / b) / s)
    }
}

/** Một đoạn âm thanh. [loop] nghĩa là lặp lại cho tới hết video. */
@Serializable
data class Sound(
    val uri: String,
    val name: String,
    val srcMs: Long,
    val inMs: Long = 0,
    val outMs: Long = srcMs,
    override val startMs: Long = 0,
    override val lane: Int = 0,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val fade: Boolean = false,
    val loop: Boolean = false,
    override val id: String = newId(),
) : Bar {
    val onceMs get() = max(1L, ((outMs - inMs) / speed).toLong())
    override fun len(total: Long) = if (loop) max(200L, total - startMs) else onceMs
}

/** Đoạn phát liền nhau của một hàng. [uri] null là khoảng trống. */
data class Seg(
    val startMs: Long, val durMs: Long, val uri: String? = null, val inMs: Long = 0, val outMs: Long = 0,
    val speed: Float = 1f, val volume: Float = 1f, val fadeInMs: Long = 0, val fadeOutMs: Long = 0, val image: Boolean = false,
) {
    fun gainAt(ms: Long) = volume * fadeAt((ms - startMs) * 1000, fadeInMs * 1000, if (fadeOutMs > 0) (durMs - fadeOutMs) * 1000 else -1, fadeOutMs * 1000)
}

/**
 * Xếp lại các đoạn cho khỏi đè nhau và dồn bỏ hàng trống. Đoạn [moved] vừa sửa phải nhường các đoạn khác:
 * nó giữ thời điểm của mình và sang hàng gần nhất còn chỗ.
 */
fun <T : Bar> settle(list: List<T>, total: Long, max: Int, moved: String?, put: (T, Long, Int) -> T): List<T> {
    val done = ArrayList<T>()
    for (b in list.sortedBy { it.id == moved }) {
        val start = b.startMs.coerceIn(0, max(0, total - 200))
        val used = done.map { it.lane }.distinct()
        fun free(l: Int) = done.none { it.lane == l && start < it.startMs + it.len(total) && it.startMs < start + b.len(total) }
        val options = (used + if (used.size < max) listOf(b.lane, (used.maxOrNull() ?: -1) + 1) else emptyList()).distinct().sortedBy { abs(it - b.lane) }
        val l = options.firstOrNull(::free)
        done += if (l != null) put(b, start, l) else { val k = options.first(); put(b, done.filter { it.lane == k }.maxOf { it.startMs + it.len(total) }, k) }
    }
    val order = done.map { it.lane }.distinct().sorted()
    val by = done.associateBy { it.id }
    return list.map { o -> by.getValue(o.id).let { put(it, it.startMs, order.indexOf(it.lane)) } }
}

/** Độ lệch do di chuyển theo nét tại [now]: x, y theo cạnh ngắn của khung và góc xoay. */
fun Route?.shift(now: Long, start: Long, end: Long) = this?.at((now - start).coerceIn(0, max(1, end - start)), end - start) ?: Triple(0f, 0f, 0f)

/** Biến đổi của lớp phủ tại một thời điểm, theo hiệu ứng động. */
class AnimState(val alpha: Float = 1f, val scale: Float = 1f, val dx: Float = 0f, val dy: Float = 0f, val rot: Float = 0f)

fun animate(a: Anim, sinceMs: Long, leftMs: Long): AnimState {
    val t = sinceMs / 1000f
    val i = (sinceMs / 450f).coerceIn(0f, 1f)
    val o = (leftMs / 300f).coerceIn(0f, 1f)
    val e = 1 - (1 - i).pow(3)
    return when (a) {
        Anim.NONE -> AnimState()
        Anim.FADE -> AnimState(alpha = i * o)
        Anim.POP -> { val s = if (i >= 1f) 1f else 1 + 2.7f * (i - 1).pow(3) + 1.7f * (i - 1).pow(2); AnimState(alpha = min(1f, i * 3) * o, scale = max(.01f, s) * (.7f + .3f * o)) }
        Anim.UP -> AnimState(alpha = i * o, dy = (1 - e) * .15f)
        Anim.LEFT -> AnimState(alpha = min(1f, i * 2) * o, dx = (1 - e) * .5f)
        Anim.ZOOM -> AnimState(alpha = i * o, scale = 1f + (1 - e) * 1.5f)
        Anim.SPIN -> AnimState(alpha = i * o, scale = max(.01f, e), rot = (1 - e) * -200f)
        Anim.SHAKE -> AnimState(dx = .006f * sin(t * 47), dy = .006f * sin(t * 61 + 1), rot = 1.5f * sin(t * 39))
        Anim.PULSE -> AnimState(scale = 1f + .1f * (1 - (t * 2 % 1)).pow(3))
        Anim.BLINK -> AnimState(alpha = if (t * 2.5f % 1 < .6f) 1f else .12f)
        Anim.SWING -> AnimState(rot = 7f * sin(t * 2 * PI.toFloat() * .7f))
    }
}

@Serializable
data class Project(
    val aspect: Aspect = Aspect.ORIGINAL, val clips: List<Clip> = emptyList(), val overlays: List<Overlay> = emptyList(),
    /** Chỉ còn để đọc bản nháp của phiên bản 1.0. */
    val music: Track? = null,
    val pips: List<Pip> = emptyList(), val sounds: List<Sound> = emptyList()) {
    val durMs get() = clips.sumOf { it.durMs }

    fun startOf(i: Int): Long { var s = 0L; for (k in 0 until i) s += clips[k].durMs; return s }

    /** Clip tại thời điểm [ms]; đúng mối nối thì tính cho clip sau. */
    fun indexAt(ms: Long): Int {
        var s = 0L
        for (i in clips.indices) { s += clips[i].durMs; if (ms < s) return i }
        return clips.size - 1
    }

    /** Thời lượng chuyển cảnh thật, không dài hơn nửa clip ngắn hơn. */
    fun transMs(i: Int): Long {
        val c = clips.getOrNull(i) ?: return 0
        if (i == 0 || c.trans == null) return 0
        return min(c.transMs, min(c.durMs, clips[i - 1].durMs) / 2)
    }

    /** Kích thước khung với cạnh ngắn [short], luôn chẵn. */
    fun outSize(short: Int): Pair<Int, Int> {
        var a = aspect.w; var b = aspect.h
        if (aspect == Aspect.ORIGINAL) {
            val c = clips.firstOrNull()
            a = c?.w ?: 9; b = c?.h ?: 16
            if (c != null && c.turns % 2 == 1) { a = c.h; b = c.w }
        }
        val r = (a.toFloat() / b).coerceIn(.4f, 2.5f)
        fun even(v: Float) = max(2, (v / 2).roundToInt() * 2)
        return if (r >= 1) even(short * r) to even(short.toFloat()) else even(short.toFloat()) to even(short / r)
    }

    fun update(id: String, f: (Clip) -> Clip) = copy(clips = clips.map { if (it.id == id) f(it) else it }, pips = pips.map { if (it.id == id) it.copy(clip = f(it.clip)) else it })
    fun updatePip(id: String, f: (Pip) -> Pip) = copy(pips = pips.map { if (it.id == id) f(it) else it })
    fun updateSound(id: String, f: (Sound) -> Sound) = copy(sounds = sounds.map { if (it.id == id) f(it) else it })

    fun settled(moved: String? = null) = copy(
        pips = settle(pips, durMs, MAX_PIPS, moved) { b, s, l -> b.copy(startMs = s, lane = l) },
        sounds = settle(sounds, durMs, MAX_SOUNDS, moved) { b, s, l -> b.copy(startMs = s, lane = l) },
    )

    /** Đổi chỗ hai hàng liền nhau. */
    fun swapPips(lane: Int, by: Int): Project { val o = lane + by; return if (pips.none { it.lane == o }) this else copy(pips = pips.map { if (it.lane == lane) it.copy(lane = o) else if (it.lane == o) it.copy(lane = lane) else it }) }

    /** Bản nháp 1.0 chỉ có một bài nhạc nền: chuyển thành một đoạn âm thanh như mọi đoạn khác. */
    fun upgraded(): Project = music?.let { m ->
        copy(music = null, sounds = sounds + Sound(m.uri, m.name, m.srcMs, m.inMs, volume = m.volume, fade = m.fade, loop = m.loop)).settled()
    } ?: this

    private fun lay(list: List<Seg>): List<Seg> {
        val out = ArrayList<Seg>(); var at = 0L; val end = durMs
        for (s in list.sortedBy { it.startMs }) {
            if (s.startMs > at) out += Seg(at, s.startMs - at)
            if (s.durMs > 0) { out += s; at = s.startMs + s.durMs }
        }
        if (at < end) out += Seg(at, end - at)
        return out
    }

    /** Cắt bớt phần thò ra sau khi video chính kết thúc. */
    private fun cut(start: Long, dur: Long) = min(dur, durMs - start)

    fun pipSegs(lane: Int): List<Seg> = lay(pips.filter { it.lane == lane }.mapNotNull { p ->
        val c = p.clip; val d = cut(p.startMs, c.durMs)
        if (d < 1) null else Seg(p.startMs, d, c.uri, c.inMs, c.inMs + min(c.outMs - c.inMs, (d * c.speed).toLong()), c.speed, if (c.audio) c.volume else 0f, image = c.image)
    })

    fun soundSegs(lane: Int): List<Seg> = lay(sounds.filter { it.lane == lane }.flatMap { s ->
        val total = cut(s.startMs, s.len(durMs)); val once = s.onceMs
        val out = ArrayList<Seg>(); var at = 0L
        while (at < total && once >= 100) {
            val d = min(once, total - at)
            val fade = s.fade && total > 2400
            out += Seg(s.startMs + at, d, s.uri, s.inMs, s.inMs + min(s.outMs - s.inMs, (d * s.speed).toLong()), s.speed, s.volume,
                if (fade && at == 0L) min(1000, d) else 0, if (fade && at + d >= total) min(1200, d) else 0)
            at += d
        }
        out
    })
    fun updateOverlay(id: String, f: (Overlay) -> Overlay) = copy(overlays = overlays.map { if (it.id == id) f(it) else it })

    fun split(ms: Long): Project? {
        val i = indexAt(ms); if (i < 0) return null
        val c = clips[i]
        val local = ms - startOf(i)
        if (local < MIN || c.durMs - local < MIN) return null
        val cut = c.inMs + (local * c.speed).toLong()
        return copy(clips = clips.toMutableList().apply { set(i, c.copy(outMs = cut)); add(i + 1, c.copy(inMs = cut, trans = null, id = newId())) })
    }

    fun move(id: String, by: Int): Project {
        val i = clips.indexOfFirst { it.id == id }; val j = i + by
        if (i < 0 || j !in clips.indices) return this
        return copy(clips = clips.toMutableList().apply { add(j, removeAt(i)) })
    }

    companion object { const val MIN = 100L; const val MAX_PIPS = 4; const val MAX_SOUNDS = 6 }
}
