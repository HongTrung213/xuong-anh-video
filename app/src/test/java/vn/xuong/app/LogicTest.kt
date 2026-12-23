package vn.xuong.app

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test
import vn.xuong.app.core.TextSpec
import vn.xuong.app.gl.Catalog
import vn.xuong.app.photo.*
import vn.xuong.app.ui.dragCrop
import vn.xuong.app.ui.lanes
import vn.xuong.app.video.*
import java.io.File
import kotlin.math.abs

class LogicTest {
    private fun clip(ms: Long, speed: Float = 1f, trans: String? = null) = Clip("u", false, ms, 1920, 1080, speed = speed, trans = trans)

    @Test fun catalogParses() {
        val c = Catalog { File("src/main/assets/gl/$it").readText() }
        assertEquals(59, c.effects.size); assertEquals(18, c.transitions.size); assertEquals(36, c.looks.size)
        assertEquals(c.effects.size, c.effects.map { it.id }.toSet().size)
        c.looks.forEach { assertEquals(4, it.l1.size); assertEquals(3, it.shadow.size); assertEquals(3, it.light.size); assertEquals(3, it.gamma.size) }
    }

    @Test fun splitKeepsLengthAndSource() {
        val p = Project(clips = listOf(clip(4000, 2f), clip(3000)))
        assertEquals(5000, p.durMs)
        val s = p.split(1000)!!
        assertEquals(3, s.clips.size); assertEquals(2000, s.clips[0].outMs); assertEquals(2000, s.clips[1].inMs); assertEquals(p.durMs, s.durMs)
        assertNull(p.split(20)); assertNull(p.split(1990))
    }

    @Test fun indexAtBoundaries() {
        val p = Project(clips = listOf(clip(1000), clip(1000)))
        assertEquals(0, p.indexAt(0)); assertEquals(0, p.indexAt(999)); assertEquals(1, p.indexAt(1000)); assertEquals(1, p.indexAt(5000))
    }

    @Test fun transitionNeverLongerThanHalf() {
        val p = Project(clips = listOf(clip(400), clip(5000, trans = "fade")))
        assertEquals(200, p.transMs(1)); assertEquals(0, p.transMs(0)); assertEquals(0, p.transMs(2))
    }

    @Test fun outSizeEven() {
        for (a in Aspect.entries) for (s in listOf(640, 720, 1080, 2160)) { val (w, h) = Project(a, listOf(clip(1000).copy(w = 1917, h = 1079))).outSize(s); assertEquals(0, w % 2); assertEquals(0, h % 2); assertEquals(s, minOf(w, h)) }
        assertEquals(1080 to 1920, Project(clips = listOf(clip(1).copy(turns = 1))).outSize(1080))
    }

    @Test fun placeRoundTrip() {
        val at = Place(100f, 50f, 1.7f, 33f, flipX = true)
        val (x, y) = at.toDoc(12f, 80f, 200f, 100f); val (a, b) = at.toLayer(x, y, 200f, 100f)
        assertEquals(12f, a, .01f); assertEquals(80f, b, .01f)
    }

    private val doc = Doc(400, 300, 0, listOf(Layer("a", Place(100f, 80f, 1f, 10f), spec = TextSpec("x"))))

    @Test fun fourTurnsAreIdentity() { val d = doc.turn().turn().turn().turn(); assertEquals(doc, d); assertEquals(300, doc.turn().w) }
    @Test fun mirrorTwiceIsIdentity() { assertEquals(doc, doc.mirror(true).mirror(true)); assertEquals(doc, doc.mirror(false).mirror(false)) }

    /** Lật hay quay cả khung thì điểm trên layer phải đi theo đúng khung. */
    @Test fun mirrorAndTurnMovePixelsCorrectly() {
        val (x, y) = doc.layers[0].at.toDoc(30f, 10f, 80f, 40f)
        val m = doc.mirror(true).layers[0].at.toDoc(30f, 10f, 80f, 40f)
        assertEquals(400 - x, m.first, .01f); assertEquals(y, m.second, .01f)
        val t = doc.turn().layers[0].at.toDoc(30f, 10f, 80f, 40f)
        assertEquals(300 - y, t.first, .01f); assertEquals(x, t.second, .01f)
    }

