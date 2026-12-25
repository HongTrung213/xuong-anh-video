package vn.xuong.app.ai

import vn.xuong.app.core.Adj
import vn.xuong.app.core.Grade
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Tự chỉnh màu. Mô hình chọn bảng màu hợp với ảnh, rồi tìm vị trí các thanh kéo cho ra kết quả gần nhất.
 * Nhờ vậy người dùng vẫn thấy và sửa được từng thanh, và video dùng lại đúng đường xử lý màu sẵn có.
 */
object Tone {
    private const val N = 33
    private val KNOBS = listOf(Adj.EXPOSURE, Adj.CONTRAST, Adj.HIGHLIGHT, Adj.SHADOW, Adj.TEMP, Adj.TINT, Adj.SATURATION, Adj.VIBRANCE)

    /** Trộn ba bảng màu theo trọng số của mô hình. Kết quả xếp theo [kênh][b][g][r]. */
    fun blend(raw: ByteBuffer, w: FloatArray): FloatArray {
        val f = raw.duplicate().order(raw.order()).apply { position(24) }.slice().order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val n = 3 * N * N * N
        return FloatArray(n) { i -> w[0] * f.get(i) + w[1] * f.get(n + i) + w[2] * f.get(2 * n + i) }
    }

    fun look(t: FloatArray, r: Float, g: Float, b: Float, out: FloatArray) {
        val x = r * (N - 1); val y = g * (N - 1); val z = b * (N - 1)
        val x0 = min(N - 2, x.toInt()); val y0 = min(N - 2, y.toInt()); val z0 = min(N - 2, z.toInt()); val fx = x - x0; val fy = y - y0; val fz = z - z0
        for (c in 0..2) {
            fun v(i: Int, j: Int, k: Int) = t[((c * N + z0 + k) * N + y0 + j) * N + x0 + i]
            fun row(j: Int, k: Int) = v(0, j, k) * (1 - fx) + v(1, j, k) * fx
            out[c] = ((row(0, 0) * (1 - fy) + row(1, 0) * fy) * (1 - fz) + (row(0, 1) * (1 - fy) + row(1, 1) * fy) * fz).coerceIn(0f, 1f)
        }
    }

    private fun lum(r: Float, g: Float, b: Float) = .299f * r + .587f * g + .114f * b
    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Cùng công thức với color.glsl, chỉ gồm các thanh trong [KNOBS]. */
    fun apply(k: FloatArray, r0: Float, g0: Float, b0: Float, out: FloatArray) {
        val e = 2f.pow(k[0] * 1.5f)
        var r = r0 * e * (1 + k[4] * .22f) * (1 + k[5] * .07f); var g = g0 * e * (1 - k[5] * .14f); var b = b0 * e * (1 - k[4] * .24f) * (1 + k[5] * .07f)
        var l = lum(r, g, b)
        val s = 1 + k[3] * 1.1f * (1 - smooth(0f, .55f, l)); val h = k[2] * .38f * smooth(.45f, 1f, l) * if (k[2] > 0) 1 - .5f * l else l
        val c = 1 + k[1] * if (k[1] > 0) .9f else .6f
        r = (r * s + h - .5f) * c + .5f; g = (g * s + h - .5f) * c + .5f; b = (b * s + h - .5f) * c + .5f
        l = lum(r, g, b)
        val sat = max(0f, 1 + k[6] + k[7] * (1 - (max(r, max(g, b)) - min(r, min(g, b))).coerceIn(0f, 1f)) * .9f)
        out[0] = (l + (r - l) * sat).coerceIn(0f, 1f); out[1] = (l + (g - l) * sat).coerceIn(0f, 1f); out[2] = (l + (b - l) * sat).coerceIn(0f, 1f)
    }

    /**
     * [rgb] là các điểm ảnh mẫu 0..1, [weight] ưu tiên vùng mặt. [table] là bảng màu đã trộn, dùng [amount] phần.
     * [face] là độ sáng trung bình của mặt sau khi chỉnh, null nếu không có mặt.
     */
    fun fit(rgb: FloatArray, weight: FloatArray, table: FloatArray, amount: Float = .75f): Map<Adj, Float> {
        val n = weight.size; val want = FloatArray(rgb.size); val o = FloatArray(3)
        for (i in 0 until n) { look(table, rgb[i * 3], rgb[i * 3 + 1], rgb[i * 3 + 2], o); for (c in 0..2) want[i * 3 + c] = rgb[i * 3 + c] + (o[c] - rgb[i * 3 + c]) * amount }
        // Mặt người quá tối hoặc quá gắt thì kéo về mức dễ nhìn
        var fl = 0f; var fw = 0f
        for (i in 0 until n) if (weight[i] > 1.5f) { fl += lum(want[i * 3], want[i * 3 + 1], want[i * 3 + 2]); fw++ }
        if (fw > 12) { val m = (fl / fw).coerceIn(.05f, .95f); val goal = m.coerceIn(.46f, .7f)
            if (goal != m) { val g = (kotlin.math.ln(goal) / kotlin.math.ln(m)).coerceIn(.6f, 1.5f); for (i in want.indices) want[i] = want[i].pow(g) } }
        fun cost(k: FloatArray): Float {
            var s = 0f; var t = 0f
            for (i in 0 until n) { apply(k, rgb[i * 3], rgb[i * 3 + 1], rgb[i * 3 + 2], o); var d = 0f; for (c in 0..2) { val e = o[c] - want[i * 3 + c]; d += e * e }; s += d * weight[i]; t += weight[i] }
            var p = 0f; for (v in k) p += v * v
            return s / t + p * .0012f
        }
        val k = FloatArray(KNOBS.size); var best = cost(k); var step = .3f
        while (step > .012f) {
            var moved = false
            for (j in k.indices) for (d in floatArrayOf(step, -step)) {
                val old = k[j]; k[j] = (old + d).coerceIn(-LIMIT[j], LIMIT[j])
                val c = cost(k); if (c < best - 1e-7f) { best = c; moved = true } else k[j] = old
            }
            if (!moved) step /= 2
        }
        return KNOBS.indices.mapNotNull { val v = Math.round(k[it] * 100) / 100f; if (kotlin.math.abs(v) < .02f) null else KNOBS[it] to v }.toMap()
    }
    private val LIMIT = floatArrayOf(.9f, .5f, .7f, .8f, .5f, .4f, .4f, .6f)

    /** Thay phần sáng tối và màu, giữ nguyên bộ lọc và các thanh khác của người dùng. */
    fun put(g: Grade, a: Map<Adj, Float>) = g.copy(adj = g.adj - KNOBS.toSet() + a)
}
