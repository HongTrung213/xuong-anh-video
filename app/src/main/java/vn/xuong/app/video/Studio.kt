package vn.xuong.app.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import vn.xuong.app.ai.*
import vn.xuong.app.core.Adj
import vn.xuong.app.core.Media
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Các việc phân tích ảnh, video và âm thanh cho phần dựng tự động. [step] nhận tiến độ 0..1 và ném lỗi hủy khi người dùng dừng. */
class Studio(private val ctx: Context, private val step: (Float) -> Unit) {
    fun report(p: Float) = step(p)

    private class Look(val sharp: Float, val light: Float, val hash: Long, val small: FloatArray)

    private fun look(b: Bitmap): Look {
        val s = b.fitIn(200); val g = gray(s.pixels(), s.width, s.height); var sum = 0f; var sq = 0f; var n = 0
        for (y in 1 until g.h - 1) for (x in 1 until g.w - 1) { val l = 4 * g[x, y] - g[x - 1, y] - g[x + 1, y] - g[x, y - 1] - g[x, y + 1]; sum += l; sq += l * l; n++ }
        val sharp = if (n == 0) 0f else sq / n - (sum / n) * (sum / n)
        val mean = g.v.average().toFloat(); val burnt = g.v.count { it < .03f || it > .97f } / g.v.size.toFloat()
        val h = g.resize(18, 16).resize(9, 8); var hash = 0L
        for (y in 0..7) for (x in 0..7) hash = hash shl 1 or if (h[x, y] < h[x + 1, y]) 1L else 0L
        return Look(sharp, ((1 - abs(mean - .5f) * 1.6f) * (1 - burnt)).coerceIn(0f, 1f), hash, g.resize(24, 24).v)
    }

    /** Điểm của một khoảnh khắc: nét, sáng vừa, có mặt người và có chuyển động nhưng không rung lắc. */
    private fun moment(ms: Long, l: Look, faces: List<Face>, motion: Float): Moment {
        val top = faces.maxByOrNull { it.w * it.h }
        val area = faces.sumOf { (it.w * it.h).toDouble() }.toFloat()
        val score = min(1f, kotlin.math.sqrt(l.sharp) * 14) * .35f + l.light * .25f + (if (top == null) 0f else .22f + min(.13f, area)) + (if (motion < 0) .05f else if (motion < .25f) min(.15f, motion * 1.5f) else .03f)
        // Nhiều người thì nhìn vào giữa nhóm; giữ mặt cao hơn tâm khung một chút
        val x = if (faces.isEmpty()) .5f else (faces.minOf { it.x } + faces.maxOf { it.x + it.w }) / 2
        val y = if (faces.isEmpty()) .5f else (faces.minOf { it.y } + faces.maxOf { it.y + it.h }) / 2 + (top?.h ?: 0f) * .4f
        return Moment(ms, score, x, y.coerceIn(0f, 1f), if (faces.isEmpty()) 0f else faces.maxOf { it.x + it.w } - faces.minOf { it.x })
    }

    private fun faces(ai: Brain, b: Bitmap) = Vision.faces(ai, b).filter { it.w * it.h > .002f }

