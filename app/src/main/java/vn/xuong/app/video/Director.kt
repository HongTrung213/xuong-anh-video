package vn.xuong.app.video

import vn.xuong.app.core.Adj
import vn.xuong.app.core.Grade
import vn.xuong.app.photo.newId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Kiểu dựng của Tự làm video: nhịp cắt, chuyển cảnh và màu. */
enum class Mood(val label: String, val note: String, val shotMs: Long, val every: Float, val trans: List<String>, val looks: List<String>, val moves: Float, val talk: Float) {
    FUN("Vui nhộn", "Cắt vừa, nhiều chuyển cảnh, màu tươi", 1700, .55f, listOf("left", "circle", "zoom", "up", "whip"), listOf("fresh", "clear", "candy"), 1f, .25f),
    CALM("Nhẹ nhàng", "Cảnh dài, hòa tan êm, màu ấm", 3300, .9f, listOf("fade", "blurx"), listOf("warm", "milk", "peach"), .7f, .2f),
    CINE("Điện ảnh", "Cảnh dài, qua màn đen, màu phim", 2900, .45f, listOf("fade", "black"), listOf("teal", "film90", "block"), .8f, .2f),
    FAST("Nhanh mạnh", "Cắt nhanh theo nhịp, màu đậm", 950, .3f, listOf("flash", "whip", "zoom", "glitchx"), listOf("drama", "block", "noirblue"), 1.4f, .1f),
}

/** Một khoảnh khắc đã chấm điểm trong ảnh hoặc video. [x], [y] là chỗ đáng nhìn nhất, theo tỉ lệ khung. */
class Moment(val ms: Long, val score: Float, val x: Float = .5f, val y: Float = .5f, val face: Float = 0f)

/** Một ảnh hoặc video nguồn sau khi phân tích. [taken] là lúc chụp; [hash] để nhận ra ảnh gần giống nhau. */
class Take(val clip: Clip, val taken: Long, val moments: List<Moment>, val sharp: Float, val hash: Long, val tone: Map<Adj, Float> = emptyMap())

/** Chọn cảnh, xếp thứ tự và cắt theo nhịp. Chỉ là phép tính nên thử được bằng unit test. */
object Director {
    /** Bỏ ảnh mờ và ảnh gần như trùng nhau, nhưng luôn chừa đủ để dựng. */
    fun sift(all: List<Take>): List<Take> {
        val pics = all.filter { it.clip.image }
        val mid = pics.map { it.sharp }.sorted().getOrElse(pics.size / 2) { 0f }
        var keep = all.filter { !it.clip.image || it.sharp >= mid * .22f }
        if (keep.size < min(3, all.size)) keep = all
        val out = ArrayList<Take>()
        for (t in keep.sortedByDescending { it.moments.maxOf { m -> m.score } }) if (!t.clip.image || out.none { it.clip.image && java.lang.Long.bitCount(it.hash xor t.hash) <= 7 }) out += t
        return all.filter { it in out }
    }

    private class Shot(val take: Take, val at: Moment, val order: Int, val rank: Float)

    /**
     * [beats] trống thì cắt theo nhịp đều. [seed] khác nhau cho ra bản dựng khác nhau từ cùng nguồn.
     * Độ dài thật có thể ngắn hơn [lenMs] nếu nguồn không đủ.
     */
    fun plan(takes: List<Take>, beats: List<Long>, mood: Mood, lenMs: Long, aspect: Aspect, seed: Int, music: Boolean): List<Clip> {
        val rnd = Random(seed * 7919 + 13); val src = sift(takes)
        if (src.isEmpty()) return emptyList()
        // Mỗi nguồn góp vài khoảnh khắc cách xa nhau; khoảnh khắc đầu của mỗi nguồn được ưu tiên để ai cũng có mặt
        val gap = (mood.shotMs * 1.25f).toLong(); val pool = ArrayList<Shot>()
        src.forEachIndexed { o, t ->
            val used = ArrayList<Moment>()
            for (m in t.moments.sortedByDescending { it.score + rnd.nextFloat() * .25f }) {
                if (used.any { abs(it.ms - m.ms) < gap }) continue
                pool += Shot(t, m, o, m.score + rnd.nextFloat() * .15f + if (used.isEmpty()) 2f else -.15f * used.size)
                used += m; if (t.clip.image) break
            }
        }
        val want0 = (lenMs / mood.shotMs.toFloat()).toInt().coerceAtLeast(1)
        val picked = pool.sortedByDescending { it.rank }.take(want0).sortedWith(compareBy({ it.take.taken }, { it.order }, { it.at.ms }))
        val shot = max(mood.shotMs, min(lenMs / picked.size, (mood.shotMs * 1.6f).toLong()))
        val trans = mood.trans.shuffled(rnd); val look = mood.looks[rnd.nextInt(mood.looks.size)]
        val out = ArrayList<Clip>(); val ends = HashMap<String, Long>(); var at = 0L; var turn = rnd.nextInt(4)
        for ((i, s) in picked.withIndex()) {
            val c = s.take.clip; val left = lenMs - at; if (left < 400) break
            val edge = i == 0 || i == picked.size - 1
            val wish = (shot * (if (edge) 1.25f else floatArrayOf(1f, .85f, 1.15f)[(i + seed) % 3])).toLong()
            val from = ends[c.uri] ?: 0L
            val room = if (c.image) 60_000L else c.srcMs - from
            if (room < 500) continue
            val dur = cut(at, min(wish, left), min(room, left), beats)
            // Đặt khoảnh khắc đẹp ở khoảng một phần ba đầu cảnh
            val start = if (c.image) 0 else (s.at.ms - dur / 3).coerceIn(from, max(from, c.srcMs - dur))
            if (!c.image) ends[c.uri] = start + dur
            val (fit, keep) = frame(c, aspect, s.at.face)
            val move = if (!c.image && !(mood == Mood.CALM && rnd.nextFloat() < .4f)) Move.NONE else if (s.at.face > 0) (if (turn++ % 2 == 0) Move.IN else Move.OUT) else listOf(Move.IN, Move.LEFT, Move.OUT, Move.RIGHT)[turn++ % 4]
            out += c.copy(id = newId(), srcMs = if (c.image) max(dur, 3000) else c.srcMs, inMs = start, outMs = start + dur, fit = fit, focus = if (keep) listOf(0f, s.at.x, s.at.y) else emptyList(),
                move = move, volume = if (music) mood.talk else 1f, grade = Grade(s.take.tone, look, .45f),
                trans = if (out.isNotEmpty() && rnd.nextFloat() < mood.every) trans[out.size % trans.size] else null, transMs = if (mood == Mood.CALM) 900 else if (mood == Mood.FAST) 300 else 500)
            at += dur
        }
        return out
    }

