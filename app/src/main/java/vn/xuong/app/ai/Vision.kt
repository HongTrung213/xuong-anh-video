package vn.xuong.app.ai

import ai.onnxruntime.OnnxTensor
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import vn.xuong.app.core.Adj
import vn.xuong.app.photo.Keep
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val soft = Paint(Paint.FILTER_BITMAP_FLAG)

/** Thu nhỏ từng nửa một để không bị răng cưa khi co mạnh, rồi đặt lên nền trắng nếu ảnh có chỗ trong suốt. */
fun Bitmap.shrink(w: Int, h: Int): Bitmap {
    var b = this
    while (b.width >= w * 2 && b.height >= h * 2) b = Bitmap.createScaledBitmap(b, max(w, b.width / 2), max(h, b.height / 2), true)
    val o = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(o).apply { drawColor(Color.WHITE); drawBitmap(b, null, Rect(0, 0, w, h), soft) }
    return o
}

fun Bitmap.fitIn(side: Int): Bitmap { val k = min(1f, side / max(width, height).toFloat()); return shrink(max(1, (width * k).roundToInt()), max(1, (height * k).roundToInt())) }
fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
fun gray(px: IntArray, w: Int, h: Int) = Plane(w, h, FloatArray(px.size) { val c = px[it]; ((c shr 16 and 255) * .299f + (c shr 8 and 255) * .587f + (c and 255) * .114f) / 255 })
private fun Plane.toAlpha() = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.setPixels(IntArray(w * h) { (v[it] * 255).toInt() shl 24 }, 0, w, 0, 0, w, h) }

/** Các việc nhìn ảnh. Chạy ở luồng nền. */
object Vision {
    private fun chw(px: IntArray, f: (Int, Float) -> Float): FloatArray {
        val n = px.size; val o = FloatArray(n * 3)
        for (i in 0 until n) { val c = px[i]; o[i] = f(0, (c shr 16 and 255).toFloat()); o[n + i] = f(1, (c shr 8 and 255).toFloat()); o[2 * n + i] = f(2, (c and 255).toFloat()) }
        return o
    }

    private const val FACE = 640
    fun faces(ai: Brain, b: Bitmap): List<Face> {
        val k = FACE / max(b.width, b.height).toFloat(); val w = max(1, (b.width * k).roundToInt()); val h = max(1, (b.height * k).roundToInt())
        val small = b.shrink(w, h).pixels(); val n = FACE * FACE; val x = FloatArray(n * 3)
        for (j in 0 until h) for (i in 0 until w) { val c = small[j * w + i]; val o = j * FACE + i; x[o] = (c and 255).toFloat(); x[n + o] = (c shr 8 and 255).toFloat(); x[2 * n + o] = (c shr 16 and 255).toFloat() }
        ai.run(Model.FACE, mapOf("input" to ai.floats(x, 1, 3, FACE.toLong(), FACE.toLong()))).use { r ->
            fun all(p: String) = listOf(8, 16, 32).map { r.get("${p}_$it").get().floatArray() }
            return Faces.decode(all("cls"), all("obj"), all("bbox"), all("kps"), FACE, w.toFloat(), h.toFloat())
        }
    }

    /** Mặt nạ người 256 x 256 từ điểm ảnh ARGB cùng cỡ. */
    fun person(ai: Brain, px: IntArray): Plane = ai.run(Model.PERSON, mapOf("pixel_values" to ai.floats(chw(px) { _, v -> v / 255 }, 1, 3, 256, 256))).use { Plane(256, 256, it.get(0).floatArray()) }

    private fun subject(ai: Brain, b: Bitmap): Plane {
        val px = b.shrink(320, 320).pixels(); var top = 1f
        for (c in px) top = max(top, max(c shr 16 and 255, max(c shr 8 and 255, c and 255)).toFloat())
        val mean = floatArrayOf(.485f, .456f, .406f); val dev = floatArrayOf(.229f, .224f, .225f)
        ai.run(Model.SUBJECT, mapOf("input.1" to ai.floats(chw(px) { c, v -> (v / top - mean[c]) / dev[c] }, 1, 3, 320, 320))).use { r ->
            val v = r.get(0).floatArray(); val lo = v.min(); val hi = max(v.max(), lo + 1e-3f)
            return Plane(320, 320, FloatArray(v.size) { (v[it] - lo) / (hi - lo) })
        }
    }

