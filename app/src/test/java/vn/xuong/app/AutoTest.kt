package vn.xuong.app

import org.junit.Assert.*
import org.junit.Test
import vn.xuong.app.ai.*
import vn.xuong.app.core.Adj
import vn.xuong.app.core.Grade
import vn.xuong.app.video.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Phần tự động: nhịp nhạc, phụ đề, tách cảnh, chỉnh màu và dựng video. */
class AutoTest {
    private fun drums(bpm: Float, sec: Int): FloatArray {
        val r = Random(3); val x = FloatArray(sec * Beats.RATE) { (r.nextFloat() - .5f) * .02f + .08f * sin(2 * PI.toFloat() * 220 * it / Beats.RATE) }
        var t = .3f; while (t < sec) { val a = (t * Beats.RATE).toInt(); for (i in 0 until 900) if (a + i < x.size) x[a + i] += (r.nextFloat() - .5f) * 1.4f * exp(-i / 200f); t += 60 / bpm }
        return x
    }

    @Test fun `tìm đúng nhịp trống`() {
        for (bpm in listOf(90f, 120f, 140f)) {
            val b = Beats.find(drums(bpm, 20)); val step = b.zipWithNext { p, q -> q - p }.sorted()[b.size / 2]
            assertEquals("chu kỳ ở $bpm", 60_000 / bpm, step.toFloat(), 15f)
            val off = b.drop(2).dropLast(2).map { val k = (it / 1000f - .3f) * bpm / 60; abs(k - Math.round(k)) * 60_000 / bpm }
            assertTrue("lệch nhịp ở $bpm: ${off.max()}", off.max() < 60)
        }
    }

    @Test fun `âm thanh không có nhịp thì trả về trống`() { assertTrue(Beats.find(FloatArray(Beats.RATE * 10)).isEmpty()); assertTrue(Beats.find(FloatArray(100)).isEmpty()) }

    @Test fun `phụ đề chia dòng theo độ dài và chỗ ngưng`() {
        val w = "hôm nay trời đẹp quá chúng ta đi chơi nhé".split(' ').mapIndexed { i, s -> Word(i * 300L, i * 300L + 250, s) } + Word(6000, 6300, "xong")
        val l = Lines.split(w, 20)
        assertEquals(w.joinToString(" ") { it.text }, l.joinToString(" ") { it.text })
        assertTrue(l.all { it.text.length <= 26 && it.endMs > it.startMs }); assertTrue(l.zipWithNext().all { (a, b) -> a.endMs <= b.startMs }); assertEquals("xong", l.last().text)
    }

    @Test fun `giờ của từng từ nằm trong chỗ có tiếng nói`() {
        val on = listOf(1000L..2000L, 4000L..6000L); val w = Lines.spread(" một hai ba <unk> bốn năm sáu", 1000L..6000L, on)
        assertEquals(6, w.size); assertEquals(1000L, w[0].startMs); assertEquals(6000L, w.last().endMs)
        assertTrue(w.zipWithNext().all { (a, b) -> a.startMs < b.startMs }); assertTrue(w.none { it.startMs in 2000L..3999L }); assertTrue(Lines.spread(" ", 0L..10L, on).isEmpty())
    }

    @Test fun `đoạn nói được gom vừa phải`() {
        val c = Lines.chunks(listOf(0L..3000L, 3300L..7000L, 7200L..11000L, 11200L..15000L, 20000L..80000L))
        assertEquals(0L..11000L, c[0]); assertEquals(11200L..15000L, c[1]); assertTrue(c.all { it.last - it.first <= 25_000 }); assertEquals(80_000L, c.last().last)
    }

    @Test fun `cắt khoảng lặng giữ đủ tiếng nói`() {
        val k = Lines.keep(listOf(1000L..2000L, 2300L..4000L, 9000L..10000L), 0, 20_000)
        assertEquals(2, k.size); assertTrue(k[0].first <= 860 && k[0].last >= 4000); assertTrue(k[1].first < 9000 && k[1].last > 10_000)
        assertTrue(Lines.keep(emptyList(), 0, 5000).isEmpty())
        val p = Director.carve(Project(clips = listOf(clip("a", 20_000))), "a", k)
        assertEquals(2, p.clips.size); assertEquals(k.sumOf { it.last - it.first }, p.durMs); assertEquals(2, p.clips.map { it.id }.toSet().size)
    }

