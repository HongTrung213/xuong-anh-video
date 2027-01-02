package vn.xuong.app.photo

import android.content.Context
import android.graphics.*
import android.util.LruCache
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.xuong.app.core.SpecDraw
import vn.xuong.app.core.TextSpec
import vn.xuong.app.gl.Offscreen
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun strokePath(p: List<Float>) = Path().apply {
    if (p.size < 2) return@apply
    moveTo(p[0], p[1])
    if (p.size == 2) { lineTo(p[0] + .1f, p[1]); return@apply }
    for (i in 2 until p.size step 2) {
        val mx = (p[i - 2] + p[i]) / 2; val my = (p[i - 1] + p[i + 1]) / 2
        quadTo(p[i - 2], p[i - 1], mx, my)
    }
    lineTo(p[p.size - 2], p[p.size - 1])
}

fun strokePaint(s: Stroke, color: Int = s.color) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    strokeWidth = s.size * (1f - s.soft * .5f); this.color = color; alpha = (Color.alpha(color) * s.opacity).roundToInt()
    if (s.soft > .02f) maskFilter = BlurMaskFilter(max(.5f, s.size * s.soft * .3f), BlurMaskFilter.Blur.NORMAL)
}

/**
 * Chỉ giữ phần hình nằm dưới những gì [mask] vẽ. Phải qua một lớp riêng: vẽ thẳng bằng DST_IN thì
 * Skia chỉ động tới các điểm được phủ, phần ngoài mặt nạ vẫn còn nguyên.
 */
fun keepInside(c: Canvas, mask: (Canvas) -> Unit) {
    c.saveLayer(null, Paint().apply { blendMode = BlendMode.DST_IN })
    mask(c)
    c.restore()
}

