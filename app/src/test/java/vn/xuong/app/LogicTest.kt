package vn.xuong.app

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test
import vn.xuong.app.core.*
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
        assertEquals(71, c.effects.size); assertEquals(18, c.transitions.size); val films = c.looks.filter { it.film != null }; assertEquals(36, c.looks.size - films.size); assertEquals(195, films.size)
        assertEquals(c.looks.size, c.looks.map { it.id }.toSet().size); assertEquals(films.size, films.map { it.name }.toSet().size); films.forEach { assertEquals(3, it.film!!.hue.size); assertEquals(3, it.film.sat.size); assertEquals(3, it.film.mono.size) }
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

    // --- chữ theo nét ---

    /** Đoạn chữ giả: mỗi chữ rộng 0,5 lần cỡ chữ. */
    private fun block(n: Int) = Block(List(n) { "a" }, FloatArray(n) { it * .5f + .25f }, FloatArray(n) { .5f }, IntArray(n), floatArrayOf(n * .5f), -.8f, 1f)
    private val flat = listOf(-5f, 0f, 5f, 0f)

    @Test fun lineMeasuresAndTurns() {
        val l = Line(listOf(0f, 0f, 3f, 0f, 3f, 4f)); assertEquals(7f, l.length, 1e-4f); assertFalse(l.closed)
        assertEquals(3f to 1f, l.point(4f)); assertEquals(-2f to 0f, l.point(-2f)); assertEquals(3f to 6f, l.point(9f))
        assertEquals(0f, l.angle(1f, .2f), .01f); assertEquals(90f, l.angle(5f, .2f), .01f)
        val o = Line(listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f, 0f, 0f)); assertTrue(o.closed); assertEquals(o.point(.5f), o.point(4.5f)); assertEquals(o.point(3.5f), o.point(-.5f))
    }

    @Test fun strokeIsSmoothedAndClosed() {
        assertNull(Sketch.clean(listOf(0f, 0f, 3f, 0f), 10f))
        val hand = (0..200).flatMap { val a = it / 200.0 * 6.1; listOf((100 * Math.cos(a) + it % 2).toFloat(), (100 * Math.sin(a)).toFloat()) }
        val c = Line(Sketch.clean(hand, 10f)!!); assertTrue("hai đầu gần nhau phải khép vòng", c.closed); assertEquals(628f, c.length, 40f)
        val open = Sketch.clean(listOf(0f, 0f, 50f, 40f, 100f, 0f), 10f)!!; assertFalse(Line(open).closed)
        assertEquals("đầu nét giữ nguyên chỗ", 0f, open[0], .01f); assertEquals(100f, open[open.size - 2], .01f)
        val (cx, _, p) = Sketch.center(listOf(10f, 0f, 30f, 10f), 2f); assertEquals(20f, cx); assertEquals(listOf(-20f, -10f, 20f, 10f), p)
        for (n in Sketch.presets) { val q = Sketch.preset(n, 10f); assertEquals(n, n == "Vòng tròn", Line(q).closed); assertTrue(n, q.all { it in -8f..8f }) }
    }

    @Test fun lettersFollowThePath() {
        val b = block(8); val s = TextSpec("aaaaaaaa", path = flat, lift = 0f)
        fun xs(t: TextSpec, ms: Long?) = arrange(t, b, ms).toList().chunked(5)
        assertEquals("canh giữa", -1.75f, xs(s, null)[0][0], 1e-3f); assertEquals(-4.75f, xs(s.copy(align = 0), null)[0][0], 1e-3f); assertEquals(4.75f, xs(s.copy(align = 2), null)[7][0], 1e-3f)
        val even = xs(s.copy(even = true), null); assertEquals(-4.75f, even[0][0], 1e-3f); assertEquals(4.75f, even[7][0], 1e-3f)
        val tight = arrange(s, block(40), null).toList().chunked(5); assertEquals("chữ dài phải co lại", .5f, tight[0][3], 1e-3f); assertTrue(tight.all { it[0] in -5f..5f })
        val run = s.copy(flow = Flow.RUN, lap = 2f)
        assertTrue("đầu lượt chưa chữ nào hiện", xs(run, 0).all { it[4] <= .1f }); assertTrue("giữa lượt hiện đủ", xs(run, 1000).all { it[4] == 1f }); assertTrue("cuối lượt ra hết", xs(run, 1999).all { it[4] <= .1f })
        assertTrue(xs(run, 1100)[3][0] > xs(run, 1000)[3][0]); assertEquals("lượt sau lặp lại", xs(run, 700)[3][0], xs(run, 2700)[3][0], .01f)
        assertEquals("nằm thẳng khi nét thẳng", 0f, xs(run, 1000)[3][2], .01f)
        val down = xs(s.copy(path = listOf(0f, -5f, 0f, 5f), lift = 1f), null)[3]; assertEquals(90f, down[2], .01f); assertEquals("cách nét về phía đầu chữ", 1f, down[0], .01f)
        assertEquals(xs(s, null)[2][0], xs(s.copy(flow = Flow.ENTER, lap = 1f), 1500)[2][0], 1e-3f)
        val ring = s.copy(path = Sketch.preset("Vòng tròn", 6f), flow = Flow.RUN, lap = 3f); assertTrue(xs(ring, 1234).all { it[4] == 1f }); assertEquals(xs(ring, 0)[1][0], xs(ring, 3000)[1][0], .02f)
    }

    @Test fun lettersSpreadInTightBends() {
        // Lòng chữ U hẹp: giữa thân các chữ liền nhau vẫn phải cách nhau gần đủ một bề rộng chữ
        val u = (0..60).flatMap { val g = Math.PI * (1 - it / 60.0); listOf((1.5 * Math.cos(g)).toFloat(), (1.5 * Math.sin(g)).toFloat()) }
        val g = arrange(TextSpec("aaaaaa", path = u), block(6), null).toList().chunked(5).map { val r = Math.toRadians(it[2].toDouble()); it[0] + .35 * Math.sin(r) to it[1] - .35 * Math.cos(r) }
        for ((a, b) in g.zipWithNext()) assertTrue("${Math.hypot(a.first - b.first, a.second - b.second)}", Math.hypot(a.first - b.first, a.second - b.second) > .43)
    }

    @Test fun lettersMoveOneByOne() {
        val b = block(4); val s = TextSpec("aaaa")
        fun a(f: Flow, ms: Long) = arrange(s.copy(flow = f, lap = 1f), b, ms).toList().chunked(5)
        assertEquals(listOf(true, true, false, false), a(Flow.TYPE, 400).map { it[4] > .5f }); assertTrue(a(Flow.TYPE, 1000).all { it[4] == 1f })
        val rest = arrange(s, b, null).toList().chunked(5)
        assertEquals(rest.map { it[1] }, a(Flow.FALL, 3000).map { it[1] }); assertTrue(a(Flow.FALL, 100)[0][1] < rest[0][1])
        for (f in listOf(Flow.WAVE, Flow.HOP)) assertTrue((0..9).all { i -> a(f, i * 100L).zip(rest).all { (x, y) -> abs(x[1] - y[1]) < .5f && x[0] == y[0] } })
    }

    @Test fun routeMovesTheWholeBlock() {
        val r = Route(listOf(0f, 0f, 1f, 0f, 1f, 1f))
        assertEquals(Triple(0f, 0f, 0f), r.at(0, 2000)); assertEquals(1f, r.at(1000, 2000).first, .01f); assertEquals(1f, r.at(9000, 2000).second, .01f)
        assertEquals(r.copy(lap = 1f).at(250, 2000).first, r.copy(lap = 1f).at(1250, 2000).first, .01f); assertEquals(90f, r.copy(turn = true).at(1800, 2000).third, 1f)
    }

    @Test fun collageFillsTheFrame() {
        for (n in 2..Collage.MAX) for (l in Collage.layouts(n)) {
            assertEquals(n, l.size); assertEquals("kín khung", 1f, l.map { it.w * it.h }.sum(), 1e-3f)
            for (i in l.indices) for (j in 0 until i) { val a = l[i]; val b = l[j]; assertTrue("không đè nhau", minOf(a.x + a.w, b.x + b.w) - maxOf(a.x, b.x) < 1e-3f || minOf(a.y + a.h, b.y + b.h) - maxOf(a.y, b.y) < 1e-3f) }
        }
    }
}
