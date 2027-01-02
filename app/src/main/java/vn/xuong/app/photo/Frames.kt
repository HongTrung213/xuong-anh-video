package vn.xuong.app.photo

import android.graphics.*
import kotlinx.serialization.Serializable
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Ghi lại khung đang lồng để đổi hoặc bỏ nó thì ảnh trở về đúng như cũ. Mọi số theo điểm ảnh của tài liệu. */
@Serializable
data class FrameUse(
    val name: String,
    /** Cỡ tài liệu trước khi lồng, và góc trên trái cũ đang nằm ở đâu. */
    val w: Int, val h: Int, val x: Float, val y: Float,
    /** Cỡ tài liệu lúc vừa lồng xong. */
    val fullW: Int, val fullH: Int,
    /** Ô trống giữa khung. */
    val left: Float, val top: Float, val right: Float, val bottom: Float,
)

enum class FrameKind { CARD, STRIP, EDGE, TRAY, MOUNT, PLAIN }

/** [ww] x [wh] là cỡ ô ảnh, 0 là theo đúng tỉ lệ ảnh với cạnh ngắn bằng 100. [edge]: lề trái, trên, phải, dưới. */
class FrameDef(val name: String, val kind: FrameKind, val ww: Float, val wh: Float, val edge: List<Float>, val round: Float, val paper: Int)

/** Khung ảnh lấy liền và viền phim: một lớp có ô trống ở giữa, ảnh nằm nguyên phía dưới. */
object Frames {
    private val white = Color.rgb(250, 250, 247)
    private val dark = Color.rgb(22, 20, 19)
    private val amber = Color.rgb(236, 150, 52)
    private fun mini(name: String, paper: Int) = FrameDef(name, FrameKind.CARD, 46f, 62f, listOf(4f, 7f, 4f, 17f), .4f, paper)
    private fun pola(name: String, paper: Int) = FrameDef(name, FrameKind.CARD, 79f, 79f, listOf(4.5f, 6f, 4.5f, 22f), .8f, paper)

    /** Số đo lấy gần đúng theo cỡ giấy thật, tính bằng mm. */
    val all = listOf(
        mini("Instax Mini", white),
        FrameDef("Instax Square", FrameKind.CARD, 62f, 62f, listOf(5f, 7f, 5f, 17f), .4f, white),
        FrameDef("Instax Wide", FrameKind.CARD, 99f, 62f, listOf(4.5f, 7f, 4.5f, 17f), .4f, white),
        mini("Instax đen", dark), mini("Instax hồng", Color.rgb(246, 200, 212)), mini("Instax xanh", Color.rgb(186, 218, 234)),
        pola("Polaroid", Color.rgb(246, 244, 237)), pola("Polaroid cũ", Color.rgb(232, 221, 196)), pola("Polaroid đen", dark),
        FrameDef("Phim 35mm", FrameKind.STRIP, 0f, 0f, listOf(5f, 23f, 5f, 23f), 1.2f, Color.rgb(18, 15, 13)),
        FrameDef("Phim 120", FrameKind.EDGE, 0f, 0f, listOf(7f, 10f, 7f, 10f), 1f, Color.rgb(14, 13, 12)),
        FrameDef("Viền khay quét", FrameKind.TRAY, 0f, 0f, listOf(5f, 5f, 5f, 5f), 2.2f, Color.rgb(8, 8, 8)),
        FrameDef("Khung dương bản", FrameKind.MOUNT, 36f, 24f, listOf(7f, 13f, 7f, 13f), 1f, Color.rgb(240, 238, 230)),
        FrameDef("Viền trắng", FrameKind.PLAIN, 0f, 0f, listOf(7f, 7f, 7f, 7f), 0f, Color.WHITE),
        FrameDef("Viền đen", FrameKind.PLAIN, 0f, 0f, listOf(7f, 7f, 7f, 7f), 0f, Color.BLACK),
    )

    /** Cạnh dài tối đa của lớp khung; ảnh lớn hơn thì khung được phóng lên. */
    private const val MAX = 2800f

    /** Cỡ ô ảnh rồi tới bốn lề cho ảnh [w] x [h]. Ảnh dọc thì phim và dương bản xoay theo. */
    fun fit(f: FrameDef, w: Float, h: Float): Pair<PointF, List<Float>> {
        val tall = h > w && f.kind !in setOf(FrameKind.CARD, FrameKind.PLAIN)
        val e = if (tall) listOf(f.edge[1], f.edge[0], f.edge[3], f.edge[2]) else f.edge
        if (f.ww == 0f) { val k = min(w, h) / 100; return PointF(w, h) to e.map { (it * k).roundToInt().toFloat() } }
        val ow = if (tall) f.wh else f.ww; val oh = if (tall) f.ww else f.wh
        val k = min(w / ow, h / oh)
        return PointF((ow * k).roundToInt().toFloat(), (oh * k).roundToInt().toFloat()) to e.map { (it * k).roundToInt().toFloat() }
    }

