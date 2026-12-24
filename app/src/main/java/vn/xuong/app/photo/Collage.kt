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

    /** Đặt từng ảnh kín ô của nó, phần thừa bị cắt. [gap] là khe hở theo tỉ lệ cạnh ngắn. */
    fun build(pics: List<Bitmap>, cells: List<Cell>, w: Int, h: Int, gap: Float, bg: Int): Doc {
        val g = minOf(w, h) * gap
        return Doc(w, h, bg, pics.zip(cells).mapIndexed { i, (b, c) ->
            val x0 = g / 2 + c.x * (w - g) + g / 2; val y0 = g / 2 + c.y * (h - g) + g / 2
            val cw = max(8f, c.w * (w - g) - g); val ch = max(8f, c.h * (h - g) - g)
            val k = max(cw / b.width, ch / b.height)
            val sw = (cw / k).roundToInt().coerceIn(1, b.width); val sh = (ch / k).roundToInt().coerceIn(1, b.height)
            val cut = Bitmap.createBitmap(b, (b.width - sw) / 2, (b.height - sh) / 2, sw, sh)
            Layer("Ảnh ${i + 1}", Place(x0 + cw / 2, y0 + ch / 2, cw / sw), Pix(cut))
        })
    }
}
