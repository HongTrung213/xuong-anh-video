package vn.xuong.app.ai

import kotlin.math.max
import kotlin.math.min

/** Một mặt phẳng số thực rộng [w] cao [h]. Chỉ là phép tính, không phụ thuộc Android. */
class Plane(val w: Int, val h: Int, val v: FloatArray = FloatArray(w * h)) {
    operator fun get(x: Int, y: Int) = v[y * w + x]

    /** Lấy giá trị mịn tại tọa độ 0..1. */
    fun at(u: Float, t: Float): Float {
        val x = (u * w - .5f).coerceIn(0f, w - 1f); val y = (t * h - .5f).coerceIn(0f, h - 1f)
        val x0 = x.toInt(); val y0 = y.toInt(); val x1 = min(w - 1, x0 + 1); val y1 = min(h - 1, y0 + 1); val fx = x - x0; val fy = y - y0
        return (v[y0 * w + x0] * (1 - fx) + v[y0 * w + x1] * fx) * (1 - fy) + (v[y1 * w + x0] * (1 - fx) + v[y1 * w + x1] * fx) * fy
    }

    fun resize(nw: Int, nh: Int) = if (nw == w && nh == h) this else Plane(nw, nh).also { o -> for (y in 0 until nh) for (x in 0 until nw) o.v[y * nw + x] = at((x + .5f) / nw, (y + .5f) / nh) }

    /** Trung bình trong ô vuông bán kính [r], thời gian không phụ thuộc [r]. */
    fun box(r: Int): Plane {
        val t = FloatArray(w * h); val o = Plane(w, h)
        for (y in 0 until h) { var s = 0f; val a = y * w
            for (x in 0..min(r, w - 1)) s += v[a + x]
            for (x in 0 until w) { t[a + x] = s / (min(w - 1, x + r) - max(0, x - r) + 1); if (x + r + 1 < w) s += v[a + x + r + 1]; if (x - r >= 0) s -= v[a + x - r] }
        }
        val s = FloatArray(w)
        for (y in 0..min(r, h - 1)) for (x in 0 until w) s[x] += t[y * w + x]
        for (y in 0 until h) { val n = min(h - 1, y + r) - max(0, y - r) + 1
            for (x in 0 until w) { o.v[y * w + x] = s[x] / n; if (y + r + 1 < h) s[x] += t[(y + r + 1) * w + x]; if (y - r >= 0) s[x] -= t[(y - r) * w + x] }
        }
        return o
    }

    companion object {
        /** Lọc có dẫn hướng: trả về hai hệ số a, b sao cho a * [guide] + b là bản mịn của [p] mà vẫn giữ viền của [guide]. */
        fun guided(guide: Plane, p: Plane, r: Int, eps: Float): Pair<Plane, Plane> {
            val n = guide.v.size; val w = guide.w; val h = guide.h
            val mi = guide.box(r); val mp = if (p === guide) mi else p.box(r)
            val ip = Plane(w, h, FloatArray(n) { guide.v[it] * p.v[it] }).box(r)
            val ii = if (p === guide) ip else Plane(w, h, FloatArray(n) { guide.v[it] * guide.v[it] }).box(r)
            val a = Plane(w, h); val b = Plane(w, h)
            for (i in 0 until n) { a.v[i] = (ip.v[i] - mi.v[i] * mp.v[i]) / (ii.v[i] - mi.v[i] * mi.v[i] + eps); b.v[i] = mp.v[i] - a.v[i] * mi.v[i] }
            return a.box(r) to b.box(r)
        }

        /** Ép mặt nạ thô theo viền của ảnh. */
        fun refine(gray: Plane, mask: Plane, r: Int): Plane {
            val (a, b) = guided(gray, mask.resize(gray.w, gray.h), r, 1e-4f)
            return Plane(gray.w, gray.h, FloatArray(gray.v.size) { ((a.v[it] * gray.v[it] + b.v[it] - .08f) / .84f).coerceIn(0f, 1f) })
        }
    }
}

/** Khuôn mặt, tọa độ theo tỉ lệ ảnh. [pts]: mắt phải, mắt trái, mũi, hai khóe miệng. */
class Face(val x: Float, val y: Float, val w: Float, val h: Float, val score: Float, val pts: FloatArray) {
    val cx get() = x + w / 2
    val cy get() = y + h / 2
}

object Faces {
    /** Đọc kết quả của YuNet trên ảnh vuông [size]; [sx], [sy] là phần ảnh thật chiếm trong ô vuông đó. */
    fun decode(cls: List<FloatArray>, obj: List<FloatArray>, box: List<FloatArray>, kps: List<FloatArray>, size: Int, sx: Float, sy: Float, min: Float = .7f): List<Face> {
        val found = ArrayList<Face>()
        for (k in 0..2) {
            val step = 8 shl k; val n = size / step
            for (i in cls[k].indices) {
                val s = kotlin.math.sqrt(cls[k][i].coerceIn(0f, 1f) * obj[k][i].coerceIn(0f, 1f))
                if (s < min) continue
                val c = i % n; val r = i / n; val b = box[k]
                val w = kotlin.math.exp(b[i * 4 + 2]) * step; val h = kotlin.math.exp(b[i * 4 + 3]) * step
                val x = (c + b[i * 4]) * step - w / 2; val y = (r + b[i * 4 + 1]) * step - h / 2
                val p = FloatArray(10) { j -> (kps[k][i * 10 + j] + if (j % 2 == 0) c else r) * step / if (j % 2 == 0) sx else sy }
                found += Face(x / sx, y / sy, w / sx, h / sy, s, p)
            }
        }
        val out = ArrayList<Face>()
        for (f in found.sortedByDescending { it.score }) if (out.none { overlap(it, f) > .3f }) out += f
        return out
    }

    private fun overlap(a: Face, b: Face): Float {
        val w = min(a.x + a.w, b.x + b.w) - max(a.x, b.x); val h = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
        if (w <= 0 || h <= 0) return 0f
        return w * h / (a.w * a.h + b.w * b.h - w * h)
    }
}