    /** Tìm phần cần giữ: người, hoặc vật nổi bật nhất. Trả về ảnh alpha đã ép sát viền, null nếu không thấy gì. */
    fun cutout(ctx: Context, b: Bitmap, person: Boolean): Bitmap? = Brain.use(ctx) { ai ->
        val g = b.fitIn(1024); val px = g.pixels()
        val m = if (person) person(ai, b.shrink(256, 256).pixels()) else subject(ai, b)
        val sum = m.v.count { it > .5f } / m.v.size.toFloat()
        if (sum < .008f || sum > .995f) return@use null
        val sharp = Plane(m.w, m.h, FloatArray(m.v.size) { ((m.v[it] - .3f) / .4f).coerceIn(0f, 1f) })
        Plane.refine(gray(px, g.width, g.height), sharp, max(3, max(g.width, g.height) / 130)).toAlpha()
    }

    /** Phần phải giữ khi cắt ảnh: các khuôn mặt, không có thì vật nổi bật. */
    fun keep(ai: Brain, b: Bitmap): Keep {
        fun weight(f: Face) = f.score * kotlin.math.sqrt(f.w * f.h)
        val all = faces(ai, b).sortedByDescending(::weight)
        if (all.isNotEmpty()) {
            val f = all.filter { weight(it) > weight(all[0]) * .4f }
            // Chừa thêm tóc và vai
            return Keep(max(0f, f.minOf { it.cx - it.w * .85f }), max(0f, f.minOf { it.cy - it.h * .85f }), min(1f, f.maxOf { it.cx + it.w * .85f }), min(1f, f.maxOf { it.cy + it.h * 1.05f }), 1f)
        }
        val m = subject(ai, b); val share = m.v.count { it > .5f } / m.v.size.toFloat()
        if (share < .008f || share > .9f) return Keep(.25f, .25f, .75f, .75f, .35f)
        val col = FloatArray(m.w); val row = FloatArray(m.h)
        for (i in m.v.indices) { col[i % m.w] += m.v[i]; row[i / m.w] += m.v[i] }
        // Bỏ 4% lẻ tẻ ở mỗi đầu để một đốm nhỏ không kéo lệch cả vùng
        fun edge(v: FloatArray, q: Float): Int { val sum = v.sum() * q; var s = 0f; return v.indexOfFirst { s += it; s >= sum }.coerceAtLeast(0) }
        return Keep(edge(col, .04f) / m.w.toFloat(), edge(row, .04f) / m.h.toFloat(), (edge(col, .96f) + 1) / m.w.toFloat(), (edge(row, .96f) + 1) / m.h.toFloat(), .7f)
    }

    /** Vị trí các thanh chỉnh màu hợp với ảnh. */
    fun tone(ctx: Context, ai: Brain, b: Bitmap): Map<Adj, Float> {
        val w = ai.run(Model.COLOR, mapOf("input" to ai.floats(chw(b.shrink(256, 256).pixels()) { _, v -> v / 255 }, 1, 3, 256, 256))).use { it.get(0).floatArray() }
        val table = Tone.blend(Brain.asset(ctx, "mau-bang.bin"), w)
        val faces = faces(ai, b).filter { it.w > .04f }
        val s = b.fitIn(64); val px = s.pixels(); val rgb = FloatArray(px.size * 3); val k = FloatArray(px.size)
        for (i in px.indices) {
            val c = px[i]; rgb[i * 3] = (c shr 16 and 255) / 255f; rgb[i * 3 + 1] = (c shr 8 and 255) / 255f; rgb[i * 3 + 2] = (c and 255) / 255f
            val x = (i % s.width + .5f) / s.width; val y = (i / s.width + .5f) / s.height
            k[i] = if (faces.any { abs(x - it.cx) < it.w * .4f && abs(y - it.cy) < it.h * .4f }) 3f else 1f
        }
        return Tone.fit(rgb, k, table)
    }

