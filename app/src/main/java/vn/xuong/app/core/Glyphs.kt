package vn.xuong.app.core

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Chuyển động của từng chữ cái. [lap] là số giây mỗi lượt lúc mới chọn. */
enum class Flow(val label: String, val lap: Float, val onPath: Boolean = false) {
    STILL("Đứng yên", 3f), RUN("Chạy dọc nét", 5f, true), ENTER("Chạy vào rồi dừng", 1.5f, true),
    TYPE("Hiện từng chữ", 1.5f), WAVE("Lượn sóng", 1.5f), HOP("Nảy từng chữ", 1.5f), FALL("Rơi từng chữ", 1.2f),
}

/** Đường gấp khúc x, y, x, y... Điểm cuối trùng điểm đầu nghĩa là nét khép kín. */
class Line(private val p: List<Float>) {
    private val n = p.size / 2
    private val at = FloatArray(n).also { a -> for (i in 1 until n) a[i] = a[i - 1] + hypot(p[i * 2] - p[i * 2 - 2], p[i * 2 + 1] - p[i * 2 - 1]) }
    val length = if (n == 0) 0f else at[n - 1]
    val closed = n > 3 && hypot(p[0] - p[n * 2 - 2], p[1] - p[n * 2 - 1]) < 1e-3f

    /** Điểm cách đầu nét [s0]. Ra ngoài hai đầu thì kéo dài theo hướng của đoạn cuối; nét khép kín thì đi tiếp vòng nữa. */
    fun point(s0: Float): Pair<Float, Float> {
        if (n < 2 || length <= 0f) return (p.getOrElse(0) { 0f }) to (p.getOrElse(1) { 0f })
        val s = if (closed) wrap(s0, length) else s0
        var i = at.asList().binarySearch(s).let { if (it < 0) -it - 2 else it }.coerceIn(0, n - 2)
        while (i > 0 && at[i + 1] == at[i]) i--
        val k = (s - at[i]) / max(1e-6f, at[i + 1] - at[i])
        return p[i * 2] + (p[i * 2 + 2] - p[i * 2]) * k to p[i * 2 + 1] + (p[i * 2 + 3] - p[i * 2 + 1]) * k
    }

    /** Hướng đi tại [s] theo độ, lấy trung bình trên khoảng [span] để chữ không giật ở chỗ gấp khúc. */
    fun angle(s: Float, span: Float): Float {
        val h = max(span / 2, length * .002f)
        val a = point(s - h); val b = point(s + h)
        return atan2(b.second - a.second, b.first - a.first) * 180 / PI.toFloat()
    }
}

/**
 * Quãng đường dùng để rải chữ. Ở khúc cua mà đầu chữ chụm vào nhau, quãng này ngắn hơn quãng thật nên các chữ tự giãn ra, không đè lên nhau.
 * [high] là độ cao của giữa thân chữ so với nét.
 */
private class Track(private val path: Line, high: Float) {
    private val u = FloatArray(N + 1)
    val length get() = u[N]
    init {
        val d = path.length / N
        for (i in 0 until N) {
            val s = d * (i + .5f)
            val turn = wrap(path.angle(s + .4f, .5f) - path.angle(s - .4f, .5f) + 180, 360f) - 180
            u[i + 1] = u[i] + d * (1 + high * turn * PI.toFloat() / 180 / .8f).coerceIn(.2f, 1f)
        }
    }

    /** Đổi vị trí [v] trên quãng rải chữ sang vị trí trên nét. */
    fun at(v: Float): Float {
        if (length <= 0f) return 0f
        if (!path.closed && v < 0) return v
        if (!path.closed && v > length) return path.length + v - length
        val w = wrap(v, length)
        val i = u.asList().binarySearch(w).let { if (it < 0) -it - 2 else it }.coerceIn(0, N - 1)
        return path.length * (i + (w - u[i]) / max(1e-6f, u[i + 1] - u[i])) / N
    }

    private companion object { const val N = 144 }
}

fun wrap(v: Float, m: Float): Float = v - floor(v / m) * m