    @Test fun `tách cảnh chỉ ở chỗ đổi hẳn hình`() {
        val r = Random(1); val h = List(90) { i -> FloatArray(64).also { it[if (i < 40) 3 else 50] = .8f; it[r.nextInt(64)] += .2f } }
        assertEquals(listOf(40L * 33), Cuts.find(h, List(90) { it * 33L }))
        val pan = List(90) { i -> FloatArray(64).also { it[i / 2] = 1f - (i % 2) * .5f; it[i / 2 + 1] = (i % 2) * .5f } }
        assertTrue("lia máy không phải đổi cảnh", Cuts.find(pan, List(90) { it * 33L }).isEmpty())
    }

    private fun flat(f: (Float) -> Float) = FloatArray(3 * 33 * 33 * 33) { i -> val c = i / 35937; val q = i % 35937; f(when (c) { 0 -> q % 33; 1 -> q / 33 % 33; else -> q / 1089 } / 32f) }

    @Test fun `tự chỉnh làm sáng ảnh tối và để yên ảnh đẹp`() {
        val r = Random(5); val rgb = FloatArray(1500) { r.nextFloat() * .4f }; val one = FloatArray(500) { 1f }
        assertTrue(Tone.fit(rgb, one, flat { it }).isEmpty())
        val a = Tone.fit(rgb, one, flat { Math.pow(it.toDouble(), .6).toFloat() }); val o = FloatArray(3)
        val k = FloatArray(8); listOf(Adj.EXPOSURE, Adj.CONTRAST, Adj.HIGHLIGHT, Adj.SHADOW, Adj.TEMP, Adj.TINT, Adj.SATURATION, Adj.VIBRANCE).forEachIndexed { i, x -> k[i] = a[x] ?: 0f }
        var err = 0f; for (i in 0 until 500) { Tone.apply(k, rgb[i * 3], rgb[i * 3 + 1], rgb[i * 3 + 2], o); for (c in 0..2) { val v = rgb[i * 3 + c]; err += abs(o[c] - (v + (Math.pow(v.toDouble(), .6).toFloat() - v) * .75f)) } }
        assertTrue("sai lệch trung bình ${err / 1500}", err / 1500 < .03f)
        val g = Tone.put(Grade(mapOf(Adj.GRAIN to .3f, Adj.EXPOSURE to -.5f), "teal"), a); assertEquals("teal", g.look); assertEquals(.3f, g[Adj.GRAIN], 0f); assertTrue(g[Adj.EXPOSURE] >= 0)
    }

    @Test fun `trung bình ô và làm mịn có dẫn hướng`() {
        val p = Plane(9, 7, FloatArray(63) { (it % 5).toFloat() }); val b = p.box(2); var s = 0f
        for (y in 1..5) for (x in 2..6) s += p[x, y]; assertEquals(s / 25, b[4, 3], 1e-4f)
        val edge = Plane(40, 10, FloatArray(400) { if (it % 40 < 20) .2f else .8f }); val (a, c) = Plane.guided(edge, edge, 4, .0035f)
        assertTrue("viền phải còn", a[19, 5] * .2f + c[19, 5] < .3f && a[20, 5] * .8f + c[20, 5] > .7f)
    }

    private fun clip(id: String, ms: Long, image: Boolean = false, w: Int = 1920, h: Int = 1080) = Clip("file:$id", image, ms, w, h, !image, id = id)
    private fun photo(i: Int, sharp: Float = .01f, hash: Long = Random(i).nextLong(), taken: Long = i.toLong()) = Take(clip("p$i", 3000, true, 1200, 1600), taken, listOf(Moment(0, .6f)), sharp, hash)
    private fun film(i: Int, ms: Long) = Take(clip("v$i", ms), 1000L + i, (0 until ms step 1000).map { Moment(it, .4f + (it / 1000 % 5) * .1f, .7f, .4f, .2f) }, .01f, 0)

    @Test fun `bỏ ảnh mờ và ảnh trùng`() {
        val a = listOf(photo(1), photo(2, hash = 7), photo(3, hash = 5), photo(4, sharp = .0001f), photo(5))
        assertEquals(3, Director.sift(a).size); assertTrue(Director.sift(a).none { it.sharp < .001f })
        assertEquals("nguồn quá ít thì giữ lại", 1, Director.sift(listOf(photo(1, sharp = .0001f))).size)
    }

