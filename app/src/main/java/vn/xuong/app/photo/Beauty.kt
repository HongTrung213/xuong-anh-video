package vn.xuong.app.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import vn.xuong.app.ai.Face
import vn.xuong.app.ai.Plane
import vn.xuong.app.ai.Vision
import vn.xuong.app.ai.pixels
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Các thanh chỉnh mặt, theo đúng thứ tự giá trị đưa vào [Beauty.apply]. */
enum class Touch(val label: String, val note: String) {
    SMOOTH("Mịn da", "Giữ mắt, môi, tóc và chút lỗ chân lông"),
    LIGHT("Sáng da", "Chỉ làm sáng vùng da mặt và cổ"),
    ROSY("Hồng hào", "Thêm chút hồng cho da"),
    EYEBAG("Mờ quầng mắt", "Làm sáng vùng dưới mắt"),
    LIPS("Môi hồng", "Đậm màu môi sẵn có"),
    SLIM("Gọn mặt", "Thu nhẹ hai bên má và hàm"),
    EYES("Mắt to", "Phóng nhẹ hai mắt"),
    NOSE("Mũi gọn", "Thu hẹp hai cánh mũi"),
    SMILE("Cười nhẹ", "Nhấc hai khóe miệng"),
}

private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
/** Mạnh nhất ở tâm, tắt êm khi [t] tới 1. */
private fun bump(t: Float): Float { val k = max(0f, 1 - t * t); return k * k }
private fun lum(r: Float, g: Float, b: Float) = r * .3f + g * .59f + b * .11f

/** Hệ trục riêng của một khuôn mặt, tính theo điểm ảnh. [d] là khoảng cách hai mắt. */
class FaceAxes private constructor(val p: FloatArray, private val ux: Float, private val uy: Float, val d: Float) {
    val mx = (p[6] + p[8]) / 2; val my = (p[7] + p[9]) / 2
    /** Điểm gốc sẽ được kéo tới (sx, sy), sau khi gọi [source]. */
    var sx = 0f; var sy = 0f
    fun lx(x: Float, y: Float, cx: Float, cy: Float) = ((x - cx) * ux + (y - cy) * uy) / d
    fun ly(x: Float, y: Float, cx: Float, cy: Float) = ((y - cy) * ux - (x - cx) * uy) / d
    fun downX(k: Float) = -uy * d * k
    fun downY(k: Float) = ux * d * k

    fun source(px: Float, py: Float, t: List<Float>) {
        var x = 0f; var y = 0f
        val slim = t[Touch.SLIM.ordinal]; val eyes = t[Touch.EYES.ordinal]; val nose = t[Touch.NOSE.ordinal]; val smile = t[Touch.SMILE.ordinal]
        if (slim > 0) { val cx = (p[4] + mx) / 2; val cy = (p[5] + my) / 2; val a = lx(px, py, cx, cy); val b = ly(px, py, cx, cy); x += a * bump(hypot(a / 2f, (b - .15f) / 1.5f)) * smooth(.25f, .85f, abs(a)) * .16f * slim }
        if (eyes > 0) for (e in 0..2 step 2) { val a = lx(px, py, p[e], p[e + 1]); val b = ly(px, py, p[e], p[e + 1]); val k = bump(hypot(a, b) / .5f) * .24f * eyes; x -= a * k; y -= b * k }
        if (nose > 0) { val a = lx(px, py, p[4], p[5]); val b = ly(px, py, p[4], p[5]); x += a * bump(hypot(a / .55f, (b + .1f) / .6f)) * .4f * nose }
        if (smile > 0) for (m in 6..8 step 2) y += bump(hypot(lx(px, py, p[m], p[m + 1]), ly(px, py, p[m], p[m + 1])) / .42f) * .1f * smile
        sx = px + (x * ux - y * uy) * d; sy = py + (x * uy + y * ux) * d
    }

    companion object {
        /** null khi mặt quá nhỏ hoặc nghiêng hẳn: hai mắt gần trùng nhau thì nắn sẽ hỏng. */
        fun of(f: Face, w: Int, h: Int): FaceAxes? {
            val p = FloatArray(10) { f.pts[it] * if (it % 2 == 0) w else h }; val dx = p[2] - p[0]; val dy = p[3] - p[1]; val d = hypot(dx, dy)
            return if (d < 8 || d < f.w * w * .25f) null else FaceAxes(p, dx / d, dy / d, d)
        }
    }
}

