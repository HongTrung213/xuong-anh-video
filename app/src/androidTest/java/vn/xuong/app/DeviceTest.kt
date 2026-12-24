package vn.xuong.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import vn.xuong.app.core.*
import vn.xuong.app.gl.Catalog
import vn.xuong.app.gl.Offscreen
import vn.xuong.app.photo.*
import vn.xuong.app.video.*
import java.io.File

/** Chạy trên máy Android thật hoặc ảo. Ảnh kết quả nằm trong files/test để xem bằng mắt. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(ctx.filesDir, "test").apply { mkdirs() }

    private fun asset(n: String): File = File(dir, n).also { f -> InstrumentationRegistry.getInstrumentation().context.assets.open(n).use { i -> f.outputStream().use { i.copyTo(it) } } }
    private fun img(n: String) = BitmapFactory.decodeFile(asset(n).path)!!
    private fun dump(n: String, b: Bitmap) = File(dir, n).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    private fun spread(b: Bitmap): Int { val s = Bitmap.createScaledBitmap(b, 16, 16, true); val v = (0 until 256).map { val c = s.getPixel(it % 16, it / 16); (c and 255) + (c shr 8 and 255) + (c shr 16 and 255) }; return v.max() - v.min() }

    @Test fun everyEffectRuns() = runBlocking {
        val cat = Catalog.get(ctx); val gl = Offscreen.get(ctx)
        val src = Bitmap.createScaledBitmap(img("astronaut.png"), 128, 128, true)
        val sheet = Bitmap.createBitmap(128 * 10, 128 * 10, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); var n = 0
        suspend fun one(name: String, g: Grade, f: List<FxUse>) { val r = gl.process(src, g, f); assertEquals(128, r.width); assertTrue("$name ra ảnh trống", spread(r) > 40); c.drawBitmap(r, n % 10 * 128f, n / 10 * 128f, null); n++ }
        for (e in cat.effects) one(e.id, Grade(), listOf(FxUse(e.id, e.amt)))
        for (l in cat.looks) one(l.id, Grade(look = l.id), emptyList())
        dump("effects.jpg", sheet)
        val same = gl.process(src, Grade(), emptyList())
        assertEquals("không được lật ảnh", src.getPixel(10, 10), same.getPixel(10, 10))
    }

    @Test fun photoDocument() = runBlocking {
        val a = img("astronaut.png"); val b = img("coffee.png")
        val mask = Ops.cutPerson(Pix(a)); assertNotNull("không tách được người", mask)
        val removed = Ops.remove(Pix(a), Stroke(StrokeKind.REMOVE, "", 0, 46f, 0f, 1f, listOf(420f, 30f, 425f, 100f, 430f, 170f, 430f, 230f)))
        dump("removed.jpg", removed.bmp)
        val erased = Ops.maskStroke(Pix(b), null, Stroke(StrokeKind.ERASE, "", 0, 90f, .3f, 1f, listOf(50f, 50f, 500f, 350f)))
        val doc = Doc(800, 900, 0xFF203040.toInt(), listOf(
            Layer("nền", Place(400f, 300f, 1.4f), Pix(b), mask = erased, grade = Grade(look = "teal")),
            Layer("người", Place(400f, 560f, 1.2f, -8f), Pix(a), mask = mask, fx = listOf(FxUse("bloom", .5f))),
            Layer("chữ", Place(400f, 120f, 1f, 5f), spec = textPresets[4].spec.copy(text = "Tiếng Việt đẹp"), em = 90f),
            Layer("tim", Place(680f, 780f, .5f), spec = TextSpec(shape = Shape.HEART, color = 0xFFE8362B.toInt(), stroke = -1, strokeWidth = .2f), em = 100f, opacity = .9f),
            Layer("emoji", Place(120f, 780f), spec = TextSpec("🔥"), em = 100f),
        ))
        val r = DocRender(ctx)
        val full = r.full(doc)
        assertEquals("mặt nạ phải làm lộ nền", 0xFF203040.toInt(), full.getPixel(790, 890))
        val alone = r.full(Doc(512, 512, 0, listOf(Layer("người", Place(256f, 256f), Pix(a), mask = mask))))
        assertTrue("nền sau lưng phải trong suốt", alone.getColor(300, 20).alpha() < .1f && alone.getColor(490, 300).alpha() < .2f); assertTrue("người phải còn", alone.getColor(225, 110).alpha() > .9f)
        dump("doc.jpg", full); dump("doc_small.jpg", r.small(doc, 300))
        val store = Projects.get(ctx)
        store.savePhoto("t1", doc, null)
        val back = store.loadPhoto("t1")
        assertEquals(doc, back)
        fun mid(p: Pix) = p.bmp.getColor(p.bmp.width / 2, p.bmp.height / 2).alpha()
        assertEquals(mid(mask!!), mid(back.layers[1].mask!!), .01f)
        store.list().filter { it.id == "t1" }.forEach(store::delete)
    }

    @Test fun exportSilentClip() = runBlocking {
        val b = Probe.video(ctx, Uri.fromFile(asset("b.mp4")))
        val out = File(dir, "silent.mp4")
        withContext(Dispatchers.Main) { Exporter.run(ctx, Project(clips = listOf(b.copy(outMs = 600))), Exporter.Options(240, 15), out) { Log.i("XuongTest", "tiến độ $it") } }
        assertEquals(240 to 426, Probe.video(ctx, Uri.fromFile(out)).let { it.w to it.h })
    }

    @Test fun exportVideo() = runBlocking {
        val a = Probe.video(ctx, Uri.fromFile(asset("a.mp4"))); val b = Probe.video(ctx, Uri.fromFile(asset("b.mp4")))
        assertTrue(a.audio); assertFalse(b.audio); assertEquals(360, b.w)
        val pic = File(dir, "p.jpg"); img("astronaut.png").let { p -> pic.outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val m = asset("m.mp3")
        val p = Project(Aspect.TALL, listOf(
            a.copy(inMs = 500, outMs = 2500, speed = 2f, volume = .5f, grade = Grade(look = "cyber")),
            b.copy(outMs = 1200, trans = "circle", transMs = 400),
            Clip(Uri.fromFile(pic).toString(), true, 1200, 512, 512, trans = "fade", transMs = 400, fx = listOf(FxUse("snow", .8f)), fit = Fit.BLACK),
        ), listOf(Overlay(spec = textPresets[2].spec.copy(text = "Xin chào Việt Nam"), size = .09f, cy = .8f, startMs = 300, endMs = 3200, anim = Anim.UP), Overlay(image = Uri.fromFile(pic).toString(), size = .06f, cx = .2f, cy = .15f, rot = 20f, endMs = 3400)),
            sounds = listOf(Sound(Uri.fromFile(m).toString(), "nhạc", Probe.audioMs(ctx, Uri.fromFile(m)), volume = .6f, fade = true, loop = true)))
        assertEquals(3400, p.durMs)
        val out = File(dir, "out.mp4")
        val t = System.currentTimeMillis()
        withContext(Dispatchers.Main) { Exporter.run(ctx, p, Exporter.Options(240, 15), out) { Log.i("XuongTest", "tiến độ $it") } }
        Log.i("XuongTest", "xuất ${System.currentTimeMillis() - t} ms, ${out.length()} byte")
        MediaMetadataRetriever().run {
            setDataSource(out.path)
            val ms = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("dài $ms", ms in 3200..3700)
            val f = getFrameAtTime(1_070_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            val px = f.getPixel(225, 330)
            assertTrue("đang chuyển cảnh thì vẫn phải thấy clip trước ở rìa: ${Integer.toHexString(px)}", (px shr 16 and 255) < 110)
            assertEquals("yes", extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            release()
        }
        assertEquals(p, json.decodeFromString(Project.serializer(), json.encodeToString(Project.serializer(), p)))
    }

    /** Nhiều hàng: video xoay dọc, ảnh phông xanh bị xóa phông, hai hàng âm thanh vào lệch nhau. */
    @Test fun exportLayers() = runBlocking {
        val a = Probe.video(ctx, Uri.fromFile(asset("a.mp4"))); val b = Probe.video(ctx, Uri.fromFile(asset("b.mp4")))
        val m = asset("m.mp3"); val ms = Probe.audioMs(ctx, Uri.fromFile(m))
        val green = File(dir, "green.png"); Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).let { g ->
            Canvas(g).apply { drawColor(0xFF00C040.toInt()); drawRect(70f, 70f, 130f, 130f, android.graphics.Paint().apply { color = 0xFFFFFFFF.toInt() }) }
            green.outputStream().use { g.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val p = Project(clips = listOf(a.copy(outMs = 2000, volume = 0f)),
            pips = listOf(Pip(b.copy(inMs = 500, outMs = 1700, speed = 2f), 600, 0, cx = .25f, cy = .5f, size = .9f, round = .3f), Pip(Clip(Uri.fromFile(green).toString(), true, 2000, 200, 200), 0, 1, cx = .75f, cy = .5f, size = .8f, key = 0xFF00C040.toInt())),
            sounds = listOf(Sound(Uri.fromFile(m).toString(), "1", ms, outMs = minOf(ms, 500), startMs = 1000), Sound(Uri.fromFile(m).toString(), "2", ms, startMs = 1400, lane = 1, speed = 1.5f)))
        val out = File(dir, "layers.mp4")
        withContext(Dispatchers.Main) { Exporter.run(ctx, p, Exporter.Options(240, 15), out) { Log.i("XuongTest", "tiến độ $it") } }
        MediaMetadataRetriever().run {
            setDataSource(out.path)
            val f0 = getFrameAtTime(200_000, MediaMetadataRetriever.OPTION_CLOSEST)!!; val f1 = getFrameAtTime(900_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            dump("layers0.jpg", f0); dump("layers1.jpg", f1)
            val c = f0.getPixel(f0.width * 3 / 4, f0.height / 2); assertTrue("ô trắng phải còn: ${Integer.toHexString(c)}", (c and 255) > 200 && (c shr 16 and 255) > 200)
            assertEquals("yes", extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)); release()
        }
        assertEquals(p, json.decodeFromString(Project.serializer(), json.encodeToString(Project.serializer(), p)))
        assertTrue("phải đọc được dạng sóng", Wave.read(ctx, Uri.fromFile(m)).max() > .05f)
    }

    /** Đi qua đúng các lệnh mà giao diện gọi: mở video, chồng video, thêm nhạc, tách, xóa, hoàn tác, lưu nháp rồi mở lại. */
    @Test fun editLayers() = runBlocking {
        val a = Uri.fromFile(asset("a.mp4")); val b = Uri.fromFile(asset("b.mp4")); val m = Uri.fromFile(asset("m.mp3"))
        suspend fun <T> ui(f: () -> T): T = withContext(Dispatchers.Main) { f() }
        suspend fun wait(what: String, ok: () -> Boolean) { repeat(300) { if (ui(ok)) return; kotlinx.coroutines.delay(100) }; fail("$what: ${ui { vm.message }}") }
        ui { vm.create(listOf(a)) }; wait("mở") { vm.project != null && vm.busy == null }
        ui { vm.addPips(listOf(b)) }; wait("chồng") { vm.project!!.pips.size == 1 && vm.busy == null }
        ui { vm.addSound(m) }; wait("nhạc") { vm.project!!.sounds.size == 1 && vm.busy == null }
        ui { vm.preview!!.seek(1000); vm.pick(pip = vm.project!!.pips[0].id); vm.split() }
        assertEquals(listOf(0L, 1000L), ui { vm.project!!.pips.map { it.startMs } })
        ui { vm.pick(pip = vm.project!!.pips[1].id); vm.deleteSelected() }; assertEquals(1, ui { vm.project!!.pips.size })
        ui { vm.undo() }; assertEquals(2, ui { vm.project!!.pips.size })
        ui { vm.pick(clip = vm.project!!.clips[0].id); vm.detachAudio() }
        assertEquals(listOf(0, 1), ui { vm.project!!.sounds.map { it.lane } }); assertEquals(0f, ui { vm.project!!.clips[0].volume })
        assertNull(ui { vm.message })
        val id = ui { vm.id }; vm.autosave(); val p = ui { vm.project }; ui { vm.close() }
        assertEquals(p, Projects.get(ctx).loadVideo(id))
    }
    private val vm by lazy { VideoVM(ctx.applicationContext as android.app.Application) }

    /** Hàng phụ không được chạy khi hàng chính còn đang nạp. Độ lệch lúc chạy thử ở LogicTest vì máy ảo quá chậm để đo. */
    @Test fun rowsWaitForMain() = runBlocking {
        val a = Uri.fromFile(asset("a.mp4")).toString(); val b = Uri.fromFile(asset("b.mp4")).toString(); val m = Uri.fromFile(asset("m.mp3")).toString()
        val p = withContext(Dispatchers.Main) { Preview(ctx) { Log.e("Xuong", it) } }
        val project = Project(clips = listOf(Clip(a, false, 4000, 640, 360, true)), pips = listOf(Pip(Clip(b, false, 3000, 640, 360), startMs = 400)), sounds = listOf(Sound(m, "m", 2000)))
        val decks = Preview::class.java.getDeclaredMethod("getDecks").apply { isAccessible = true }
        var ahead = 0L; var moved = 0
        withContext(Dispatchers.Main) { p.setProject(project); p.play() }
        for (n in 1..250) {
            kotlinx.coroutines.delay(100)
            withContext(Dispatchers.Main) {
                val at = (decks.invoke(p) as List<*>).map { (it as Deck).now() ?: 0 }
                if (p.positionMs == 0L) ahead = maxOf(ahead, at.max()); moved = at.count { it > 600 }
                if (n % 10 == 0) Log.i("PROBE", "chinh=${p.positionMs} phu=$at")
            }
            if (p.positionMs > 1200 && moved == 2) break
        }
        withContext(Dispatchers.Main) { p.release() }
        assertTrue("hàng phụ chạy trước $ahead ms", ahead < 50)
        assertEquals("số hàng phụ đã chạy", 2, moved)
    }

    /** Vẽ thẳng từng khung hình để xem chữ theo nét và chuyển động từng chữ. */
    @Test fun lettersOnPath() {
        val egl = vn.xuong.app.gl.Egl(); val r = FrameRenderer(ctx); val w = 360; val h = 480
        val src = Source(vn.xuong.app.gl.uploadTexture(img("coffee.png")), false, FrameRenderer.FLIPPED); val out = vn.xuong.app.gl.Fbo(w, h)
        val hand = Sketch.center(Sketch.clean((0..60).flatMap { val t = it / 60f; listOf(30 + 300 * t, 240 + 90 * kotlin.math.sin(t * 7)) }, 10f)!!, 1 / 36f).third
        val fire = textPresets[4].spec; val text = "Chữ chạy theo nét vẽ"
        val rows = listOf(
            fire.copy(text = text, path = hand, flow = Flow.RUN, lap = 2f), textPresets[7].spec.copy(text = "Vòng tròn Tiếng Việt • ", path = Sketch.preset("Vòng tròn", 7f), flow = Flow.RUN, lap = 4f, even = true),
            textPresets[2].spec.copy(text = text, path = hand, flow = Flow.TYPE, lap = 1.5f), TextSpec("Lượn sóng", font = "pacifico", shadow = .8f, flow = Flow.WAVE, lap = 1f),
            TextSpec("Rơi từng\nchữ 🔥", font = "bungee", strokeWidth = .12f, stroke = 0xFF000000.toInt(), flow = Flow.FALL, lap = 1.2f), TextSpec(text, path = hand, rail = 0xFFFFC93C.toInt()))
        val sheet = Bitmap.createBitmap(w * 5, h * rows.size, Bitmap.Config.ARGB_8888); val c = Canvas(sheet)
        var ms = 0L; var n = 0
        rows.forEachIndexed { y, spec -> listOf(200L, 600L, 1000L, 1400L, 1900L).forEachIndexed { x, t ->
            val p = Project(Aspect.P34, listOf(Clip("x", true, 3000, 600, 400, fit = Fit.FILL)), listOf(Overlay(spec = spec, size = .1f)))
            val t0 = System.nanoTime(); r.render(p, 0, t, src, w, h) { out.bind() }; android.opengl.GLES20.glFinish(); ms += System.nanoTime() - t0; n++
            val b = java.nio.ByteBuffer.allocateDirect(w * h * 4); android.opengl.GLES20.glReadPixels(0, 0, w, h, android.opengl.GLES20.GL_RGBA, android.opengl.GLES20.GL_UNSIGNED_BYTE, b)
            val f = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(b) }
            c.save(); c.translate(x * w.toFloat(), (y + 1) * h.toFloat()); c.scale(1f, -1f); c.drawBitmap(f, 0f, 0f, null); c.restore()
        } }
        assertEquals(0, android.opengl.GLES20.glGetError()); dump("letters.jpg", sheet); Log.i("PROBE", "mỗi khung ${ms / n / 1_000_000} ms")
        // Bản tĩnh dùng cho ảnh phải trùng với khung GPU đứng yên
        val still = Bitmap.createBitmap(900, 420, Bitmap.Config.ARGB_8888); val k = Canvas(still); k.drawColor(0xFF334455.toInt())
        rows.take(3).forEachIndexed { i, s -> k.drawBitmap(SpecDraw.get(ctx).render(s, 36f), null, android.graphics.RectF(i * 300f, 0f, i * 300f + 300, 300f * SpecDraw.get(ctx).measure(s).let { it.second / it.first }), android.graphics.Paint(2)) }
        dump("still.jpg", still)
        r.release(); egl.release()
    }

    @Test fun exportLetters() = runBlocking {
        val a = Probe.video(ctx, Uri.fromFile(asset("a.mp4"))); val b = Probe.video(ctx, Uri.fromFile(asset("b.mp4")))
        val p = Project(clips = listOf(a.copy(outMs = 2000)),
            overlays = listOf(Overlay(spec = textPresets[4].spec.copy(text = "Chữ chạy theo nét", path = Sketch.preset("Sóng", 11f), flow = Flow.RUN, lap = 2f), size = .14f, cy = .3f, endMs = 2000),
                Overlay(spec = TextSpec("🚀"), size = .2f, cx = .1f, cy = .8f, endMs = 2000, route = Route(listOf(0f, 0f, .7f, -.2f, 1.4f, 0f), turn = true))),
            pips = listOf(Pip(b.copy(outMs = 2000), 0, 0, cx = .85f, cy = .2f, size = .3f, route = Route(listOf(0f, 0f, 0f, .6f)))))
        val out = File(dir, "letters.mp4"); withContext(Dispatchers.Main) { Exporter.run(ctx, p, Exporter.Options(240, 15), out) {} }
        val r = MediaMetadataRetriever().apply { setDataSource(out.path) }
        val fs = listOf(300_000L, 1_000_000L, 1_700_000L).map { r.getFrameAtTime(it, MediaMetadataRetriever.OPTION_CLOSEST)!! }; r.release()
        val s = Bitmap.createBitmap(fs[0].width * 3, fs[0].height, Bitmap.Config.ARGB_8888); fs.forEachIndexed { i, f -> Canvas(s).drawBitmap(f, i * f.width.toFloat(), 0f, null) }; dump("run.jpg", s)
        assertEquals(p, json.decodeFromString(Project.serializer(), json.encodeToString(Project.serializer(), p)))
    }

    @Test fun collageAndFreeze() = runBlocking {
        val a = img("astronaut.png"); val b = img("coffee.png")
        dump("collage.jpg", DocRender(ctx).full(Collage.build(listOf(a, b, a, b, a), Collage.layouts(5)[0], 800, 1000, .015f, -1)))
        suspend fun <T> ui(f: () -> T): T = withContext(Dispatchers.Main) { f() }
        suspend fun wait(what: String, ok: () -> Boolean) { repeat(300) { if (ui(ok)) return; kotlinx.coroutines.delay(100) }; fail("$what: ${ui { vm.message }}") }
        ui { vm.create(listOf(Uri.fromFile(asset("a.mp4")))) }; wait("mở") { vm.project != null && vm.busy == null }
        val d = ui { vm.project!!.durMs }
        ui { vm.preview!!.seek(1500); vm.freeze() }; wait("dừng hình") { vm.project!!.clips.size == 3 && vm.busy == null }
        assertEquals(d + 2000, ui { vm.project!!.durMs }); assertTrue(ui { vm.project!!.clips[1].image }); assertEquals(1500L, ui { vm.preview!!.positionMs })
        dump("freeze.jpg", BitmapFactory.decodeFile(Uri.parse(ui { vm.project!!.clips[1].uri }).path))
        // Vẽ nét rồi lưu nháp, mở lại phải y nguyên
        ui { vm.preview!!.seek(0); vm.addText(TextSpec("Theo nét")); vm.draw = VideoVM.Draw.TEXT; vm.finishDraw((0..40).flatMap { listOf(10f + it * 5, 100f + it % 9) }, 300f, 200f) }
        val spec = ui { vm.overlay!!.spec!! }; assertEquals(Flow.RUN, spec.flow); assertEquals(146, spec.path!!.size); assertNull(ui { vm.draw })
        ui { vm.draw = VideoVM.Draw.ROUTE; vm.finishDraw((0..40).flatMap { listOf(10f + it * 5, 50f) }, 300f, 200f) }; assertEquals(1f, ui { vm.overlay!!.route!!.pts.let { it[it.size - 2] } }, .02f)
        val id = ui { vm.id }; ui { vm.preview!!.pause() }; vm.autosave(); val p = ui { vm.project }; ui { vm.close() }; assertEquals(p, Projects.get(ctx).loadVideo(id))
    }
}
