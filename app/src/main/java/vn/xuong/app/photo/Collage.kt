package vn.xuong.app.photo

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt

/** Ô trong khung ghép, tính theo tỉ lệ khung. */
class Cell(val x: Float, val y: Float, val w: Float, val h: Float)

object Collage {
    const val MAX = 9

    /** Chia theo hàng: mỗi số là số ô của một hàng. [tall] thì chia theo cột. */
    private fun rows(vararg n: Int, tall: Boolean = false): List<Cell> = n.flatMapIndexed { r, k -> (0 until k).map { i ->
        val a = i / k.toFloat(); val b = r / n.size.toFloat(); val w = 1f / k; val h = 1f / n.size
        if (tall) Cell(b, a, h, w) else Cell(a, b, w, h)
    } }

    /** Một ô lớn chiếm [part], các ô còn lại xếp đều cạnh nó. */
    private fun lead(n: Int, part: Float, tall: Boolean): List<Cell> = listOf(if (tall) Cell(0f, 0f, 1f, part) else Cell(0f, 0f, part, 1f)) +
        (0 until n - 1).map { i -> val k = 1f / (n - 1); if (tall) Cell(i * k, part, k, 1 - part) else Cell(part, i * k, 1 - part, k) }

    fun layouts(n: Int): List<List<Cell>> = when (n) {
        2 -> listOf(rows(2), rows(1, 1), lead(2, .64f, true), lead(2, .64f, false))
        3 -> listOf(lead(3, .6f, true), lead(3, .6f, false), rows(3), rows(1, 1, 1), rows(2, 1))
        4 -> listOf(rows(2, 2), lead(4, .66f, true), lead(4, .66f, false), rows(1, 2, 1), rows(1, 1, 1, 1))
        5 -> listOf(rows(2, 3), rows(3, 2), lead(5, .7f, true), rows(2, 1, 2), rows(2, 3, tall = true))
        6 -> listOf(rows(2, 2, 2), rows(3, 3), rows(1, 2, 3), rows(3, 2, 1))
        7 -> listOf(rows(2, 3, 2), rows(3, 1, 3), rows(2, 2, 3))
        8 -> listOf(rows(3, 2, 3), rows(2, 2, 2, 2), rows(4, 4))
        9 -> listOf(rows(3, 3, 3), rows(2, 3, 4), rows(4, 3, 2))
        else -> listOf(rows(1))
    }

    /** Góc trên trái của phần [sw] x [sh] lấy từ ảnh [w] x [h], canh điểm [eye] vào giữa nếu được. */
    fun corner(w: Int, h: Int, sw: Int, sh: Int, eye: Pair<Float, Float>?): Pair<Int, Int> { val (x, y) = eye ?: (.5f to .5f); return (w * x - sw / 2f).roundToInt().coerceIn(0, w - sw) to (h * y - sh / 2f).roundToInt().coerceIn(0, h - sh) }

    /** Đặt từng ảnh kín ô của nó, phần thừa bị cắt. [gap] là khe hở theo tỉ lệ cạnh ngắn, [eyes] là điểm muốn giữ giữa ô của từng ảnh. */
    fun build(pics: List<Bitmap>, cells: List<Cell>, w: Int, h: Int, gap: Float, bg: Int, eyes: List<Pair<Float, Float>> = emptyList()): Doc {
        val g = minOf(w, h) * gap
        return Doc(w, h, bg, pics.zip(cells).mapIndexed { i, (b, c) ->
            val x0 = g / 2 + c.x * (w - g) + g / 2; val y0 = g / 2 + c.y * (h - g) + g / 2
            val cw = max(8f, c.w * (w - g) - g); val ch = max(8f, c.h * (h - g) - g)
            val k = max(cw / b.width, ch / b.height)
            val sw = (cw / k).roundToInt().coerceIn(1, b.width); val sh = (ch / k).roundToInt().coerceIn(1, b.height)
            val (x, y) = corner(b.width, b.height, sw, sh, eyes.getOrNull(i))
            val cut = Bitmap.createBitmap(b, x, y, sw, sh)
            Layer("Ảnh ${i + 1}", Place(x0 + cw / 2, y0 + ch / 2, cw / sw), Pix(cut))
        })
    }
}

/** Phần đáng giữ của một ảnh, theo tỉ lệ ảnh, và độ quan trọng của nó. */
class Keep(val l: Float, val t: Float, val r: Float, val b: Float, val weight: Float) { val cx get() = (l + r) / 2; val cy get() = (t + b) / 2 }

/** Một cách xếp: [layout] là số thứ tự cách chia, [order] cho biết ô thứ i dùng ảnh nào. */
class Idea(val layout: Int, val order: List<Int>)

/** Chọn cách chia ít cắt mất mặt và chủ thể nhất. */
object Arrange {
    /** Ảnh tỉ lệ [own] đặt vào ô tỉ lệ [ratio], rộng [area] phần khung, thì hợp tới đâu. */
    fun fits(own: Float, k: Keep, ratio: Float, area: Float, n: Int): Float {
        val w = if (own > ratio) ratio / own else 1f; val h = if (own > ratio) 1f else own / ratio
        val x = (k.cx - w / 2).coerceIn(0f, 1 - w); val y = (k.cy - h / 2).coerceIn(0f, 1 - h)
        val seen = max(0f, minOf(x + w, k.r) - max(x, k.l)) * max(0f, minOf(y + h, k.b) - max(y, k.t)) / max(1e-6f, (k.r - k.l) * (k.b - k.t))
        return w * h * .8f * (.6f + k.weight) + seen * (.6f + k.weight) + minOf(area * n, 2.5f) * k.weight * .22f
    }

    /** Mọi cách xếp, hay nhất đứng đầu. */
    fun ideas(pics: List<Pair<Float, Keep>>, layouts: List<List<Cell>>, ratio: Float): List<Idea> = layouts.mapIndexed { i, cells ->
        val s = cells.map { c -> pics.map { (own, k) -> fits(own, k, c.w / c.h * ratio, c.w * c.h, pics.size) } }
        val at = pics.indices.toMutableList()
        // Đổi chỗ từng cặp tới khi không tốt hơn được nữa
        do { var moved = false
            for (a in at.indices) for (b in a + 1 until at.size) if (s[a][at[b]] + s[b][at[a]] > s[a][at[a]] + s[b][at[b]] + 1e-4f) { val q = at[a]; at[a] = at[b]; at[b] = q; moved = true }
        } while (moved)
        at.indices.map { s[it][at[it]] }.sum() to Idea(i, at)
    }.sortedByDescending { it.first }.map { it.second }
}