    /** Độ dài cảnh bắt đầu ở [at]: gần [wish] nhất mà kết thúc đúng phách, không quá [room]. */
    private fun cut(at: Long, wish: Long, room: Long, beats: List<Long>): Long {
        val best = beats.filter { it - at in max(350, wish / 2)..min(room, wish * 8 / 5) }.minByOrNull { abs(it - at - wish) }
        return if (best != null) best - at else min(wish, room)
    }

    /** Lấp đầy khung nếu không mất quá nhiều hình; có mặt người thì cho cắt mạnh hơn vì đã biết phải giữ chỗ nào. */
    private fun frame(c: Clip, a: Aspect, face: Float): Pair<Fit, Boolean> {
        if (a == Aspect.ORIGINAL) return Fit.BLUR to false
        val want = a.w / a.h.toFloat(); val have = c.w / c.h.toFloat(); val seen = min(want / have, have / want)
        return if (seen >= .5f || (face > 0 && face < seen * .8f)) Fit.FILL to true else Fit.BLUR to false
    }

    /** Dời điểm nối giữa các clip về phách gần nhất. Clip không đủ hình để kéo dài thì rút ngắn. */
    fun snap(p: Project, beats: List<Long>): Project {
        val out = ArrayList<Clip>(); var at = 0L
        for (c in p.clips) {
            val most = if (c.image) 60_000L else ((c.srcMs - c.inMs) / c.speed).toLong()
            val b = beats.filter { it - at in 250..most }.minByOrNull { abs(it - at - c.durMs) }
            if (b == null) { out += c; at += c.durMs; continue }
            val end = c.inMs + ((b - at) * c.speed).toLong()
            val n = c.copy(outMs = end, srcMs = max(c.srcMs, if (c.image) end else 0)); out += n; at += n.durMs
        }
        return p.copy(clips = out)
    }

    /** Thay clip [id] bằng các đoạn [keep] của file gốc. */
    fun carve(p: Project, id: String, keep: List<LongRange>): Project = p.copy(clips = p.clips.flatMap { c ->
        if (c.id != id || keep.isEmpty()) listOf(c) else keep.mapIndexed { i, r -> c.copy(inMs = r.first, outMs = r.last, id = if (i == 0) c.id else newId(), trans = if (i == 0) c.trans else null) }
    })

    /** Làm mượt đường đi của tâm khung: khung chỉ dời khi mặt đi khỏi vùng giữa, và dời từ từ. */
    fun follow(raw: List<Triple<Long, Float, Float>>, slack: Float = .06f): List<Float> {
        if (raw.isEmpty()) return emptyList()
        var x = raw[0].second; var y = raw[0].third; val hold = ArrayList<FloatArray>()
        for ((_, a, b) in raw) { if (abs(a - x) > slack) x = a - slack * Math.signum(a - x); if (abs(b - y) > slack) y = b - slack * Math.signum(b - y); hold += floatArrayOf(x, y) }
        val out = ArrayList<Float>()
        for (i in raw.indices) { var sx = 0f; var sy = 0f; var n = 0; for (j in max(0, i - 3)..min(raw.size - 1, i + 3)) { sx += hold[j][0]; sy += hold[j][1]; n++ }; out += raw[i].first.toFloat(); out += sx / n; out += sy / n }
        return out
    }
}
