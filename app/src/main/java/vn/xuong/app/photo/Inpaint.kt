package vn.xuong.app.photo

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Lấp vùng bị xóa bằng các mảnh giống nhất ở xung quanh (PatchMatch nhiều tầng).
 * [px] là ARGB đặc, [hole] đánh dấu điểm cần lấp. Kết quả ghi thẳng vào [px].
 */
object Inpaint {
    private const val R = 3

    fun fill(px: IntArray, hole: BooleanArray, w: Int, h: Int, seed: Int = 7) {
        if (hole.none { it } || hole.all { it }) return
        val pyr = ArrayList<Level>()
        pyr += Level(px.copyOf(), hole.copyOf(), w, h)
        while (min(pyr.last().w, pyr.last().h) > 24 && pyr.last().holeSize() > 12) pyr += pyr.last().half() ?: break
        val rnd = Random(seed)
        var up: Level? = null
        for (i in pyr.indices.reversed()) {
            val l = pyr[i]
            l.start(up, rnd)
            repeat(if (i == 0) 2 else if (i == 1) 4 else 8) { l.match(rnd, if (i == 0) 2 else 3); l.vote() }
            up = l
        }
        val r = pyr[0].px
        for (i in px.indices) if (hole[i]) px[i] = r[i]
    }

    private class Level(val px: IntArray, val hole: BooleanArray, val w: Int, val h: Int) {
        val nn = IntArray(w * h) { -1 }
        val cost = IntArray(w * h)
        /** Mảnh nguồn hợp lệ: nằm gọn trong ảnh và không chạm lỗ. */
        val good = BooleanArray(w * h)
        val sources: IntArray
        /** Các điểm có mảnh chạm lỗ, cần tìm mảnh tương ứng. */
        val todo: IntArray

        init {
            val sum = IntArray((w + 1) * (h + 1))
            for (y in 0 until h) for (x in 0 until w)
                sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + sum[(y + 1) * (w + 1) + x] - sum[y * (w + 1) + x] + if (hole[y * w + x]) 1 else 0
            fun cnt(x0: Int, y0: Int, x1: Int, y1: Int): Int {
                val a = max(0, x0); val b = max(0, y0); val c = min(w, x1 + 1); val d = min(h, y1 + 1)
                return sum[d * (w + 1) + c] - sum[b * (w + 1) + c] - sum[d * (w + 1) + a] + sum[b * (w + 1) + a]
            }
            val t = ArrayList<Int>()
            for (y in 0 until h) for (x in 0 until w) {
                val n = cnt(x - R, y - R, x + R, y + R)
                good[y * w + x] = n == 0 && x >= R && y >= R && x < w - R && y < h - R
                if (n > 0) t += y * w + x
            }
            todo = t.toIntArray()
            sources = good.indices.filter { good[it] }.toIntArray()
        }

        fun holeSize() = hole.count { it }

        fun half(): Level? {
            val nw = w / 2; val nh = h / 2
            val p = IntArray(nw * nh); val m = BooleanArray(nw * nh)
            for (y in 0 until nh) for (x in 0 until nw) {
                var r = 0; var g = 0; var b = 0; var n = 0
                for (j in 0..1) for (i in 0..1) {
                    val q = (y * 2 + j) * w + x * 2 + i
                    if (!hole[q]) { val c = px[q]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++ }
                }
                if (n == 0) m[y * nw + x] = true else p[y * nw + x] = -0x1000000 or (r / n shl 16) or (g / n shl 8) or b / n
            }
            val l = Level(p, m, nw, nh)
            return if (l.sources.size < 30) null else l
        }

        fun start(c: Level?, rnd: Random) {
            if (sources.isEmpty()) { onion(); return }
            if (c == null || c.sources.isEmpty()) { onion(); for (i in todo) nn[i] = sources[rnd.nextInt(sources.size)] } else {
                for (i in todo) {
                    val x = i % w; val y = i / w
                    val cx = min(c.w - 1, x / 2); val cy = min(c.h - 1, y / 2)
                    val s = c.nn[cy * c.w + cx]
                    var t = -1
                    if (s >= 0) { val sx = s % c.w * 2 + (x and 1); val sy = s / c.w * 2 + (y and 1); if (sx < w && sy < h && good[sy * w + sx]) t = sy * w + sx }
                    nn[i] = if (t >= 0) t else sources[rnd.nextInt(sources.size)]
                    if (hole[i]) px[i] = c.px[cy * c.w + cx]
                }
            }
        }