    /** Lấp vùng [hole] (điểm có alpha) của ảnh đặc [part] bằng nội dung do mô hình vẽ thêm. Hai ảnh cùng cỡ. */
    fun fill(ctx: Context, part: Bitmap, hole: Bitmap): Bitmap = Brain.use(ctx) { ai ->
        val w = part.width; val h = part.height; val n = w * h; val px = part.pixels(); val mk = hole.pixels()
        val x = ByteBuffer.allocateDirect(n * 3); val m = ByteBuffer.allocateDirect(n)
        for (s in intArrayOf(16, 8, 0)) for (c in px) x.put((c shr s).toByte())
        for (c in mk) m.put(if (c ushr 24 > 30) 0 else -1)
        x.rewind(); m.rewind()
        ai.run(Model.ERASE, mapOf("image" to ai.bytes(x, 1, 3, h.toLong(), w.toLong()), "mask" to ai.bytes(m, 1, 1, h.toLong(), w.toLong()))).use { r ->
            val o = (r.get(0) as OnnxTensor).byteBuffer
            for (i in 0 until n) px[i] = -0x1000000 or (o.get(i).toInt() and 255 shl 16) or (o.get(n + i).toInt() and 255 shl 8) or (o.get(2 * n + i).toInt() and 255)
            Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        }
    }

    private const val TILE = 128; private const val EDGE = 8
    /** Số điểm ảnh nhiều nhất đưa vào mô hình làm nét; ảnh lớn hơn được co lại trước. */
    const val SHARP_MAX = 1_600_000

    /** Cỡ ảnh ra khi làm nét: gấp đôi, nhưng không vượt [limit]. */
    fun sharpSize(w: Int, h: Int, limit: Int): Pair<Int, Int> { val k = min(2f, limit / max(w, h).toFloat()); return (w * k).roundToInt() to (h * k).roundToInt() }