/** Các chữ cái của một đoạn chữ sau khi đo, đơn vị là cỡ chữ. [x] là tâm chữ tính từ mép trái dòng. */
class Block(val text: List<String>, val x: FloatArray, val w: FloatArray, val line: IntArray, val widths: FloatArray, val ascent: Float, val lineH: Float) {
    val tw get() = max(widths.maxOrNull() ?: 0f, .3f)
    val h get() = lineH * widths.size
}

/**
 * Vị trí từng chữ cái quanh tâm của đoạn chữ. Mỗi chữ chiếm 5 số: x, y của chân chữ, góc xoay (độ), tỉ lệ, độ hiện.
 * [ms] null là trạng thái đứng yên, dùng cho ảnh.
 */
fun arrange(s: TextSpec, b: Block, ms: Long?): FloatArray {
    val n = b.text.size
    val out = FloatArray(n * 5)
    val flow = if (ms == null) Flow.STILL else s.flow
    val t = (ms ?: 0) / 1000f; val lap = max(.1f, s.lap)
    val path = s.path?.let { Line(it) }
    val total = b.widths.sum()
    // Chữ dài hơn nét sẽ co lại, nên độ cao thân chữ cũng tính theo cỡ đã co
    val track = path?.let { Track(it, s.lift + .6f * min(1f, it.length / max(.01f, total))) }
    val len = track?.length ?: 0f
    val run = flow == Flow.RUN && path != null
    val fit = if (path == null || run && !path.closed) 1f else min(1f, len / max(.01f, total))
    val gap = if (path == null || !s.even || n < 2 || run && !path.closed) 0f else max(0f, len - total * fit) / if (path.closed) n else n - 1
    val used = total * fit + gap * (n - 1)
    val rest = when { gap > 0f -> 0f; s.align == 0 -> 0f; s.align == 2 -> len - used; else -> (len - used) / 2 }
    val from = when {
        path == null -> 0f
        run -> if (path.closed) rest + t / lap * len else -used + wrap(t / lap, 1f) * (len + used)
        flow == Flow.ENTER -> { val e = 1 - (1 - (t / lap).coerceIn(0f, 1f)).pow(3); -used + (rest + used) * e }
        else -> rest
    }
    for (i in 0 until n) {
        var x: Float; var y: Float; var rot = 0f; var a = 1f
        if (path != null) {
            val at = track!!.at(from + b.x[i] * fit + gap * i)
            val (px, py) = path.point(at)
            rot = path.angle(at, b.w[i] * fit)
            val r = rot * PI.toFloat() / 180
            x = px + sin(r) * s.lift; y = py - cos(r) * s.lift
            if (!path.closed && (run || flow == Flow.ENTER)) a = min(at, path.length - at).let { (it / .5f + .1f).coerceIn(0f, 1f) }
        } else {
            val l = b.line[i]
            x = b.x[i] - b.tw / 2 + when (s.align) { 0 -> 0f; 2 -> b.tw - b.widths[l]; else -> (b.tw - b.widths[l]) / 2 }
            y = -b.h / 2 - b.ascent + b.lineH * l
        }
        var up = 0f
        when (flow) {
            Flow.TYPE -> a *= ((t - lap * i / n) / .08f).coerceIn(0f, 1f)
            Flow.WAVE -> up = .2f * sin(2 * PI.toFloat() * (t / lap - i * .09f))
            Flow.HOP -> { val p = wrap(t / lap - i * .07f, 1f); if (p < .35f) up = .45f * sin(PI.toFloat() * p / .35f) }
            Flow.FALL -> {
                val k = ((t - lap * i / n) / .5f).coerceIn(0f, 1f)
                up = 1.6f * (1 - k).pow(2) * abs(cos(k * PI.toFloat() * 1.5f)); a *= min(1f, k * 4)
            }
            else -> {}
        }
        if (up != 0f) { val r = rot * PI.toFloat() / 180; x += sin(r) * up * fit; y -= cos(r) * up * fit }
        out[i * 5] = x; out[i * 5 + 1] = y; out[i * 5 + 2] = rot; out[i * 5 + 3] = fit; out[i * 5 + 4] = a
    }
    return out
}