    /** Xem hết các nguồn. [from] là file người dùng chọn ban đầu, dùng để tra giờ chụp. */
    fun survey(clips: List<Clip>, from: List<Uri>): List<Take> = Brain.use(ctx) { ai ->
        clips.mapIndexedNotNull { i, c ->
            val done = i / clips.size.toFloat(); step(done)
            try {
                if (c.image) {
                    val b = Media.load(ctx, Uri.parse(c.uri), 960); val l = look(b)
                    Take(c, taken(from.getOrNull(i), true), listOf(moment(0, l, faces(ai, b), -1f)), l.sharp, l.hash, Vision.tone(ctx, ai, b))
                } else {
                    val got = ArrayList<Moment>(); var last: Look? = null; var best: Bitmap? = null; var top = -1f; var sharp = 0f
                    fun see(ms: Long, b: Bitmap): Boolean {
                        val l = look(b); val m = last?.let { p -> p.small.indices.sumOf { k -> abs(p.small[k] - l.small[k]).toDouble() }.toFloat() / p.small.size } ?: -1f
                        val q = moment(ms, l, faces(ai, b), m); got += q; last = l; sharp += l.sharp
                        if (q.score > top) { top = q.score; best = b }
                        step(done + min(1f, ms / c.srcMs.toFloat()) / clips.size); return true
                    }
                    sample(c, 24, 640, ::see)
                    val b = best ?: return@mapIndexedNotNull null
                    Take(c, taken(from.getOrNull(i), false), got, sharp / got.size, 0, Vision.tone(ctx, ai, b))
                }
            } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Exception) { Log.w("Xuong", "Không xem được ${c.uri}", e); null }
        }
    }

    /** Lấy khoảng [n] khung rải đều. Video chỉ có ít khung khóa thì đọc tuần tự. */
    private fun sample(c: Clip, n: Int, side: Int, see: (Long, Bitmap) -> Boolean) {
        var got = 0; val gap = max(700L, c.srcMs / n)
        if (c.srcMs > 6000) Scan.frames(ctx, Uri.parse(c.uri), 0, c.srcMs, gap, side) { t, b -> got++; see(t, b) }
        if (got < 3) Scan.frames(ctx, Uri.parse(c.uri), 0, c.srcMs, min(690L, max(150L, c.srcMs / 8)), side, see)
    }

    /** Giờ chụp, mili giây. Không có thì trả về 0 để giữ thứ tự đã chọn. */
    private fun taken(u: Uri?, image: Boolean): Long {
        if (u == null) return 0
        runCatching { ctx.contentResolver.query(u, arrayOf("datetaken"), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L } }.getOrNull()?.let { if (it > 0) return it }
        return runCatching {
            if (image) ctx.contentResolver.openInputStream(u)!!.use { ExifInterface(it).dateTimeOriginal ?: 0L }
            else MediaMetadataRetriever().run { try { setDataSource(ctx, u); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE) } finally { release() } }
                ?.let { SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(it)?.time }?.takeIf { it > 100_000_000_000 } ?: 0L
        }.getOrDefault(0L)
    }

    /** Phách của đoạn nhạc theo thời gian trên dòng thời gian, kể cả khi bài được lặp lại. */
    fun beats(s: Sound, total: Long): List<Long> {
        val x = Pcm.read(ctx, Uri.parse(s.uri), Beats.RATE, s.inMs, min(s.outMs, s.inMs + 5 * 60_000)) { step(-1f); true }
        val once = Beats.find(x).map { (it / s.speed).toLong() }; if (once.isEmpty()) return once
        val out = ArrayList<Long>(); var at = s.startMs
        do { out += once.map { it + at }; at += s.onceMs } while (s.loop && at < total)
        return out.filter { it in 0..total + 5000 }
    }

    fun tone(ai: Brain, c: Clip): Map<Adj, Float> {
        val b = if (c.image) Media.load(ctx, Uri.parse(c.uri), 960) else {
            var got: Bitmap? = null; val mid = (c.inMs + c.outMs) / 2
            Scan.frames(ctx, Uri.parse(c.uri), mid, c.outMs + 1000, 0, 640) { _, x -> got = x; false }
            got ?: error("Không đọc được hình của clip")
        }
        return Vision.tone(ctx, ai, b)
    }

    /** Điểm đổi cảnh bên trong phần đang dùng của clip. */
    fun scenes(c: Clip): List<Long> {
        val h = ArrayList<FloatArray>(); val ms = ArrayList<Long>(); val len = max(1L, c.outMs - c.inMs)
        Scan.frames(ctx, Uri.parse(c.uri), c.inMs, c.outMs, 0, 96) { t, b -> h += Scan.histogram(b.pixels()); ms += t; step(((t - c.inMs) / len.toFloat()).coerceIn(0f, 1f)); true }
        return Cuts.find(h, ms).filter { it - c.inMs > 300 && c.outMs - it > 300 }
    }

    /** Đường đi của khuôn mặt chính. Danh sách trống nếu không thấy mặt nào. */
    fun track(c: Clip): List<Float> = Brain.use(ctx) { ai ->
        val raw = ArrayList<Triple<Long, Float, Float>>(); var x = -1f; var y = 0f; val len = max(1L, c.outMs - c.inMs)
        fun see(t: Long, b: Bitmap): Boolean {
            val f = faces(ai, b)
            // Bám người đang theo; chỉ đổi sang người khác khi người cũ biến mất
            val m = if (x < 0) f.maxByOrNull { it.w * it.h } else f.minByOrNull { kotlin.math.hypot(it.cx - x, it.cy - y) - it.w * .5f }
            if (m != null) { x = m.cx; y = m.cy; raw += Triple(t, m.cx, (m.cy + m.h * .4f).coerceIn(0f, 1f)) }
            step(((t - c.inMs) / len.toFloat()).coerceIn(0f, 1f)); return true
        }
        if (c.image) see(0, Media.load(ctx, Uri.parse(c.uri), 960)) else Scan.frames(ctx, Uri.parse(c.uri), c.inMs, c.outMs, max(200L, len / 600), 640, ::see)
        Director.follow(raw)
    }

    private fun voice(uri: String, a: Long, b: Long) = Pcm.read(ctx, Uri.parse(uri), Ear.RATE, a, b) { step(-1f); true }

    /** Các đoạn của file gốc nên giữ khi bỏ khoảng lặng; trống nếu không nghe thấy tiếng nói. */
    fun talk(c: Clip): List<LongRange> {
        val pcm = voice(c.uri, c.inMs, c.outMs)
        return Lines.keep(Ear(ctx).use { it.speech(pcm, 300) }.map { it.first + c.inMs..it.last + c.inMs }, c.inMs, c.outMs)
    }

    /** Nguồn tiếng cần nghe: file, khoảng dùng, và vị trí trên dòng thời gian. */
    class Voiced(val uri: String, val inMs: Long, val outMs: Long, val startMs: Long, val speed: Float)

    fun captions(from: List<Voiced>, total: Long, chars: Int): List<Lines.Line> = Ear(ctx).use { ear ->
        val out = ArrayList<Lines.Line>(); val all = from.sumOf { it.outMs - it.inMs }.toFloat(); var before = 0L
        for (v in from) {
            // Đọc từng đoạn 3 phút để file dài không ngốn bộ nhớ
            var a = v.inMs
            while (a < v.outMs) {
                val b = if (v.outMs - a < 200_000) v.outMs else a + 180_000
                val pcm = voice(v.uri, a, b); val base = a
                val speech = ear.speech(pcm, 250)
                for (p in Lines.chunks(speech)) {
                    step(((before + base - v.inMs + p.first) / all).coerceIn(0f, 1f))
                    out += Lines.split(ear.words(pcm, p, speech), chars).map { l ->
                        fun t(ms: Long) = v.startMs + ((base + ms - v.inMs) / v.speed).toLong()
                        Lines.Line(t(l.startMs), t(min(l.endMs, p.last + 400)), l.text)
                    }
                }
                a = b
            }
            before += v.outMs - v.inMs
        }
        out.filter { it.startMs < total - 100 }.sortedBy { it.startMs }.map { Lines.Line(it.startMs, min(it.endMs, total), it.text) }
    }
}