        /** Điền tạm từ ngoài vào trong cho tầng nhỏ nhất. */
        private fun onion() {
            val open = hole.copyOf()
            var left = open.count { it }
            while (left > 0) {
                val set = ArrayList<Int>()
                for (i in open.indices) if (open[i]) {
                    val x = i % w; val y = i / w
                    var r = 0; var g = 0; var b = 0; var n = 0
                    for (dy in -1..1) for (dx in -1..1) {
                        val xx = x + dx; val yy = y + dy
                        if (xx in 0 until w && yy in 0 until h && !open[yy * w + xx]) { val c = px[yy * w + xx]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++ }
                    }
                    if (n > 0) { px[i] = -0x1000000 or (r / n shl 16) or (g / n shl 8) or b / n; set += i }
                }
                if (set.isEmpty()) return
                for (i in set) open[i] = false
                left -= set.size
            }
        }

        private fun dist(a: Int, s: Int, best: Int): Int {
            val ax = a % w; val ay = a / w
            var d = 0
            for (dy in -R..R) {
                val y = ay + dy
                if (y < 0 || y >= h) continue
                for (dx in -R..R) {
                    val x = ax + dx
                    if (x < 0 || x >= w) continue
                    val p = px[y * w + x]; val q = px[s + dy * w + dx]
                    val r = (p shr 16 and 255) - (q shr 16 and 255); val g = (p shr 8 and 255) - (q shr 8 and 255); val b = (p and 255) - (q and 255)
                    d += r * r + g * g + b * b
                }
                if (d >= best) return Int.MAX_VALUE
            }
            return d
        }

        fun match(rnd: Random, iters: Int) {
            if (sources.isEmpty()) return
            for (i in todo) cost[i] = dist(i, nn[i], Int.MAX_VALUE)
            fun tryAt(i: Int, s: Int) { if (s != nn[i] && good[s]) { val d = dist(i, s, cost[i]); if (d < cost[i]) { cost[i] = d; nn[i] = s } } }
            for (it in 0 until iters) {
                val fwd = it % 2 == 0
                val dir = if (fwd) -1 else 1
                for (k in todo.indices) {
                    val i = todo[if (fwd) k else todo.size - 1 - k]
                    val x = i % w; val y = i / w
                    if (x + dir in 0 until w && nn[i + dir] >= 0) { val s = nn[i + dir] - dir; if (s in good.indices) tryAt(i, s) }
                    if (y + dir in 0 until h && nn[i + dir * w] >= 0) { val s = nn[i + dir * w] - dir * w; if (s in good.indices) tryAt(i, s) }
                    var rad = max(w, h)
                    while (rad > 1) {
                        val sx = (nn[i] % w + rnd.nextInt(-rad, rad + 1)).coerceIn(R, w - R - 1); val sy = (nn[i] / w + rnd.nextInt(-rad, rad + 1)).coerceIn(R, h - R - 1)
                        tryAt(i, sy * w + sx)
                        rad /= 2
                    }
                }
            }
        }

        fun vote() {
            if (sources.isEmpty()) return
            val out = IntArray(px.size)
            for (i in todo) if (hole[i]) {
                val x = i % w; val y = i / w
                var r = 0f; var g = 0f; var b = 0f; var n = 0f
                for (dy in -R..R) for (dx in -R..R) {
                    val xx = x + dx; val yy = y + dy
                    if (xx !in 0 until w || yy !in 0 until h) continue
                    val j = yy * w + xx
                    if (nn[j] < 0) continue
                    val c = px0(nn[j] - dy * w - dx)
                    val k = 1f / (1f + cost[j] / 1500f)
                    r += (c shr 16 and 255) * k; g += (c shr 8 and 255) * k; b += (c and 255) * k; n += k
                }
                out[i] = if (n > 0f) -0x1000000 or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt() else px[i]
            }
            for (i in todo) if (hole[i]) px[i] = out[i]
        }

        private fun px0(i: Int) = px[i]
    }
}