    /** Làm nét và phóng to tới [ow] x [oh]. [step] nhận tiến độ và trả về false khi người dùng hủy. */
    fun sharpen(ctx: Context, src: Bitmap, ow: Int, oh: Int, step: (Float) -> Boolean): Bitmap? = Brain.use(ctx) { ai ->
        val k = min(1f, kotlin.math.sqrt(SHARP_MAX / (src.width.toFloat() * src.height)))
        val a = if (k < 1f) src.shrink((src.width * k).roundToInt(), (src.height * k).roundToInt()) else src
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val sx = ow / a.width.toFloat(); val sy = oh / a.height.toFloat()
        val nx = (a.width + TILE - 1) / TILE; val ny = (a.height + TILE - 1) / TILE; var done = 0
        for (ty in 0 until ny) for (tx in 0 until nx) {
            val x0 = tx * TILE; val y0 = ty * TILE; val x1 = min(a.width, x0 + TILE); val y1 = min(a.height, y0 + TILE)
            val l = max(0, x0 - EDGE); val t = max(0, y0 - EDGE); val r = min(a.width, x1 + EDGE); val bt = min(a.height, y1 + EDGE); val w = r - l; val h = bt - t
            val px = IntArray(w * h).also { a.getPixels(it, 0, w, l, t, w, h) }
            // Phần trong suốt không có màu thật; để đen là được vì alpha lấy từ ảnh gốc
            val y = ai.run(Model.SHARPEN, mapOf("x" to ai.floats(chw(px) { _, v -> v / 255 }, 1, 3, h.toLong(), w.toLong()))).use { it.get(0).floatArray() }
            val n = w * h * 16; val q = IntArray(n)
            fun u(v: Float) = (v * 255 + .5f).toInt().coerceIn(0, 255)
            for (i in 0 until n) q[i] = -0x1000000 or (u(y[i]) shl 16) or (u(y[n + i]) shl 8) or u(y[2 * n + i])
            var big = Bitmap.createBitmap(q, w * 4, h * 4, Bitmap.Config.ARGB_8888)
            // Co về đúng tỉ lệ ra; mô hình luôn phóng gấp 4
            if (sx <= 2f) big = Bitmap.createScaledBitmap(big, w * 2, h * 2, true)
            val z = big.width / w.toFloat()
            c.drawBitmap(big, Rect(((x0 - l) * z).toInt(), ((y0 - t) * z).toInt(), ((x1 - l) * z).toInt(), ((y1 - t) * z).toInt()), RectF(x0 * sx, y0 * sy, x1 * sx, y1 * sy), soft)
            if (!step(++done / (nx * ny).toFloat())) return@use null
        }
        if (src.hasAlpha()) c.drawBitmap(src, null, Rect(0, 0, ow, oh), Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = android.graphics.BlendMode.DST_IN })
        out.apply { setHasAlpha(src.hasAlpha()) }
    }

    /** Làm mịn da trên các khuôn mặt, chừa mắt, môi, tóc nhờ bộ lọc giữ viền và so màu da. */
    fun smooth(src: Bitmap, faces: List<Face>, amount: Float): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        for (f in faces) {
            val fw = f.w * src.width; val fh = f.h * src.height
            val r = Rect(max(0, ((f.x - f.w * .2f) * src.width).toInt()), max(0, ((f.y - f.h * .25f) * src.height).toInt()), min(src.width, ((f.x + f.w * 1.2f) * src.width).toInt()), min(src.height, ((f.y + f.h * 1.2f) * src.height).toInt()))
            val w = r.width(); val h = r.height(); if (w < 24 || h < 24) continue
            val k = min(1f, 360f / max(w, h)); val sw = max(8, (w * k).toInt()); val sh = max(8, (h * k).toInt())
            val s = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(out, r, Rect(0, 0, sw, sh), soft) }.pixels()
            val rad = max(2, (max(sw, sh) * .022f).roundToInt())
            val ch = listOf(16, 8, 0).map { o -> Plane(sw, sh, FloatArray(s.size) { (s[it] shr o and 255) / 255f }) }.map { Plane.guided(it, it, rad, .0035f) }
            // Màu da lấy ở hai má: giữa mắt và khóe miệng
            val skin = FloatArray(3); var n = 0
            for ((e, m) in listOf(0 to 3, 1 to 4)) for (dy in -3..3) for (dx in -3..3) {
                val x = (((f.pts[e * 2] + f.pts[m * 2]) / 2 * src.width - r.left) * k).toInt() + dx; val y = (((f.pts[e * 2 + 1] + f.pts[m * 2 + 1]) / 2 * src.height - r.top) * k).toInt() + dy
                if (x in 0 until sw && y in 0 until sh) { val c = s[y * sw + x]; skin[0] += (c shr 16 and 255) / 255f; skin[1] += (c shr 8 and 255) / 255f; skin[2] += (c and 255) / 255f; n++ }
            }
            if (n == 0) continue
            for (i in 0..2) skin[i] /= n.toFloat()
            fun cb(r0: Float, g0: Float, b0: Float) = -.169f * r0 - .331f * g0 + .5f * b0
            fun cr(r0: Float, g0: Float, b0: Float) = .5f * r0 - .419f * g0 - .081f * b0
            val kb = cb(skin[0], skin[1], skin[2]); val kr = cr(skin[0], skin[1], skin[2])
            val like = Plane(sw, sh, FloatArray(s.size) { val c = s[it]; val a = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
                val d = kotlin.math.hypot(cb(a, g, b) - kb, cr(a, g, b) - kr); (1.6f - d / .045f).coerceIn(0f, 1f) }).box(max(1, rad / 2))
            val px = IntArray(w * h).also { out.getPixels(it, 0, w, r.left, r.top, w, h) }
            for (y in 0 until h) for (x in 0 until w) {
                val ex = (r.left + x - f.cx * src.width) / (fw * .62f); val ey = (r.top + y - f.cy * src.height) / (fh * .66f); val d = ex * ex + ey * ey
                if (d >= 1f) continue
                val u = (x + .5f) / w; val v = (y + .5f) / h
                val m = amount * min(1f, (1 - d) * 3) * like.at(u, v); if (m <= .004f) continue
                val i = y * w + x; val c = px[i]; var o = c and -0x1000000
                for (q in 0..2) { val sh0 = 16 - q * 8; val p = (c shr sh0 and 255) / 255f; val t = ch[q].first.at(u, v) * p + ch[q].second.at(u, v)
                    // Giữ lại một phần vân da để không thành mặt nhựa
                    o = o or (((p + (t - p) * m * .85f) * 255 + .5f).toInt().coerceIn(0, 255) shl sh0) }
                px[i] = o
            }
            out.setPixels(px, 0, w, r.left, r.top, w, h)
        }
        return out
    }
}
