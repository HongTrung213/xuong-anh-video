package vn.xuong.app.core

import android.content.Context
import android.graphics.*
import android.icu.text.BreakIterator
import android.util.LruCache
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Vẽ [TextSpec] thành ảnh trong suốt. [em] là cỡ chữ theo pixel. */
class SpecDraw(private val ctx: Context) {
    private val fonts = HashMap<String, Typeface>()

    fun typeface(id: String): Typeface = synchronized(fonts) {
        fonts.getOrPut(id) {
            val res = FONT_RES[id] ?: return@getOrPut Typeface.DEFAULT_BOLD
            runCatching { ctx.resources.getFont(res) }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }

    private val blocks = LruCache<TextSpec, Block>(60)

    private fun pen(s: TextSpec, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = typeface(s.font); textSize = size; letterSpacing = s.spacing
    }

    /** Tách chữ thành từng chữ cái (kể cả dấu và biểu tượng ghép) và đo vị trí. Trên nét vẽ thì mọi dòng nối thành một. */
    fun block(spec: TextSpec): Block {
        val s = if (spec.path != null) spec.plain.copy(text = spec.text.trim().replace('\n', ' ')) else spec.plain
        blocks[s]?.let { return it }
        val p = pen(s, 100f); val fm = p.fontMetrics
        val text = ArrayList<String>(); val x = ArrayList<Float>(); val w = ArrayList<Float>(); val line = ArrayList<Int>()
        val widths = s.text.ifEmpty { " " }.split('\n').mapIndexed { n, t ->
            val cut = BreakIterator.getCharacterInstance().apply { setText(t) }
            var a = cut.first(); var b = cut.next()
            while (b != BreakIterator.DONE) {
                val l = p.measureText(t, 0, a); val r = p.measureText(t, 0, b)
                text += t.substring(a, b); x += (l + r) / 200; w += (r - l) / 100; line += n
                a = b; b = cut.next()
            }
            p.measureText(t) / 100
        }
        return Block(text, x.toFloatArray(), w.toFloatArray(), line.toIntArray(), widths.toFloatArray(), fm.ascent / 100, (fm.descent - fm.ascent) / 100 * s.lineGap).also { blocks.put(s, it) }
    }

    private fun pad(s: TextSpec) = .18f + s.strokeWidth * .5f + s.shadow * .45f + if (s.box != null) .18f else 0f

    /** Bề rộng và cao của hình vẽ ra, tính theo cỡ chữ. */
    fun measure(s: TextSpec): Pair<Float, Float> {
        s.shape?.let { k -> val q = 3f * (.06f + s.strokeWidth * .2f + s.shadow * .15f) * 2; return 3f + q to (if (k == Shape.LINE || k == Shape.ARROW) .9f else 3f) + q }
        s.path?.let { p ->
            fun span(o: Int): Float { val v = p.filterIndexed { i, _ -> i % 2 == o }; return v.max() - v.min() }
            val m = 2 * (1.1f + pad(s) + abs(s.lift)); return span(0) + m to span(1) + m
        }
        val b = block(s); val m = pad(s) * 2
        return b.tw + m to b.h + m
    }

    fun render(s: TextSpec, em: Float, maxSide: Int = 4096): Bitmap {
        val size = min(em, 900f)
        return if (s.shape != null) shape(s, s.shape, size * 3f, maxSide) else if (s.path != null) bent(s, size, maxSide) else text(s, size, maxSide)
    }

    /** Nét, dải nền hoặc khung nền nằm dưới chữ; null nếu không có gì để vẽ. Khổ ảnh đúng bằng [measure]. */
    fun under(s: TextSpec, em: Float, maxSide: Int): Bitmap? {
        if (s.box == null && (s.rail == null || s.path == null)) return null
        val (w, h) = measure(s); val k = min(min(em, 900f), maxSide / max(w, h))
        val out = Bitmap.createBitmap(ceil(w * k).toInt().coerceAtLeast(1), ceil(h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.scale(k, k); c.translate(w / 2, h / 2)
        under(c, s, w, h)
        return out
    }

    private fun under(c: Canvas, s: TextSpec, w: Float, h: Float) {
        val pts = s.path
        if (pts == null) {
            if (s.box != null) c.drawRoundRect(-w / 2 + .04f, -h / 2 + .04f, w / 2 - .04f, h / 2 - .04f, .22f, .22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.box })
            return
        }
        val l = Line(pts)
        fun trace(color: Int, width: Float, up: Float) {
            val p = Path(); val n = 180
            for (i in 0..n) { val at = l.length * i / n; val (x, y) = l.point(at); val a = l.angle(at, .4f) * PI.toFloat() / 180; val px = x + sin(a) * up; val py = y - cos(a) * up; if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
            if (l.closed) p.close()
            c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND })
        }
        s.box?.let { trace(it, 1.5f, s.lift + .33f) }
        s.rail?.let { trace(it, .07f, 0f) }
    }

    /** Vẽ một loại nét (bóng, viền hoặc ruột) cho một chữ cái có chân ở gốc tọa độ, chữ canh giữa. */
    private fun passes(s: TextSpec, size: Float, b: Block): List<Paint> {
        val p = pen(s, size).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0f }
        val out = ArrayList<Paint>()
        if (s.shadow > 0f) for (r in floatArrayOf(.32f, .12f)) out += Paint(p).apply {
            color = s.shadowColor; maskFilter = BlurMaskFilter(size * r * s.shadow + 1f, BlurMaskFilter.Blur.NORMAL)
            if (s.strokeWidth > 0f) { style = Paint.Style.FILL_AND_STROKE; strokeWidth = size * s.strokeWidth; strokeJoin = Paint.Join.ROUND }
        }
        if (s.strokeWidth > 0f) out += Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = size * s.strokeWidth; strokeJoin = Paint.Join.ROUND; color = s.stroke }
        out += Paint(p).also { fill(it, s, b.ascent * size, (b.ascent + b.lineH) * size) }
        return out
    }

    /** Chữ uốn theo nét, trạng thái đứng yên. */
    private fun bent(s: TextSpec, size: Float, maxSide: Int): Bitmap {
        val (w, h) = measure(s); val k = min(1f, maxSide / (max(w, h) * size)); val em = size * k
        val out = Bitmap.createBitmap(ceil(w * em).toInt().coerceAtLeast(1), ceil(h * em).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.translate(w * em / 2, h * em / 2)
        c.save(); c.scale(em, em); under(c, s, w, h); c.restore()
        val b = block(s); val at = arrange(s, b, null)
        for (p in passes(s, em, b)) b.text.forEachIndexed { i, t ->
            c.save(); c.translate(at[i * 5] * em, at[i * 5 + 1] * em); c.rotate(at[i * 5 + 2]); c.scale(at[i * 5 + 3], at[i * 5 + 3])
            c.drawText(t, 0f, 0f, p); c.restore()
        }
        return out
    }

    /**
     * Bảng chữ cái để GPU ghép từng chữ. [cells]: mỗi ô là vị trí trong ảnh theo pixel; chân chữ cách mép trái
     * nửa ô và cách mép trên [base]. Ô số `lượt * số chữ khác nhau + thứ tự chữ`.
     */
    class Atlas(val bmp: Bitmap, val em: Float, val index: Map<String, Int>, val cells: List<RectF>, val base: Float, val passes: Int)

    fun atlas(spec: TextSpec, em0: Float, block: Block): Atlas {
        val s = spec.plain; val index = LinkedHashMap<String, Int>(); val wide = ArrayList<Float>()
        block.text.forEachIndexed { i, t -> if (t.isNotBlank() && t !in index) { index[t] = index.size; wide += block.w[i] } }
        val m = pad(s.copy(box = null)) + .22f
        var em = min(em0, 400f)
        while (true) {
            val ps = passes(s, em, block); val h = ceil((block.lineH / s.lineGap + m * 2) * em)
            val cells = ArrayList<RectF>(); var x = 0f; var y = 0f
            for (n in ps.indices) for (w in wide) { val cw = ceil((w + m * 2) * em); if (x + cw > SIDE) { x = 0f; y += h }; cells += RectF(x, y, x + cw, y + h); x += cw }
            if (y + h > SIDE && em > 12f) { em *= .8f; continue }
            val out = Bitmap.createBitmap(SIDE, (y + h).toInt().coerceIn(1, SIDE), Bitmap.Config.ARGB_8888); val c = Canvas(out)
            val base = (m - block.ascent) * em
            ps.forEachIndexed { n, p -> index.forEach { (t, i) -> val r = cells[n * index.size + i]; c.save(); c.clipRect(r); c.translate(r.centerX(), r.top + base); c.drawText(t, 0f, 0f, p); c.restore() } }
            return Atlas(out, em, index, cells, base, ps.size)
        }
    }

    private fun text(s: TextSpec, size: Float, maxSide: Int): Bitmap {
        val p = pen(s, size)
        val lines = s.text.ifEmpty { " " }.split('\n')
        val fm = p.fontMetrics
        val lh = (fm.descent - fm.ascent) * s.lineGap
        val widths = lines.map { p.measureText(it) }
        val tw = max(widths.max(), size * .3f)
        val pad = size * pad(s)
        val k = min(1f, maxSide / max(tw + pad * 2, lh * lines.size + pad * 2))
        val w = ceil((tw + pad * 2) * k).toInt().coerceAtLeast(1)
        val h = ceil((lh * lines.size + pad * 2) * k).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(k, k)
        if (s.box != null) {
            val m = size * .04f
            c.drawRoundRect(m, m, tw + pad * 2 - m, lh * lines.size + pad * 2 - m, size * .22f, size * .22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.box })
        }
        fun each(q: Paint) = lines.forEachIndexed { i, t ->
            val x = pad + when (s.align) { 0 -> 0f; 2 -> tw - widths[i]; else -> (tw - widths[i]) / 2 }
            c.drawText(t, x, pad - fm.ascent + lh * i, q)
        }
        val stroked = s.strokeWidth > 0f
        if (s.shadow > 0f) {
            val q = Paint(p).apply { color = s.shadowColor }
            if (stroked) { q.style = Paint.Style.FILL_AND_STROKE; q.strokeWidth = size * s.strokeWidth; q.strokeJoin = Paint.Join.ROUND }
            for (r in floatArrayOf(.32f, .12f)) { q.maskFilter = BlurMaskFilter(size * r * s.shadow + 1f, BlurMaskFilter.Blur.NORMAL); each(q) }
        }
        if (stroked) each(Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = size * s.strokeWidth; strokeJoin = Paint.Join.ROUND; color = s.stroke })
        fill(p, s, pad, pad + lh * lines.size)
        each(p)
        return out
    }

    private fun fill(p: Paint, s: TextSpec, top: Float, bottom: Float) {
        p.color = s.color
        if (s.color2 != null) p.shader = LinearGradient(0f, top, 0f, bottom, s.color, s.color2, Shader.TileMode.CLAMP)
    }

    private fun shape(s: TextSpec, kind: Shape, side0: Float, maxSide: Int): Bitmap {
        val side = min(side0, maxSide * .7f)
        val pad = side * (.06f + s.strokeWidth * .2f + s.shadow * .15f)
        val hgt = if (kind == Shape.LINE || kind == Shape.ARROW) side * .3f else side
        val w = ceil(side + pad * 2).toInt()
        val h = ceil(hgt + pad * 2).toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.translate(pad, pad)
        val path = shapePath(kind, side, hgt)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (s.shadow > 0f) c.drawPath(path, Paint(p).apply { color = s.shadowColor; maskFilter = BlurMaskFilter(side * .09f * s.shadow + 1f, BlurMaskFilter.Blur.NORMAL) })
        fill(p, s, 0f, hgt)
        c.drawPath(path, p)
        if (s.strokeWidth > 0f) c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = side * s.strokeWidth * .3f; strokeJoin = Paint.Join.ROUND; color = s.stroke })
        return out
    }

    companion object {
        private const val SIDE = 2048
        fun shapePath(k: Shape, w: Float, h: Float): Path = Path().apply {
            when (k) {
                Shape.RECT -> addRect(0f, 0f, w, h, Path.Direction.CW)
                Shape.ROUND -> addRoundRect(0f, 0f, w, h, w * .18f, w * .18f, Path.Direction.CW)
                Shape.CIRCLE -> addOval(0f, 0f, w, h, Path.Direction.CW)
                Shape.RING -> { addOval(0f, 0f, w, h, Path.Direction.CW); addOval(w * .1f, h * .1f, w * .9f, h * .9f, Path.Direction.CCW) }
                Shape.TRIANGLE -> { moveTo(w / 2, 0f); lineTo(w, h); lineTo(0f, h); close() }
                Shape.LINE -> addRoundRect(0f, h * .42f, w, h * .58f, h, h, Path.Direction.CW)
                Shape.ARROW -> {
                    moveTo(0f, h * .4f); lineTo(w * .74f, h * .4f); lineTo(w * .74f, 0f); lineTo(w, h * .5f)
                    lineTo(w * .74f, h); lineTo(w * .74f, h * .6f); lineTo(0f, h * .6f); close()
                }
                Shape.HEART -> {
                    moveTo(w / 2, h * .95f); cubicTo(-w * .35f, h * .42f, w * .12f, -h * .2f, w / 2, h * .22f)
                    cubicTo(w * .88f, -h * .2f, w * 1.35f, h * .42f, w / 2, h * .95f); close()
                }
                Shape.STAR -> {
                    for (i in 0 until 10) {
                        val r = if (i % 2 == 0) .5f else .21f
                        val a = Math.PI * i / 5 - Math.PI / 2
                        val x = w * (.5f + r * cos(a).toFloat()); val y = h * (.52f + r * sin(a).toFloat())
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                Shape.BUBBLE -> {
                    addRoundRect(0f, 0f, w, h * .76f, w * .2f, w * .2f, Path.Direction.CW)
                    op(Path().apply { moveTo(w * .22f, h * .7f); lineTo(w * .16f, h); lineTo(w * .46f, h * .7f); close() }, Path.Op.UNION)
                }
            }
        }
        private val FONT_RES = mapOf(
            "bevietnam_regular" to vn.xuong.app.R.font.bevietnam_regular, "bevietnam_medium" to vn.xuong.app.R.font.bevietnam_medium,
            "bevietnam_bold" to vn.xuong.app.R.font.bevietnam_bold, "bevietnam_black" to vn.xuong.app.R.font.bevietnam_black,
            "anton" to vn.xuong.app.R.font.anton, "bungee" to vn.xuong.app.R.font.bungee, "lobster" to vn.xuong.app.R.font.lobster,
            "pacifico" to vn.xuong.app.R.font.pacifico, "dancing" to vn.xuong.app.R.font.dancing, "playfair" to vn.xuong.app.R.font.playfair,
            "charm" to vn.xuong.app.R.font.charm, "patrick" to vn.xuong.app.R.font.patrick, "vt323" to vn.xuong.app.R.font.vt323,
        )
        @Volatile private var inst: SpecDraw? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: SpecDraw(ctx.applicationContext).also { inst = it } }
    }
}
