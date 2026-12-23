package vn.xuong.app.core

import android.content.Context
import android.graphics.*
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

    fun render(s: TextSpec, em: Float, maxSide: Int = 4096): Bitmap {
        val size = min(em, 900f)
        return if (s.shape != null) shape(s, s.shape, size * 3f, maxSide) else text(s, size, maxSide)
    }

    private fun text(s: TextSpec, size: Float, maxSide: Int): Bitmap {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = typeface(s.font); textSize = size; letterSpacing = s.spacing
        }
        val lines = s.text.ifEmpty { " " }.split('\n')
        val fm = p.fontMetrics
        val lh = (fm.descent - fm.ascent) * s.lineGap
        val widths = lines.map { p.measureText(it) }
        val tw = max(widths.max(), size * .3f)
        val pad = size * (.18f + s.strokeWidth * .5f + s.shadow * .45f + if (s.box != null) .18f else 0f)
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