    private val dust by lazy {
        val r = Random(7); Bitmap.createBitmap(IntArray(128 * 128) { val n = r.nextInt(-128, 128); if (n < 0) Color.argb(-n, 0, 0, 0) else Color.argb(n, 255, 255, 255) }, 128, 128, Bitmap.Config.ARGB_8888)
    }

    /** Vẽ khung cho tài liệu [w] x [h] có lề [e0]. */
    fun draw(f: FrameDef, w: Float, h: Float, e0: List<Float>): Bitmap {
        val k = min(1f, MAX / max(w, h)); val nw = max(1, (w * k).roundToInt()); val nh = max(1, (h * k).roundToInt())
        val e = e0.map { it * k }; val fw = nw.toFloat(); val fh = nh.toFloat()
        val win = RectF(e[0], e[1], fw - e[2], fh - e[3]); val unit = min(win.width(), win.height()) / 100; val tall = fh > fw
        val out = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        c.drawColor(f.paper)
        val rough = when (f.kind) { FrameKind.MOUNT -> 14; FrameKind.PLAIN -> 0; else -> 5 }
        if (rough > 0) c.drawPaint(Paint().apply { shader = BitmapShader(dust, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); alpha = rough })
        val round = f.round * unit
        // Giấy hơi lõm quanh ô ảnh
        if (f.kind == FrameKind.CARD || f.kind == FrameKind.MOUNT) for (i in 3 downTo 1) c.drawRoundRect(RectF(win).apply { inset(-i * .35f * unit, -i * .35f * unit) }, round, round, Paint(1).apply { color = Color.argb(11, 0, 0, 0) })
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = amber; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val side = if (tall) e[0] else e[1]; val long = max(fw, fh); val short = min(fw, fh)
        /** Chữ chạy dọc cạnh dài; ảnh dọc thì quay 90 độ. */
        fun write(t: String, em: Float, at: Float, off: Float) {
            if (em < 3) return
            ink.textSize = em; c.save()
            if (tall) { c.translate(fw, 0f); c.rotate(90f) }
            c.drawText(t, at, off - (ink.ascent() + ink.descent()) / 2, ink); c.restore()
        }
        if (f.kind == FrameKind.STRIP) {
            val n = max(2, (long / (side * .82f)).roundToInt()); val step = long / n; val a = step * .42f; val b = side * .5f
            val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(250, 250, 250) }
            for (i in 0 until n) for (y in floatArrayOf(side * .52f, short - side * .52f)) {
                val q = (i + .5f) * step
                c.drawRoundRect(if (tall) RectF(y - b / 2, q - a / 2, y + b / 2, q + a / 2) else RectF(q - a / 2, y - b / 2, q + a / 2, y + b / 2), a * .22f, a * .22f, hole)
            }
            listOf("XUONG 400", "12", "12A").forEachIndexed { i, t -> write(t, side * .15f, long * (.1f + .36f * i), side * .1f) }
            write("XUONG 400", side * .15f, long * .6f, short - side * .1f)
        }
        if (f.kind == FrameKind.EDGE) { write("XUONG 400", side * .34f, long * .12f, side * .5f); write("7", side * .38f, long * .52f, side * .5f); write("SAFETY FILM", side * .34f, long * .7f, short - side * .5f) }
        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR }
        if (f.kind == FrameKind.TRAY) c.drawPath(filed(win, unit), cut) else c.drawRoundRect(win, round, round, cut)
        return out
    }

    /** Mép khay giũa tay: lượn sóng nhẹ, chỉ lấn vào trong ảnh. */
    private fun filed(r: RectF, unit: Float) = Path().apply {
        val n = 90; var t = 0f
        fun dent() = (sin(t * 1.3f) + sin(t * .47f + 1.7f) + .6f * sin(t * 3.9f) + 2.6f) * .3f * unit
        fun side(x0: Float, y0: Float, x1: Float, y1: Float, nx: Float, ny: Float) { val len = hypot(x1 - x0, y1 - y0); for (i in 2..n - 2) { val a = i / n.toFloat(); val d = dent() + max(0f, 2.2f * unit - min(a, 1 - a) * len) * .4f; t += .31f
            val x = x0 + (x1 - x0) * a + nx * d; val y = y0 + (y1 - y0) * a + ny * d; if (isEmpty) moveTo(x, y) else lineTo(x, y) } }
        side(r.left, r.top, r.right, r.top, 0f, 1f); side(r.right, r.top, r.right, r.bottom, -1f, 0f); side(r.right, r.bottom, r.left, r.bottom, 0f, -1f); side(r.left, r.bottom, r.left, r.top, 1f, 0f); close()
    }

    fun current(d: Doc) = d.layers.lastOrNull { it.frame != null }

    /** Tài liệu chưa bị cắt, quay hay phóng từ lúc lồng khung. */
    private fun untouched(d: Doc, l: Layer) = l.frame!!.let { d.w == it.fullW && d.h == it.fullH && l.at.cx == it.fullW / 2f && l.at.cy == it.fullH / 2f && l.at.rot == 0f && !l.at.flipX && !l.at.flipY }

    /** Bỏ khung, trả tài liệu về phần ảnh. */
    fun clear(d: Doc): Doc {
        val l = current(d) ?: return d; val u = l.frame!!; val rest = d.copy(layers = d.layers - l)
        if (untouched(d, l)) return rest.crop(u.x, u.y, u.w.toFloat(), u.h.toFloat())
        val n = l.pix!!.bmp; val kx = n.width / u.fullW.toFloat(); val ky = n.height / u.fullH.toFloat()
        val (x0, y0) = l.at.toDoc(u.left * kx, u.top * ky, n.width.toFloat(), n.height.toFloat()); val (x1, y1) = l.at.toDoc(u.right * kx, u.bottom * ky, n.width.toFloat(), n.height.toFloat())
        val a = max(0f, min(x0, x1)); val b = max(0f, min(y0, y1)); val r = min(d.w.toFloat(), max(x0, x1)); val t = min(d.h.toFloat(), max(y0, y1))
        return if (r - a < 16 || t - b < 16) rest else rest.crop(a, b, r - a, t - b)
    }

    /** Lồng khung [f], thay khung đang có. Ảnh được cắt vừa ô, lấy phần giữa. */
    fun put(d0: Doc, f: FrameDef): Doc {
        val d = clear(d0); val w = d.w.toFloat(); val h = d.h.toFloat(); val (o, e) = fit(f, w, h)
        val x = ((w - o.x) / 2).coerceAtLeast(0f).roundToInt().toFloat(); val y = ((h - o.y) / 2).coerceAtLeast(0f).roundToInt().toFloat()
        val n = d.crop(x - e[0], y - e[1], o.x + e[0] + e[2], o.y + e[1] + e[3])
        val p = draw(f, n.w.toFloat(), n.h.toFloat(), e)
        return n.copy(layers = n.layers + Layer("Khung ${f.name}", Place(n.w / 2f, n.h / 2f, n.w / p.width.toFloat()), Pix(p), locked = true,
            frame = FrameUse(f.name, d.w, d.h, e[0] - x, e[1] - y, n.w, n.h, e[0], e[1], e[0] + o.x, e[1] + o.y)))
    }

    /** Dời ảnh bên dưới khung, không để hở ô. */
    fun shift(d: Doc, dx: Float, dy: Float): Doc {
        val l = current(d)?.takeIf { untouched(d, it) } ?: return d; val u = l.frame!!
        val nx = (u.x + dx).coerceIn(min(u.right - u.w, u.left), u.left); val ny = (u.y + dy).coerceIn(min(u.bottom - u.h, u.top), u.top)
        if (nx == u.x && ny == u.y) return d
        return d.copy(layers = d.layers.map { if (it.id == l.id) it.copy(frame = u.copy(x = nx, y = ny)) else it.copy(at = it.at.copy(cx = it.at.cx + nx - u.x, cy = it.at.cy + ny - u.y)) })
    }

    /** Ảnh nhỏ của khung với [pic] nằm trong ô. */
    fun preview(f: FrameDef, pic: Bitmap?): Bitmap {
        val (o, e) = fit(f, if (f.ww == 0f) 180f else 160f, if (f.ww == 0f) 130f else 160f); val w = o.x + e[0] + e[2]; val h = o.y + e[1] + e[3]
        val b = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.rgb(100, 113, 143))
        if (pic != null) { val k = max(o.x / pic.width, o.y / pic.height); val sw = (o.x / k).toInt().coerceIn(1, pic.width); val sh = (o.y / k).toInt().coerceIn(1, pic.height); val x = (pic.width - sw) / 2; val y = (pic.height - sh) / 2
            c.drawBitmap(pic, Rect(x, y, x + sw, y + sh), RectF(e[0], e[1], e[0] + o.x, e[1] + o.y), Paint(Paint.FILTER_BITMAP_FLAG)) }
        c.drawBitmap(draw(f, w, h, e), 0f, 0f, null)
        return b
    }
}
