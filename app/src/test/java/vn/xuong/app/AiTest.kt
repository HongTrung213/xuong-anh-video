package vn.xuong.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.xuong.app.ai.*
import vn.xuong.app.core.Adj
import vn.xuong.app.photo.*
import java.io.File

/** Chạy mô hình thật trên ảnh thật, ngay trên máy tính. Ảnh kết quả nằm trong app/build/ai để xem bằng mắt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val dir = File(System.getProperty("ket.qua")!!).apply { mkdirs() }
    private fun img(n: String) = BitmapFactory.decodeFile("src/androidTest/assets/$n")!!.copy(Bitmap.Config.ARGB_8888, false)
    private fun side(name: String, vararg b: Bitmap) { val h = 420; val w = b.map { it.width * h / it.height }; val o = Bitmap.createBitmap(w.sum(), h, Bitmap.Config.ARGB_8888); val c = Canvas(o); c.drawColor(0xFF20C060.toInt()); var x = 0
        b.forEachIndexed { i, q -> c.drawBitmap(q, null, Rect(x, 0, x + w[i], h), Paint(2)); x += w[i] }; File(dir, "$name.jpg").outputStream().use { o.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    /** Đặt phần được giữ lên nền xanh. Đọc thẳng từng byte của mặt nạ để không phụ thuộc cách vẽ. */
    private fun cut(p: Pix, m: Pix): Bitmap {
        val w = m.bmp.width; val h = m.bmp.height; val buf = java.nio.ByteBuffer.allocate(m.bmp.rowBytes * h); m.bmp.copyPixelsToBuffer(buf)
        val px = p.bmp.shrink(w, h).pixels(); var kept = 0
        for (i in px.indices) { val a = buf.get(i / w * m.bmp.rowBytes + i % w).toInt() and 255; if (a > 127) kept++; val c = px[i]; fun q(s: Int, g: Int) = (((c shr s and 255) * a + g * (255 - a)) / 255) shl s
            px[i] = -0x1000000 or q(16, 32) or q(8, 192) or q(0, 96) }
        val share = kept / px.size.toFloat(); println("giữ $share"); assertTrue("giữ $share", share in .1f.. .8f)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
    /** Áp các thanh chỉnh màu bằng đúng công thức dùng khi dò. */
    private fun graded(b: Bitmap, a: Map<Adj, Float>): Bitmap { val k = listOf(Adj.EXPOSURE, Adj.CONTRAST, Adj.HIGHLIGHT, Adj.SHADOW, Adj.TEMP, Adj.TINT, Adj.SATURATION, Adj.VIBRANCE).map { a[it] ?: 0f }.toFloatArray(); val px = b.pixels(); val o = FloatArray(3)
        for (i in px.indices) { val c = px[i]; Tone.apply(k, (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, o); px[i] = -0x1000000 or ((o[0] * 255).toInt() shl 16) or ((o[1] * 255).toInt() shl 8) or (o[2] * 255).toInt() }
        return Bitmap.createBitmap(px, b.width, b.height, Bitmap.Config.ARGB_8888) }

    @Test fun `tìm mặt và tách nền`() {
        val a = img("astronaut.png"); val b = img("coffee.png")
        val f = Brain.use(ctx) { Vision.faces(it, a) }; assertEquals(1, f.size); assertTrue("mặt ở ${f[0].cx} ${f[0].cy}", f[0].cx in .38f.. .5f && f[0].cy in .15f.. .32f)
        assertTrue(Brain.use(ctx) { Vision.faces(it, b) }.isEmpty())
        side("tach", cut(Pix(a), Ops.cutout(ctx, Pix(a), true)!!), cut(Pix(a), Ops.cutout(ctx, Pix(a), false)!!), cut(Pix(b), Ops.cutout(ctx, Pix(b), false)!!))
        assertNull("ảnh trơn không có người", Ops.cutout(ctx, Pix(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF8090A0.toInt()) }), true))
    }

    @Test fun `gợi ý bố cục giữ trọn khuôn mặt`() {
        val pics = listOf(img("astronaut.png"), img("coffee.png")); val t = System.nanoTime()
        val k = Brain.use(ctx) { ai -> pics.map { it.width / it.height.toFloat() to Vision.keep(ai, it) } }
        println("gợi ý ${(System.nanoTime() - t) / 1_000_000} ms: " + k.joinToString { (o, q) -> "$o [${q.l} ${q.t} ${q.r} ${q.b}] ${q.weight}" })
        val (own, face) = k[0]; assertTrue("mặt", face.cx in .35f.. .55f && face.weight == 1f); assertTrue("tách", k[1].second.cx in .35f.. .65f && k[1].second.weight > .5f)
        val all = Collage.layouts(2); val ideas = Arrange.ideas(k, all, .8f); assertEquals(all.size, ideas.size); assertTrue(ideas.all { it.order.sorted() == listOf(0, 1) })
        // Cách đứng đầu không được cắt phạm vào khuôn mặt
        val best = ideas[0]; val c = all[best.layout][best.order.indexOf(0)]; val r = c.w / c.h * .8f
        val w = if (own > r) r / own else 1f; val h = if (own > r) 1f else own / r
        assertTrue("ô $c chứa đủ mặt", w >= (face.r - face.l) * .9f && h >= (face.b - face.t) * .9f)
    }

    @Test fun `tự chỉnh và mịn da`() {
        val a = img("astronaut.png"); val b = img("coffee.png"); val dark = mapOf(Adj.EXPOSURE to -.8f, Adj.TEMP to -.35f); val ad = graded(a, dark); val bd = graded(b, dark)
        fun auto(x: Bitmap) = Brain.use(ctx) { Vision.tone(ctx, it, x) }.also { println("tone $it") }.let { graded(x, it) }
        side("chinh", ad, auto(ad), a, auto(a)); side("chinh2", bd, auto(bd), b, auto(b))
        val f = Brain.use(ctx) { Vision.faces(it, a) }; fun face(x: Bitmap) = Bitmap.createBitmap(x, 130, 20, 190, 190)
        side("min", face(a), face(Vision.smooth(a, f, .6f)), face(Vision.smooth(a, f, 1f)))
    }

    @Test fun `xóa vật và làm nét`() {
        val b = img("coffee.png"); val a = img("astronaut.png")
        val r = Ops.remove(ctx, Pix(b), Stroke(StrokeKind.REMOVE, "", 0, 90f, 0f, 1f, listOf(412f, 70f, 395f, 150f, 375f, 230f, 365f, 295f)))
        val q = Ops.remove(ctx, Pix(a), Stroke(StrokeKind.REMOVE, "", 0, 120f, 0f, 1f, listOf(420f, 0f, 420f, 100f, 420f, 170f, 420f, 245f)))
        side("xoa", b, r.bmp, a, q.bmp)
        val p = Bitmap.createBitmap(a, 130, 20, 180, 170); var last = 0f; val s = Vision.sharpen(ctx, p, 360, 340) { last = it; true }!!
        assertEquals(1f, last, 0f); side("net", Bitmap.createScaledBitmap(p, 360, 340, true), s); assertNull(Vision.sharpen(ctx, a, 1024, 1024) { false })
    }

    @Test fun `nghe tiếng Việt`() {
        val f = File(System.getProperty("thu").orEmpty(), "long.wav"); assumeTrue("thiếu file giọng nói", f.exists() && System.getProperty("java.library.path").isNotEmpty())
        val raw = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN); raw.position(44); val s = raw.asShortBuffer(); val pcm = FloatArray(s.remaining()) { s.get(it) / 32768f }
        Ear(ctx).use { ear ->
            val talk = ear.speech(pcm, 250); println("nói $talk"); val t = System.nanoTime(); var n = 0
            for (c in Lines.chunks(talk)) for (l in Lines.split(ear.words(pcm, c, talk), 42)) { println("%6d %6d  %s".format(l.startMs, l.endMs, l.text)); n++ }
            println("nghe ${pcm.size / 16000}s trong ${(System.nanoTime() - t) / 1_000_000} ms"); assertTrue(n > 10)
            assertTrue(ear.speech(FloatArray(48000), 250).isEmpty())
        }
    }
}