/** Chỉnh da và nắn nét mặt theo năm điểm mốc: hai mắt, mũi, hai khóe miệng. Chạy ở luồng nền. */
object Beauty {
    fun apply(src: Bitmap, faces: List<Face>, t: List<Float>): Bitmap {
        var b = src
        if (t[0] > 0) b = Vision.smooth(b, faces, t[0])
        if (t.subList(1, 5).any { it > 0 }) b = tone(b, faces, t)
        if (t.subList(5, 9).any { it > 0 }) b = warp(b, faces, t)
        return b
    }

    private fun area(b: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float) = Rect(max(0, x0.toInt()), max(0, y0.toInt()), min(b.width, x1.toInt() + 1), min(b.height, y1.toInt() + 1))

    fun warp(src: Bitmap, faces: List<Face>, t: List<Float>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        for (f in faces) {
            val a = FaceAxes.of(f, src.width, src.height) ?: continue
            val n = a.d * 2.6f; val r = area(out, a.p[4] - n, a.p[5] - n, a.p[4] + n, a.p[5] + n); val w = r.width(); val h = r.height(); if (w < 4 || h < 4) continue
            val s = IntArray(w * h); out.getPixels(s, 0, w, r.left, r.top, w, h); val o = s.copyOf()
            for (y in 0 until h) for (x in 0 until w) {
                val px = (r.left + x).toFloat(); val py = (r.top + y).toFloat(); a.source(px, py, t)
                if (abs(a.sx - px) + abs(a.sy - py) > .02f) o[y * w + x] = pick(s, w, h, a.sx - r.left, a.sy - r.top)
            }
            out.setPixels(o, 0, w, r.left, r.top, w, h)
        }
        return out
    }

    private fun pick(s: IntArray, w: Int, h: Int, x0: Float, y0: Float): Int {
        val x = x0.coerceIn(0f, w - 1f); val y = y0.coerceIn(0f, h - 1f); val i = x.toInt(); val j = y.toInt(); val i2 = min(i + 1, w - 1); val j2 = min(j + 1, h - 1); val a = x - i; val b = y - j
        val p = s[j * w + i]; val q = s[j * w + i2]; val u = s[j2 * w + i]; val v = s[j2 * w + i2]; var o = 0
        for (k in 0..24 step 8) o = o or ((((p ushr k and 255) * (1 - a) + (q ushr k and 255) * a) * (1 - b) + ((u ushr k and 255) * (1 - a) + (v ushr k and 255) * a) * b + .5f).toInt() shl k)
        return o
    }

    /** Vùng da quanh một khuôn mặt: mặt nạ nhỏ và màu da giữa mặt. */
    private class SkinMap(val r: Rect, val mask: Plane, val mid: FloatArray)

