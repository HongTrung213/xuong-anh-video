package vn.xuong.app.video

import kotlinx.serialization.Serializable
import vn.xuong.app.core.FxUse
import vn.xuong.app.core.Grade
import vn.xuong.app.core.TextSpec
import vn.xuong.app.photo.newId
import kotlin.math.PI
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
    val id: String = newId(),
) {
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
    val id: String = newId(),
)

@Serializable
data class Track(val uri: String, val name: String, val srcMs: Long, val inMs: Long = 0, val volume: Float = .6f, val fade: Boolean = true, val loop: Boolean = true)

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
data class Project(val aspect: Aspect = Aspect.ORIGINAL, val clips: List<Clip> = emptyList(), val overlays: List<Overlay> = emptyList(), val music: Track? = null) {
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

    fun update(id: String, f: (Clip) -> Clip) = copy(clips = clips.map { if (it.id == id) f(it) else it })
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

    companion object { const val MIN = 100L }
}