/** Ghép các layer thành một ảnh. Khi xem trước dùng bản thu nhỏ, khi lưu dùng ảnh gốc. */
class DocRender(ctx: Context) {
    private val gl = Offscreen.get(ctx)
    private val specs = SpecDraw.get(ctx)
    private val sizes = LruCache<TextSpec, PointF>(200)
    private val proxies = object : LruCache<String, Bitmap>(90_000) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount / 1024 }
    private val done = HashMap<String, Pair<Any, Bitmap>>()

    fun natural(l: Layer): PointF {
        l.pix?.let { return PointF(it.bmp.width.toFloat(), it.bmp.height.toFloat()) }
        val s = l.spec ?: return PointF(1f, 1f)
        val u = synchronized(sizes) { sizes[s] } ?: specs.measure(s).let { PointF(it.first, it.second) }.also { synchronized(sizes) { sizes.put(s, it) } }
        return PointF(u.x * l.em, u.y * l.em)
    }

    private fun proxy(p: Pix, full: Boolean): Bitmap {
        val m = max(p.bmp.width, p.bmp.height)
        if (full || m <= PROXY) return p.bmp
        return proxies[p.id] ?: run {
            val k = PROXY.toFloat() / m
            Bitmap.createScaledBitmap(p.bmp, max(1, (p.bmp.width * k).roundToInt()), max(1, (p.bmp.height * k).roundToInt()), true).also { proxies.put(p.id, it) }
        }
    }

    /** Vùng chỉnh: lấy ảnh gốc đã chỉnh xong, chỉnh thêm lần nữa rồi chỉ giữ phần trong vùng. */
    private suspend fun spot(l: Layer, src: Bitmap, full: Boolean): Bitmap {
        val key = listOf(src, l.mask?.id, l.grade, l.fx)
        if (!full) done[l.id]?.let { if (it.first == key) return it.second }
        val b = if (l.grade.isNeutral && l.fx.isEmpty()) src else gl.process(src, l.grade, l.fx)
        val c = b.copy(Bitmap.Config.ARGB_8888, true).apply { setHasAlpha(true) }
        l.mask?.let { m -> keepInside(Canvas(c)) { it.drawBitmap(m.bmp, null, Rect(0, 0, c.width, c.height), Paint(Paint.FILTER_BITMAP_FLAG)) } }
        if (!full) done[l.id] = key to c
        return c
    }

    private suspend fun bitmap(l: Layer, scale: Float, full: Boolean): Bitmap {
        val emPx = if (l.spec != null) ((l.em * l.at.scale * scale) / 8f).roundToInt().coerceIn(2, if (full) 200 else 60) * 8f else 0f
        val key = listOf(l.pix?.id, l.mask?.id, l.spec, emPx, l.grade, l.fx)
        if (!full) done[l.id]?.let { if (it.first == key) return it.second }
        var b = l.pix?.let { proxy(it, full) } ?: specs.render(l.spec!!, emPx)
        l.mask?.let { m ->
            val c = b.copy(Bitmap.Config.ARGB_8888, true)
            c.setHasAlpha(true)
            keepInside(Canvas(c)) { it.drawBitmap(m.bmp, null, Rect(0, 0, c.width, c.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
            b = c
        }
        if (!l.grade.isNeutral || l.fx.isNotEmpty()) b = gl.process(b, l.grade, l.fx)
        if (!full) done[l.id] = key to b
        return b
    }

    private val lock = Mutex()

    suspend fun draw(doc: Doc, out: Bitmap, live: Stroke? = null, full: Boolean = false) = lock.withLock {
        val k = out.width / doc.w.toFloat()
        val c = Canvas(out)
        out.eraseColor(doc.bg)
        if (!full) done.keys.retainAll(doc.layers.map { it.id }.toSet())
        val roots = doc.layers.mapNotNull { it.region?.from }.toSet()
        val ready = HashMap<String, Bitmap>()
        for (l in doc.layers) {
            if (!l.visible || l.opacity <= 0f) continue
            val from = l.region?.let { r -> doc.layer(r.from) }
            if (l.region != null && (from == null || !from.visible || l.grade.isNeutral && l.fx.isEmpty() && live?.layerId != l.id)) continue
            val b = if (from != null) spot(l, ready[from.id] ?: bitmap(from, k, full).also { ready[from.id] = it }, full) else bitmap(l, k, full)
            if (l.id in roots) ready[l.id] = b
            val n = natural(l)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = (l.opacity * (from?.opacity ?: 1f) * 255).roundToInt(); blendMode = l.blend.mode }
            val s = live?.takeIf { it.layerId == l.id }
            c.save()
            c.scale(k, k)
            c.translate(l.at.cx, l.at.cy); c.rotate(l.at.rot)
            c.scale(l.at.scale * if (l.at.flipX) -1 else 1, l.at.scale * if (l.at.flipY) -1 else 1)
            c.translate(-n.x / 2, -n.y / 2)
            val dst = RectF(0f, 0f, n.x, n.y)
            if (s != null && (s.kind == StrokeKind.ERASE || s.kind == StrokeKind.PAINT)) {
                c.saveLayer(null, paint)
                c.drawBitmap(b, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                c.drawPath(strokePath(s.pts), strokePaint(s, if (s.kind == StrokeKind.ERASE) Color.BLACK else s.color).apply { if (s.kind == StrokeKind.ERASE) blendMode = BlendMode.DST_OUT })
                c.restore()
            } else {
                c.drawBitmap(b, null, dst, paint)
                if (s != null) c.drawPath(strokePath(s.pts), strokePaint(s, if (s.kind == StrokeKind.REMOVE) 0x99FF3B30.toInt() else 0x8835D08A.toInt()))
            }
            c.restore()
        }
    }

    suspend fun full(doc: Doc): Bitmap = Bitmap.createBitmap(doc.w, doc.h, Bitmap.Config.ARGB_8888).also { draw(doc, it, full = true) }

    suspend fun small(doc: Doc, side: Int): Bitmap {
        val k = min(1f, side / max(doc.w, doc.h).toFloat())
        return Bitmap.createBitmap(max(1, (doc.w * k).roundToInt()), max(1, (doc.h * k).roundToInt()), Bitmap.Config.ARGB_8888).also { draw(doc, it) }
    }

    companion object { const val PROXY = 1280 }
}