    @Test fun straightenCoversCorners() {
        val base = Doc(400, 300, 0, listOf(Layer("a", Place(200f, 150f), spec = TextSpec("x"))))
        for (a in listOf(-30f, -7f, 12f, 30f)) { val at = base.straighten(a).layers[0].at; for ((cx, cy) in listOf(0f to 0f, 400f to 0f, 0f to 300f, 400f to 300f)) { val (x, y) = at.toLayer(cx, cy, 400f, 300f); assertTrue(x > -.5f && x < 400.5f && y > -.5f && y < 300.5f) } }
    }

    @Test fun cropStaysInsideAndKeepsRatio() {
        val r = Rect(.2f, .2f, .8f, .8f)
        for (dx in listOf(-2f, -.1f, .1f, 2f)) for (dy in listOf(-2f, .1f, 2f)) for (k in listOf(null, 1f, .5f, 2f)) for (c in listOf(listOf(true, true, false, false), listOf(false, false, true, true), listOf(false, true, true, false), listOf(false, false, false, false))) {
            val n = dragCrop(r, dx, dy, c[0], c[1], c[2], c[3], k)
            assertTrue("$n", n.left >= -1e-4 && n.top >= -1e-4 && n.right <= 1.0001f && n.bottom <= 1.0001f && n.width > 0 && n.height > 0)
            if (k != null && c.any { it }) assertEquals(k, n.width / n.height, .02f)
        }
    }