/** Quãng di chuyển của cả khối theo nét vẽ. [pts] tính từ điểm bắt đầu, đơn vị là cạnh ngắn của khung. */
@Serializable
data class Route(val pts: List<Float>, /** Số giây mỗi lượt; 0 là vừa hết thời gian hiện. */ val lap: Float = 0f, val turn: Boolean = false) {
    /** Độ lệch x, y và góc xoay sau [ms] kể từ lúc hiện, khi đoạn dài [total]. */
    fun at(ms: Long, total: Long): Triple<Float, Float, Float> {
        val l = Line(pts)
        val k = if (lap <= 0f) (ms / max(1f, total.toFloat())).coerceIn(0f, 1f) else wrap(ms / 1000f / lap, 1f)
        val (x, y) = l.point(k * l.length)
        return Triple(x, y, if (turn) l.angle(k * l.length, l.length * .03f) else 0f)
    }
}

/** Xử lý nét người dùng vừa vẽ. */
object Sketch {
    private const val POINTS = 73

    private fun even(p: List<Float>, n: Int): List<Float> { val l = Line(p); return (0 until n).flatMap { i -> (if (l.closed && i == n - 1) l.point(0f) else l.point(l.length * i / (n - 1))).toList() } }

    /** Làm mượt, khép vòng khi hai đầu gần nhau, chia đều. Trả về null nếu nét quá ngắn so với [least]. */
    fun clean(raw: List<Float>, least: Float): List<Float>? {
        if (raw.size < 4) return null
        val len = Line(raw).length
        if (len < least) return null
        val gap = hypot(raw[0] - raw[raw.size - 2], raw[1] - raw[raw.size - 1])
        val loop = gap < len * .1f
        val p = even(if (loop) raw + raw.take(2) else raw, 181).toFloatArray()
        val n = p.size / 2
        repeat(14) {
            val q = p.copyOf()
            for (i in 0 until n) {
                if (!loop && (i == 0 || i == n - 1)) continue
                val a = if (i == 0) n - 2 else i - 1; val b = if (i == n - 1) 1 else i + 1
                for (k in 0..1) p[i * 2 + k] = (q[a * 2 + k] + q[i * 2 + k] * 2 + q[b * 2 + k]) / 4
            }
        }
        if (loop) { p[n * 2 - 2] = p[0]; p[n * 2 - 1] = p[1] }
        return even(p.toList(), POINTS)
    }

    /** Dời nét về quanh gốc tọa độ. Trả về tâm cũ và nét đã dời, đã nhân [k]. */
    fun center(p: List<Float>, k: Float = 1f): Triple<Float, Float, List<Float>> {
        val xs = p.filterIndexed { i, _ -> i % 2 == 0 }; val ys = p.filterIndexed { i, _ -> i % 2 == 1 }
        val cx = (xs.min() + xs.max()) / 2; val cy = (ys.min() + ys.max()) / 2
        return Triple(cx, cy, p.mapIndexed { i, v -> (v - if (i % 2 == 0) cx else cy) * k })
    }

    fun reverse(p: List<Float>): List<Float> = p.chunked(2).reversed().flatten()

    val presets = listOf("Vòng cung", "Sóng", "Vòng tròn", "Chữ S", "Xoắn ốc")

    /** Nét mẫu rộng [w], đơn vị tùy người gọi. */
    fun preset(name: String, w: Float): List<Float> {
        val pi = PI.toFloat()
        fun make(f: (Float) -> Pair<Float, Float>) = (0..180).flatMap { f(it / 180f).toList() }
        val p = when (name) {
            "Vòng cung" -> make { val g = -pi / 2 - 1.05f + 2.1f * it; cos(g) * w * .576f to sin(g) * w * .576f }
            "Sóng" -> make { (it - .5f) * w to -sin(it * 4 * pi) * w * .09f }
            // Bắt đầu từ đáy để chữ canh giữa nằm trên đỉnh vòng
            "Vòng tròn" -> make { val g = pi / 2 + 2 * pi * it; cos(g) * w / 2 to sin(g) * w / 2 }
            "Chữ S" -> make { sin(it * 2 * pi) * w * .32f to (it - .5f) * w }
            else -> make { val g = pi / 2 + 4.5f * pi * it; val r = w / 2 * (.28f + .72f * it); cos(g) * r to sin(g) * r }
        }
        return center(even(p, POINTS)).third
    }
}
