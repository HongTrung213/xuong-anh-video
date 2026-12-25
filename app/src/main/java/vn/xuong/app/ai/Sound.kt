package vn.xuong.app.ai

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Tìm nhịp của một bài nhạc. Chỉ là phép tính trên mẫu âm thanh. */
object Beats {
    const val RATE = 11025
    private const val WIN = 512; private const val HOP = 128
    private const val FPS = RATE / HOP.toFloat()

    /** Độ nổi của từng thời điểm: năng lượng các dải tăng đột ngột bao nhiêu so với khung trước. */
    private fun onset(x: FloatArray): FloatArray {
        val n = max(0, (x.size - WIN) / HOP); val o = FloatArray(n)
        val bands = 24; val edge = IntArray(bands + 1) { i -> (2 * Math.pow(WIN / 4.0, i / bands.toDouble())).toInt().coerceAtLeast(i + 1) }
        var last = FloatArray(bands); val re = FloatArray(WIN); val im = FloatArray(WIN)
        for (t in 0 until n) {
            for (i in 0 until WIN) { re[i] = x[t * HOP + i] * (.5f - .5f * cos(2 * PI.toFloat() * i / WIN)); im[i] = 0f }
            fft(re, im)
            val now = FloatArray(bands) { b -> var s = 0f; for (k in edge[b] until max(edge[b] + 1, edge[b + 1])) s += re[k] * re[k] + im[k] * im[k]; ln(1e-4f + s) }
            if (t > 0) for (b in 0 until bands) o[t] += max(0f, now[b] - last[b])
            last = now
        }
        // Trừ mức nền quanh đó rồi đưa về cùng thang
        val base = Plane(max(1, n), 1, if (n == 0) FloatArray(1) else o.copyOf()).box((FPS / 2).toInt()).v
        for (i in 0 until n) o[i] = max(0f, o[i] - base[i])
        val dev = sqrt(o.fold(0f) { a, v -> a + v * v } / max(1, n)); if (dev > 0) for (i in o.indices) o[i] /= dev
        return o
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size; var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b } }
        var len = 2
        while (len <= n) {
            val h = len / 2; val a = -2 * PI / len
            for (k in 0 until h) { val c = cos(a * k).toFloat(); val s = sin(a * k).toFloat()
                var i = k; while (i < n) { val r = re[i + h] * c - im[i + h] * s; val m = re[i + h] * s + im[i + h] * c; re[i + h] = re[i] - r; im[i + h] = im[i] - m; re[i] += r; im[i] += m; i += len } }
            len *= 2
        }
    }

    /** Thời điểm các phách, mili giây. Danh sách trống nếu bài không có nhịp rõ. */
    fun find(x: FloatArray): List<Long> {
        val o = onset(x); val n = o.size; if (n < FPS * 4) return emptyList()
        // Chu kỳ phách: tự tương quan, ưu tiên quanh 120 phách một phút
        val lo = (FPS * 60 / 190).toInt(); val hi = (FPS * 60 / 60).toInt(); var best = 0f; var per = 0; var all = 0f
        fun corr(l: Int): Float { var s = 0f; for (i in l until n) s += o[i] * o[i - l]; return s / (n - l) }
        val zero = corr(0)
        for (l in lo..min(hi, n / 3)) { val c = corr(l); all = max(all, c); val z = ln(l * 120 / (FPS * 60)) / ln(2f); val s = c * kotlin.math.exp(-.5f * z * z / .81f); if (s > best) { best = s; per = l } }
        if (per == 0 || all < zero * .06f) return emptyList()
        // Quy hoạch động: chuỗi phách vừa rơi vào chỗ nổi vừa cách đều nhau
        val score = o.copyOf(); val from = IntArray(n) { -1 }
        for (i in 0 until n) { var b = 0f; var f = -1
            for (p in i - per * 2..i - per / 2) if (p >= 0) { val z = ln((i - p) / per.toFloat()); val s = score[p] - 100f * z * z; if (s > b) { b = s; f = p } }
            score[i] += b; from[i] = f }
        var i = (max(0, n - per * 2) until n).maxBy { score[it] }; val out = ArrayList<Long>()
        while (i >= 0) { out += ((i * HOP + WIN / 2) * 1000L / RATE); i = from[i] }
        return out.reversed()
    }
}

/** Gom từ nghe được thành các dòng phụ đề ngắn. */
object Lines {
    class Line(val startMs: Long, val endMs: Long, val text: String)