    @Test fun `video tự làm đúng độ dài, đúng nhịp và đúng thứ tự`() {
        val src = (1..12).map { photo(it) } + film(1, 40_000) + film(2, 25_000); val beats = (0L..40_000L step 500).toList()
        for (m in Mood.entries) for (seed in 0..4) {
            val c = Director.plan(src, beats, m, 30_000, Aspect.TALL, seed, true); val p = Project(Aspect.TALL, c)
            assertTrue("$m $seed dài ${p.durMs}", p.durMs in 24_000..30_000)
            for (i in 1 until c.size) assertEquals("$m cắt lệch nhịp", 0L, p.startOf(i) % 500)
            assertTrue(c.all { it.inMs >= 0 && it.outMs <= it.srcMs && it.durMs >= 350 }); assertNull(c[0].trans)
            for ((_, l) in c.filter { !it.image }.groupBy { it.uri }) assertTrue("dùng lại cùng một đoạn", l.zipWithNext().all { (x, y) -> x.outMs <= y.inMs })
            assertTrue("ảnh phải đứng trước video vì chụp trước", c.indexOfLast { it.image } < c.indexOfFirst { !it.image } || c.none { !it.image })
        }
        val a = Director.plan(src, beats, Mood.FUN, 30_000, Aspect.TALL, 0, true); val b = Director.plan(src, beats, Mood.FUN, 30_000, Aspect.TALL, 1, true)
        assertNotEquals(a.map { it.uri to it.inMs }, b.map { it.uri to it.inMs })
        assertTrue(Director.plan(emptyList(), beats, Mood.FUN, 30_000, Aspect.TALL, 0, true).isEmpty())
        assertEquals("ít nguồn thì video ngắn lại", 1, Director.plan(listOf(photo(1)), emptyList(), Mood.CALM, 30_000, Aspect.WIDE, 0, false).size)
    }

    @Test fun `khung bám theo mặt mà không lộ mép`() {
        val c = clip("a", 10_000).copy(fit = Fit.FILL, focus = listOf(0f, .5f, .5f, 10_000f, 1f, .5f))
        val (z, x0, _) = c.shot(0, 360f, 640f); assertEquals(1f, z, 0f); assertEquals(0f, x0, 1e-4f)
        val k = 640f / 1080; val limit = (1920 * k / 360 - 1) / 2
        assertEquals(-limit, c.shot(10_000, 360f, 640f).second, 1e-3f); assertTrue(c.shot(3000, 360f, 640f).second < 0)
        assertEquals(limit, c.copy(flip = true).shot(10_000, 360f, 640f).second, 1e-3f)
        for (m in Move.entries) for (t in 0L..10_000L step 1000) { val (q, x, y) = c.copy(move = m).shot(t, 360f, 640f); assertTrue("$m lộ mép", abs(x) <= (1920 * k * q / 360 - 1) / 2 + 1e-4f && abs(y) <= (q - 1) / 2 + 1e-4f) }
        val s = Project(clips = listOf(c)).split(5000)!!; assertEquals(s.clips[0].focusAt(5000), s.clips[1].focusAt(5000))
    }

    @Test fun `dời chỗ nối về phách`() {
        val p = Project(clips = listOf(clip("a", 9000).copy(outMs = 2100), clip("b", 9000).copy(outMs = 1800), clip("c", 1200))); val q = Director.snap(p, (0L..20_000L step 500).toList())
        assertEquals(2000L, q.startOf(1)); assertEquals(4000L, q.startOf(2)); assertEquals(1000L, q.clips[2].durMs)
    }

    @Test fun `đường đi của khung mượt và đứng yên khi mặt chỉ nhúc nhích`() {
        val still = Director.follow(List(20) { Triple(it * 200L, .5f + (it % 2) * .03f, .5f) }); assertTrue((0 until 20).all { still[it * 3 + 1] == .5f })
        val go = Director.follow(List(20) { Triple(it * 200L, it * .05f, .5f) }); assertTrue((1 until 20).all { go[it * 3 + 1] - go[it * 3 - 2] in 0f.. .07f })
    }
}