    @Test fun overlayLanesDoNotCollide() {
        val l = listOf(Overlay(startMs = 0, endMs = 100, id = "a"), Overlay(startMs = 50, endMs = 150, id = "b"), Overlay(startMs = 100, endMs = 200, id = "c"))
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 0), lanes(l))
    }

    @Test fun inpaintRestoresStripes() {
        val w = 120; val h = 90
        val truth = IntArray(w * h) { if ((it % w) / 6 % 2 == 0) 0xFFC04020.toInt() else 0xFF2040C0.toInt() }
        val hole = BooleanArray(w * h) { val x = it % w; val y = it / w; x in 50..70 && y in 35..55 }
        val px = IntArray(w * h) { if (hole[it]) 0xFF00FF00.toInt() else truth[it] }
        Inpaint.fill(px, hole, w, h)
        val bad = px.indices.count { hole[it] && abs((px[it] shr 16 and 255) - (truth[it] shr 16 and 255)) > 60 }
        assertTrue("sai $bad / ${hole.count { it }}", bad < hole.count { it } * .15)
        px.indices.forEach { if (!hole[it]) assertEquals(truth[it], px[it]) }
    }

    @Test fun fades() {
        assertEquals(0f, fadeAt(0, 100, 900, 100), 0f); assertEquals(.5f, fadeAt(50, 100, 900, 100), 0f); assertEquals(1f, fadeAt(500, 100, 900, 100), 0f)
        assertEquals(.5f, fadeAt(950, 100, 900, 100), .001f); assertEquals(0f, fadeAt(2000, 100, 900, 100), 0f); assertEquals(1f, fadeAt(2000, 0, -1, 0), 0f)
    }

    @Test fun floodStopsAtEdge() {
        val px = IntArray(100) { if (it % 10 < 5) -1 else -0x1000000 }
        assertEquals(50, Ops.flood(px, 10, 10, 1, 1, .1f).count { it })
    }

    private fun pip(ms: Long, start: Long, lane: Int, id: String) = Pip(clip(ms).copy(id = id), start, lane)
    private fun free(p: Project) { for (l in p.pips.groupBy { it.lane }.values) l.sortedBy { it.startMs }.zipWithNext { a, b -> assertTrue("${a.id} đè ${b.id}", a.endMs <= b.startMs) } }

    @Test fun movedLayerGivesWay() {
        val p = Project(clips = listOf(clip(10_000)), pips = listOf(pip(2000, 0, 0, "a"), pip(2000, 1000, 0, "b"), pip(1000, 5000, 0, "c")))
        val s = p.settled("b"); free(s)
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 0), s.pips.associate { it.id to it.lane }); assertEquals(1000, s.pips[1].startMs)
        // Kéo khỏi hàng thì hàng trống bị dồn lại; kéo xuống dưới cùng thì thành hàng 0
        assertEquals(listOf(0, 0, 0), s.updatePip("b") { it.copy(startMs = 3000, lane = 0) }.settled("b").pips.map { it.lane })
        assertEquals(mapOf("a" to 1, "b" to 0, "c" to 1), s.updatePip("b") { it.copy(lane = -1) }.settled("b").pips.associate { it.id to it.lane })
    }

    @Test fun neverMoreThanMaxLanes() {
        val p = Project(clips = listOf(clip(60_000)), pips = List(9) { pip(2000, 100L * it, it, "p$it") }).settled("p3")
        free(p); assertTrue(p.pips.maxOf { it.lane } < Project.MAX_PIPS); assertEquals(9, p.pips.size)
    }

    @Test fun rowsFillWholeVideo() {
        val snd = Sound("s", "x", 3000, startMs = 1000, fade = true, loop = true)
        val p = Project(clips = listOf(clip(8000)), pips = listOf(pip(3000, 500, 0, "a"), pip(4000, 6000, 0, "b")), sounds = listOf(snd, Sound("t", "y", 60_000, inMs = 2000, startMs = 4000, lane = 1, speed = 2f)))
        for (r in listOf(p.pipSegs(0), p.soundSegs(0), p.soundSegs(1))) {
            assertEquals(0, r.first().startMs); r.zipWithNext { a, b -> assertEquals(a.startMs + a.durMs, b.startMs) }; assertEquals(8000, r.last().let { it.startMs + it.durMs })
        }
        assertEquals(listOf(1000L, 4000L, 7000L), p.soundSegs(0).filter { it.uri != null }.map { it.startMs })
        assertEquals(2000L, p.pipSegs(0).last().let { it.outMs - it.inMs })
        assertEquals(10_000L, p.soundSegs(1).last().outMs)
        val r = p.soundSegs(0); assertEquals(0f, r[1].gainAt(1000), 0f); assertEquals(1f, r[2].gainAt(5000), 0f); assertEquals(0f, r[3].gainAt(8000), .01f)
    }

    @Test fun oldDraftMusicBecomesSound() {
        val old = """{"clips":[{"uri":"u","image":false,"srcMs":5000,"w":10,"h":10}],"music":{"uri":"m","name":"Bài","srcMs":2000,"inMs":300}}"""
        val p = vn.xuong.app.core.json.decodeFromString(Project.serializer(), old).upgraded()
        assertNull(p.music); val s = p.sounds.single(); assertEquals("m", s.uri); assertEquals(300, s.inMs); assertTrue(s.loop && s.fade); assertEquals(5000, s.len(p.durMs))
    }

    @Test fun `hang phu bam theo hang chinh`() {
        // Mỗi nhịp 33 ms. Hàng chính khựng 500 ms ở giữa; hàng phụ bắt đầu lệch, và khởi động lại chậm một nhịp.
        for (start in listOf(-1500L, -200L, 0L, 90L, 400L, 2500L, 9000L)) {
            var lead = 0L; var row = start; var running = false; var jumps = 0; var lastJump = -9999L
            for (n in 0 until 300) {
                val stalled = n in 150..165
                if (!stalled) lead += 33
                if (running) row += 33
                when (chase(row - lead, running, n * 33L - lastJump >= 2000)) {
                    Chase.WAIT -> running = false
                    Chase.JUMP -> { row = lead + 40; running = true; jumps++; lastJump = n * 33L }
                    Chase.RUN -> running = true
                }
                if (n in 100..149 || n > 185) assertTrue("bắt đầu $start, nhịp $n lệch ${row - lead}", kotlin.math.abs(row - lead) <= 153)
            }
            assertTrue("bắt đầu $start tua $jumps lần", jumps <= 1)
        }
    }
}
