package vn.xuong.app.photo

import android.graphics.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Các thao tác trên điểm ảnh. Chạy ở luồng nền. */
object Ops {
    const val MASK = 2048

    fun paint(p: Pix, s: Stroke): Pix {
        val b = p.bmp.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(b).drawPath(strokePath(s.pts), strokePaint(s))
        return Pix(b)
    }

    fun freshMask(p: Pix, value: Int = 255): Bitmap {
        val k = min(1f, MASK / max(p.bmp.width, p.bmp.height).toFloat())
        return Bitmap.createBitmap(max(1, (p.bmp.width * k).roundToInt()), max(1, (p.bmp.height * k).roundToInt()), Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(value, 0, 0, 0)) }
    }

    fun maskStroke(p: Pix, mask: Pix?, s: Stroke): Pix {
        val m = mask?.bmp?.copy(Bitmap.Config.ALPHA_8, true) ?: freshMask(p)
        val c = Canvas(m)
        c.scale(m.width / p.bmp.width.toFloat(), m.height / p.bmp.height.toFloat())
        c.drawPath(strokePath(s.pts), strokePaint(s, Color.BLACK).apply { blendMode = if (s.kind == StrokeKind.ERASE) BlendMode.DST_OUT else BlendMode.SRC_OVER })
        return Pix(m)
    }

    /** Xóa vùng màu liền nhau quanh điểm chạm, như đũa thần. */
    fun wand(p: Pix, mask: Pix?, x: Float, y: Float, tol: Float): Pix {
        val m = mask?.bmp?.copy(Bitmap.Config.ALPHA_8, true) ?: freshMask(p)
        val w = m.width; val h = m.height
        val small = Bitmap.createScaledBitmap(p.bmp, w, h, true)
        val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
        val sx = (x * w / p.bmp.width).toInt().coerceIn(0, w - 1); val sy = (y * h / p.bmp.height).toInt().coerceIn(0, h - 1)
        val hit = flood(px, w, h, sx, sy, tol)
        val sel = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (i in px.indices) px[i] = if (hit[i]) -0x1000000 else 0
        sel.setPixels(px, 0, w, 0, 0, w, h)
        Canvas(m).apply {
            drawBitmap(sel, 0f, 0f, Paint().apply { blendMode = BlendMode.DST_OUT })
            drawBitmap(sel.extractAlpha(), 0f, 0f, Paint().apply { blendMode = BlendMode.DST_OUT; maskFilter = BlurMaskFilter(max(1f, w / 900f), BlurMaskFilter.Blur.NORMAL) })
        }
        return Pix(m)
    }

    fun flood(px: IntArray, w: Int, h: Int, sx: Int, sy: Int, tol: Float): BooleanArray {
        val seen = BooleanArray(w * h)
        val c0 = px[sy * w + sx]
        val lim = tol * 255 * 1.6f
        fun near(c: Int) = max(abs((c shr 16 and 255) - (c0 shr 16 and 255)), max(abs((c shr 8 and 255) - (c0 shr 8 and 255)), abs((c and 255) - (c0 and 255)))) <= lim
        val stack = IntArray(w * h); var n = 0
        stack[n++] = sy * w + sx; seen[stack[0]] = true
        while (n > 0) {
            val i = stack[--n]; val x = i % w
            fun go(j: Int) { if (!seen[j] && near(px[j])) { seen[j] = true; stack[n++] = j } }
            if (x > 0) go(i - 1); if (x < w - 1) go(i + 1); if (i >= w) go(i - w); if (i < w * (h - 1)) go(i + w)
        }
        return seen
    }

    fun invert(p: Pix, mask: Pix?): Pix {
        val m = freshMask(p)
        if (mask != null) Canvas(m).drawBitmap(mask.bmp, null, Rect(0, 0, m.width, m.height), Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.DST_OUT })
        return Pix(m)
    }

    /** Tìm người trong ảnh, giữ người và ẩn nền. Trả về null nếu không thấy ai. */
    fun cutPerson(p: Pix): Pix? {
        val k = min(1f, 1024f / max(p.bmp.width, p.bmp.height))
        val small = Bitmap.createScaledBitmap(p.bmp, max(1, (p.bmp.width * k).roundToInt()), max(1, (p.bmp.height * k).roundToInt()), true).copy(Bitmap.Config.ARGB_8888, false)
        val seg = Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        try {
            val r = Tasks.await(seg.process(InputImage.fromBitmap(small, 0)))
            val w = r.width; val h = r.height
            val buf = r.buffer.apply { rewind() }
            val px = IntArray(w * h)
            var sum = 0f
            for (i in px.indices) { val a = ((buf.getFloat() - .35f) / .4f).coerceIn(0f, 1f); sum += a; px[i] = (a * 255).toInt() shl 24 }
            if (sum < w * h * .01f) return null
            val a = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) }
            val m = freshMask(p, 0)
            Canvas(m).drawBitmap(a, null, Rect(0, 0, m.width, m.height), Paint(Paint.FILTER_BITMAP_FLAG))
            return Pix(m)
        } finally { seg.close() }
    }

    /** Xóa vật thể dưới nét cọ và lấp lại bằng phần xung quanh. */
    fun remove(p: Pix, s: Stroke): Pix {
        val path = strokePath(s.pts)
        val b = RectF().also { path.computeBounds(it, true) }
        b.inset(-s.size / 2, -s.size / 2)
        val grow = max(b.width(), b.height()) * .8f + 24
        val r = Rect(max(0, (b.left - grow).toInt()), max(0, (b.top - grow).toInt()), min(p.bmp.width, ceil(b.right + grow).toInt()), min(p.bmp.height, ceil(b.bottom + grow).toInt()))
        if (r.width() < 16 || r.height() < 16) return p
        val k = min(1f, 460f / max(r.width(), r.height()))
        val w = max(16, (r.width() * k).roundToInt()); val h = max(16, (r.height() * k).roundToInt())
        val part = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(part).drawBitmap(p.bmp, r, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        val mk = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val solid = Stroke(StrokeKind.REMOVE, "", Color.BLACK, s.size * 1.06f, 0f, 1f, s.pts)
        Canvas(mk).apply { scale(w / r.width().toFloat(), h / r.height().toFloat()); translate(-r.left.toFloat(), -r.top.toFloat()); drawPath(path, strokePaint(solid)) }
        val px = IntArray(w * h).also { part.getPixels(it, 0, w, 0, 0, w, h) }
        val mp = IntArray(w * h).also { mk.getPixels(it, 0, w, 0, 0, w, h) }
        Inpaint.fill(px, BooleanArray(w * h) { mp[it] ushr 24 > 40 }, w, h)
        for (i in px.indices) if (mp[i] ushr 24 <= 40) px[i] = px[i] or -0x1000000
        part.setPixels(px, 0, w, 0, 0, w, h)
        val out = p.bmp.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        c.saveLayer(RectF(r), null)
        c.drawBitmap(part, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
        keepInside(c) { it.drawPath(path, strokePaint(solid).apply { maskFilter = BlurMaskFilter(max(1f, s.size * .04f), BlurMaskFilter.Blur.NORMAL) }) }
        c.restore()
        return Pix(out)
    }
}