    /** Ghép các đoạn nói thành khối đủ dài để mô hình hiểu ngữ cảnh, nhưng không quá [max] mili giây. */
    fun chunks(speech: List<LongRange>, max: Long = 12_000): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (s in speech) {
            val l = out.lastOrNull()
            if (l != null && s.last - l.first <= max && s.first - l.last < 1200) { out[out.size - 1] = l.first..s.last; continue }
            // Nói liền một mạch quá dài thì chia đều
            val len = s.last - s.first; val n = ((len + 24_999) / 25_000).toInt().coerceAtLeast(1)
            for (k in 0 until n) out += (s.first + len * k / n)..(s.first + len * (k + 1) / n)
        }
        return out
    }

    /**
     * Rải các từ của [text] lên những chỗ có tiếng nói trong [part]. Tiếng Việt đọc từng âm tiết gần đều nhau,
     * nên mỗi từ chiếm phần thời gian gần bằng nhau, từ dài nhỉnh hơn một chút; chỗ ngưng được chừa ra.
     */
    fun spread(text: String, part: LongRange, speech: List<LongRange>): List<Word> {
        val w = text.replace("<unk>", " ").split(Regex("\\s+")).filter { it.isNotEmpty() && it != "unk" }; if (w.isEmpty()) return emptyList()
        val on = speech.map { max(it.first, part.first)..min(it.last, part.last) }.filter { it.last > it.first }.ifEmpty { listOf(part) }
        val size = w.map { 2f + it.length * .3f }; val all = size.sum(); val total = on.sumOf { it.last - it.first }
        fun at(share: Float, end: Boolean): Long { var left = (share * total).toLong()
            for (r in on) { val d = r.last - r.first; if (left < d || end && left <= d) return r.first + left; left -= d }
            return on.last().last }
        var s = 0f; return w.mapIndexed { i, t -> val a = at(s / all, false); s += size[i]; Word(a, max(a, at(s / all, true)), t) }
    }

    fun split(words: List<Word>, chars: Int): List<Line> {
        val out = ArrayList<Line>(); var cur = ArrayList<Word>()
        fun flush() { if (cur.isNotEmpty()) out += Line(cur[0].startMs, max(cur.last().endMs, cur[0].startMs + 400), cur.joinToString(" ") { it.text }); cur = ArrayList() }
        for (w in words) {
            val size = cur.sumOf { it.text.length + 1 } + w.text.length
            if (cur.isNotEmpty() && (size > chars || w.startMs - cur.last().endMs > 700 || w.endMs - cur[0].startMs > 5000)) flush()
            cur += w
            val end = w.text.last()
            if (end in ".?!" || end == ',' && size > chars * .6f) flush()
        }
        flush()
        // Dòng cuối chỉ có một từ trông rất vụn: nhập vào dòng trước nếu còn chỗ
        val tidy = ArrayList<Line>()
        for (l in out) { val p = tidy.lastOrNull(); if (p != null && ' ' !in l.text && l.startMs - p.endMs < 300 && p.text.length + l.text.length < chars * 1.3f) tidy[tidy.size - 1] = Line(p.startMs, l.endMs, p.text + " " + l.text) else tidy += l }
        return tidy.mapIndexed { i, l -> val next = tidy.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE; val e = min(max(l.endMs + 250, l.startMs + 900), next); Line(l.startMs, max(l.startMs + 200, e), l.text) }
    }

    /** Các đoạn nên giữ khi cắt khoảng lặng, trong khoảng [from]..[to] của file gốc. */
    fun keep(speech: List<LongRange>, from: Long, to: Long, pad: Long = 140, gap: Long = 500): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (s in speech) {
            val a = max(from, s.first - pad); val b = min(to, s.last + pad * 2); if (b - a < 200) continue
            val l = out.lastOrNull(); if (l != null && a - l.last < gap) out[out.size - 1] = l.first..max(l.last, b) else out += a..b
        }
        // Đầu và cuối gần sát thì giữ luôn cho khỏi cụt
        if (out.isNotEmpty()) { if (out[0].first - from < gap) out[0] = from..out[0].last; if (to - out.last().last < gap) out[out.size - 1] = out.last().first..to }
        return out
    }
}

/** Tìm chỗ đổi cảnh từ biểu đồ màu của từng khung hình. */
object Cuts {
    /** [hist] là biểu đồ màu đã chuẩn hóa của từng khung, [ms] là thời điểm. Cảnh ngắn hơn [min] bị bỏ qua. */
    fun find(hist: List<FloatArray>, ms: List<Long>, min: Long = 600): List<Long> {
        val d = FloatArray(hist.size); for (i in 1 until hist.size) for (k in hist[i].indices) d[i] += abs(hist[i][k] - hist[i - 1][k]) / 2
        val out = ArrayList<Long>(); var last = ms.firstOrNull() ?: 0
        for (i in 1 until d.size) {
            var s = 0f; var n = 0; for (j in max(1, i - 12)..min(d.size - 1, i + 12)) if (abs(j - i) > 1) { s += d[j]; n++ }
            val near = if (n == 0) 0f else s / n
            // Lấy đúng khung có mức đổi lớn nhất trong cụm; cảnh quay nhanh có mức nền cao nên cần vượt xa mức nền
            if (d[i] > .32f && d[i] > near * 4 && d[i] >= (d.getOrNull(i + 1) ?: 0f) && d[i] >= d[i - 1] && ms[i] - last >= min) { out += ms[i]; last = ms[i] }
        }
        return out
    }
}