    private fun skin(b: Bitmap, f: Face): SkinMap? {
        val fw = f.w * b.width; val fh = f.h * b.height; if (fw < 24) return null
        // Lấy rộng ra để gồm cả trán và cổ
        val cx = f.cx * b.width; val cy = f.cy * b.height; val rx = fw * .85f; val ry = fh * .95f
        val r = area(b, cx - rx, cy - ry, cx + rx, cy + ry); if (r.width() < 16 || r.height() < 16) return null
        val k = min(1f, 420f / max(r.width(), r.height())); val w = max(8, (r.width() * k).toInt()); val h = max(8, (r.height() * k).toInt())
        val px = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(b, r, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)) }.pixels()
        val mid = FloatArray(3); var n = 0
        for (y in 0 until h) for (x in 0 until w) if (abs((r.left + x / k - cx) / fw) < .25f && abs((r.top + y / k - cy) / fh) < .25f) { val c = px[y * w + x]; for (i in 0..2) mid[i] += (c shr 16 - i * 8 and 255) / 255f; n++ }
        for (i in 0..2) mid[i] /= max(1, n).toFloat()
        val sum = max(.05f, mid.sum()); val tr = mid[0] / sum; val tb = mid[2] / sum; val l = max(.05f, lum(mid[0], mid[1], mid[2]))
        val m = Plane(w, h, FloatArray(w * h) { val c = px[it]; val cr = (c shr 16 and 255) / 255f; val cg = (c shr 8 and 255) / 255f; val cb = (c and 255) / 255f; val s = max(.05f, cr + cg + cb)
            val near = (1 - (hypot(cr / s - tr, cb / s - tb) - .035f) / .05f).coerceIn(0f, 1f) * ((lum(cr, cg, cb) / l - .45f) / .2f).coerceIn(0f, 1f)
            near * ((1 - hypot((r.left + it % w / k - cx) / rx, (r.top + it / w / k - cy) / ry)) / .25f).coerceIn(0f, 1f) })
        return SkinMap(r, m.box(max(1, max(2, (fw * k / 14).toInt()) / 3)), mid)
    }

    private fun tone(src: Bitmap, faces: List<Face>, t: List<Float>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true); val c = FloatArray(3)
        val light = t[Touch.LIGHT.ordinal]; val rosy = t[Touch.ROSY.ordinal]; val bag = t[Touch.EYEBAG.ordinal]; val lips = t[Touch.LIPS.ordinal]
        for (f in faces) {
            val s = skin(out, f) ?: continue; val r = s.r; val w = r.width(); val h = r.height(); val px = IntArray(w * h); out.getPixels(px, 0, w, r.left, r.top, w, h)
            fun read(i: Int) { val q = px[i]; for (k in 0..2) c[k] = (q shr 16 - k * 8 and 255) / 255f }
            /** Pha điểm [i] về màu mới với độ phủ [k], giữ nguyên độ trong. */
            fun put(i: Int, a: Float, b: Float, d: Float, k: Float) {
                fun mix(o: Float, n: Float) = ((o + (n.coerceIn(0f, 1f) - o) * k) * 255 + .5f).toInt().coerceIn(0, 255)
                px[i] = (px[i] and -0x1000000) or (mix(c[0], a) shl 16) or (mix(c[1], b) shl 8) or mix(c[2], d)
            }
            if (light > 0 || rosy > 0) for (y in 0 until h) for (x in 0 until w) {
                val m = s.mask.at((x + .5f) / w, (y + .5f) / h); if (m < .01f) continue
                val i = y * w + x; read(i); fun up(v: Float) = v + v * (1 - v) * .7f * light
                put(i, up(c[0]) + .03f * rosy, up(c[1]) - .035f * rosy, up(c[2]) - .005f * rosy, m)
            }
            val a = FaceAxes.of(f, src.width, src.height)
            if (a != null) {
                fun each(cx: Float, cy: Float, rx: Float, ry: Float, go: (Int, Float) -> Unit) {
                    val n = max(rx, ry) * a.d
                    for (y in max(0, (cy - n).toInt() - r.top) until min(h, (cy + n).toInt() + 1 - r.top)) for (x in max(0, (cx - n).toInt() - r.left) until min(w, (cx + n).toInt() + 1 - r.left)) {
                        val X = (r.left + x).toFloat(); val Y = (r.top + y).toFloat(); val k = bump(hypot(a.lx(X, Y, cx, cy) / rx, a.ly(X, Y, cx, cy) / ry))
                        if (k > .01f) { read(y * w + x); go(y * w + x, k) }
                    }
                }
                val sl = lum(s.mid[0], s.mid[1], s.mid[2]); val want = sl * (1 + .5f * light * (1 - sl))
                // Chỉ nâng chỗ tối hơn da, không đụng tới lông mi
                if (bag > 0) for (e in 0..2 step 2) each(a.p[e] + a.downX(.3f), a.p[e + 1] + a.downY(.3f), .36f, .19f) { i, k ->
                    val now = lum(c[0], c[1], c[2])
                    if (now < want && now > want * .35f) { val g = want / max(.05f, now); put(i, c[0] * g * .6f + s.mid[0] * .4f, c[1] * g * .6f + s.mid[1] * .4f, c[2] * g * .6f + s.mid[2] * .4f, k * .65f * bag) }
                }
                if (lips > 0) { val base = (s.mid[0] - s.mid[1]) / max(.05f, s.mid[0]); val wide = hypot(a.p[8] - a.p[6], a.p[9] - a.p[7]) / a.d
                    // Môi đỏ hơn da xung quanh; răng và da thì không đổi
                    each(a.mx, a.my, max(.3f, wide * .75f), .36f) { i, k -> put(i, c[0] * 1.06f + .03f, c[1] * .72f, c[2] * .86f, min(1f, k * 1.6f) * smooth(.02f, .14f, (c[0] - c[1]) / max(.05f, c[0]) - base) * .85f * lips) } }
            }
            out.setPixels(px, 0, w, r.left, r.top, w, h)
        }
        return out
    }
}
