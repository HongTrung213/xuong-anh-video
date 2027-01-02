package vn.xuong.app

import android.app.Application
import android.graphics.*
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.xuong.app.ai.*
import vn.xuong.app.core.Projects
import vn.xuong.app.photo.*
import vn.xuong.app.photo.Region
import java.io.File

/** Khung ảnh, vùng chỉnh, chỉnh mặt và gợi ý bố cục. Ảnh kết quả nằm trong app/build/ai. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilmTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val dir = File(System.getProperty("ket.qua")!!).apply { mkdirs() }
    private fun img(n: String) = BitmapFactory.decodeFile("src/androidTest/assets/$n")!!.copy(Bitmap.Config.ARGB_8888, false)
    private fun sheet(name: String, all: List<Bitmap>, cols: Int, cell: Int) { val o = Bitmap.createBitmap(cols * cell, (all.size + cols - 1) / cols * cell, Bitmap.Config.ARGB_8888); val c = Canvas(o); c.drawColor(0xFF64718F.toInt())
        all.forEachIndexed { i, b -> val k = minOf((cell - 8f) / b.width, (cell - 8f) / b.height); val x = i % cols * cell + 4f; val y = i / cols * cell + 4f; c.drawBitmap(b, null, RectF(x, y, x + b.width * k, y + b.height * k), Paint(2)) }
        File(dir, "$name.jpg").outputStream().use { o.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    private fun doc(w: Int, h: Int): Doc { val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF5A8CC8.toInt()) }; return Doc(w, h, 0, listOf(Layer("Ảnh gốc", Place(w / 2f, h / 2f), Pix(b), locked = true))) }

    @Test fun `khung lồng, đổi, dời và bỏ`() {
        for ((w, h) in listOf(900 to 600, 600 to 900, 500 to 500)) {
            val first = doc(w, h); var d = first
            for (f in Frames.all) {
                d = Frames.put(d, f); val u = d.layers.last().frame!!; assertEquals(2, d.layers.size); assertEquals(f.name, u.name)
                val p = d.layers.last().pix!!.bmp; assertEquals("ô giữa phải trống", 0, p.getPixel(p.width / 2, p.height / 2) ushr 24); assertEquals(255, p.getPixel(1, 1) ushr 24)
                fun covered(x: Doc) { val a = x.layers[0].at; assertTrue("${f.name} hở ô", a.cx - w / 2f <= u.left + .6f && a.cx + w / 2f >= u.right - .6f && a.cy - h / 2f <= u.top + .6f && a.cy + h / 2f >= u.bottom - .6f) }
                covered(d); val m = Frames.shift(d, 5000f, -5000f); covered(m); assertEquals(first, Frames.clear(m)); d = m
            }
            assertEquals(first, Frames.clear(d))
            // Quay cả khung rồi mới bỏ: vẫn về được phần ảnh
            val t = Frames.clear(Frames.put(first, Frames.all[9]).turn()); assertEquals(1, t.layers.size); assertTrue("${t.w}x${t.h}", kotlin.math.abs(t.w - h) < 6 && kotlin.math.abs(t.h - w) < 6)
        }
        val a = img("astronaut.png"); val b = img("coffee.png")
        fun flat(p: Bitmap, f: FrameDef): Bitmap { val d = Frames.put(Doc(p.width, p.height, 0, listOf(Layer("a", Place(p.width / 2f, p.height / 2f), Pix(p)))), f); val o = Bitmap.createBitmap(d.w, d.h, Bitmap.Config.ARGB_8888); val c = Canvas(o); for (l in d.layers) { val q = l.pix!!.bmp; val s = l.at.scale; c.drawBitmap(q, null, RectF(l.at.cx - q.width * s / 2, l.at.cy - q.height * s / 2, l.at.cx + q.width * s / 2, l.at.cy + q.height * s / 2), Paint(2)) }; return o }
        val tall = Bitmap.createBitmap(a, 90, 0, 300, 450)
        sheet("khung", Frames.all.map { flat(b, it) } + Frames.all.drop(9).map { flat(tall, it) } + Frames.all.take(3).map { Frames.preview(it, a) }, 6, 400)
    }

    @Test fun `vùng chỉnh phủ đúng chỗ và đi theo ảnh gốc`() {
        fun at(m: Pix, x: Float, y: Float): Int { val b = m.bmp; val buf = java.nio.ByteBuffer.allocate(b.rowBytes * b.height); b.copyPixelsToBuffer(buf); return buf.get((y * b.height).toInt() * b.rowBytes + (x * b.width).toInt()).toInt() and 255 }
        val r = Region(Region.Kind.ROUND, "a"); val m = r.mask(1500, 1000); assertTrue(at(m, .5f, .5f) > 252); assertEquals(0, at(m, .02f, .5f)); assertTrue(at(m, .5f + .35f * .72f * 2 / 3, .5f) in 60..230)
        val n = r.copy(flip = true).mask(1500, 1000); assertTrue(at(n, .5f, .5f) < 3 && at(n, .02f, .5f) == 255)
        val b = Region(Region.Kind.BAND, "a"); val q = b.mask(600, 900); assertTrue(at(q, .5f, .05f) == 255 && at(q, .5f, .95f) == 0)
        val side = b.copy(turn = 90f, y = .5f).mask(600, 900); assertTrue(at(side, .03f, .5f) < 5 && at(side, .97f, .5f) > 250)
        val base = doc(300, 200); val l = base.layers[0]; val d = base.copy(layers = base.layers + Layer("v", l.at, l.pix, mask = m, region = Region(Region.Kind.ROUND, l.id)))
        val moved = d.update(l.id) { it.copy(at = it.at.copy(cx = 10f), pix = Pix(l.pix!!.bmp)) }.synced(); assertEquals(moved.layers[0].at, moved.layers[1].at); assertEquals(moved.layers[0].pix, moved.layers[1].pix)
        assertEquals(0, d.copy(layers = d.layers.drop(1)).synced().layers.size)
        val s = Projects(ctx); val f = Frames.put(d, Frames.all[0]); s.savePhoto("t", f, null); val g = s.loadPhoto("t"); assertEquals(f, g); assertSame(g.layers[0].pix, g.layers[1].pix)
    }

    @Test fun `chỉnh mặt giữ nguyên phần ngoài`() {
        val a = img("astronaut.png"); val f = Brain.use(ctx) { Vision.faces(it, a) }; fun face(x: Bitmap) = Bitmap.createBitmap(x, 120, 10, 210, 210)
        fun on(t: Touch?) = Beauty.apply(a, f, List(9) { if (t == null || it == t.ordinal) 1f else 0f })
        val all = Touch.entries.map(::on) + on(null)
        for ((i, b) in all.withIndex()) { assertFalse("$i không đổi gì", b.sameAs(a)); for (y in listOf(300, 400, 500)) for (x in listOf(20, 250, 490)) assertEquals("$i lan ra ngoài", a.getPixel(x, y), b.getPixel(x, y)) }
        sheet("mat", listOf(face(a)) + all.map(::face), 4, 420)
        // Bật hết một lúc ảnh vẫn không gấp nếp
        val x = FaceAxes.of(f[0], 512, 512)!!; val t = List(9) { 1f }
        for (j in 0 until 300) for (i in 60 until 400) { x.source(i.toFloat(), j.toFloat(), t); val sx = x.sx; val sy = x.sy; x.source(i + 1f, j.toFloat(), t); assertTrue(x.sx > sx); x.source(i.toFloat(), j + 1f, t); assertTrue(x.sy > sy) }
    }

    @Test fun `gợi ý bố cục giữ được khuôn mặt`() {
        val (k, c) = Brain.use(ctx) { Vision.keep(it, img("astronaut.png")) to Vision.keep(it, img("coffee.png")) }
        assertEquals(1f, k.weight, 0f); assertTrue("${k.cx} ${k.cy}", k.cx in .35f.. .55f && k.cy in .15f.. .4f); assertTrue("${c.l} ${c.t} ${c.r} ${c.b}", c.weight < 1f && c.cx in .3f.. .7f)
        val mid = Keep(.3f, .3f, .7f, .7f, .35f); val face = Keep(.05f, .15f, .35f, .65f, 1f)
        for (n in 2..Collage.MAX) { val ls = Collage.layouts(n); val v = Arrange.ideas(List(n) { (if (it % 2 == 0) .66f else 1.5f) to if (it == 1) face else mid }, ls, .8f); assertEquals(ls.size, v.size); v.forEach { assertEquals((0 until n).toList(), it.order.sorted()) } }
        val ls = Collage.layouts(3); val best = Arrange.ideas(listOf(.66f to mid, 1.5f to face, .66f to mid), ls, 1f)[0]; val i = best.order.indexOf(1)
        assertTrue("ảnh ngang phải vào ô ngang nhất", (0..2).all { it == i || ls[best.layout][it].run { w / h } <= ls[best.layout][i].run { w / h } + 1e-3f })
        assertEquals(0 to 0, Collage.corner(100, 50, 60, 50, 0f to .5f)); assertEquals(40 to 0, Collage.corner(100, 50, 60, 50, 1f to .5f)); assertEquals(20 to 0, Collage.corner(100, 50, 60, 50, null))
    }
}
