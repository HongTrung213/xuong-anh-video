package vn.xuong.app.gl

import android.content.Context

class FxDef(val id: String, val name: String, val group: String, val amt: Float, val body: String)
class LookDef(val id: String, val name: String, val group: String, val l1: FloatArray, val shadow: FloatArray, val light: FloatArray, val gamma: FloatArray, val film: Film? = null)
/** Phần riêng của màu phim: đổi sắc và độ tươi của lục, lam, đỏ; [mono] là trọng số khi phim đen trắng. */
class Film(val hue: FloatArray, val sat: FloatArray, val mono: FloatArray, val grain: Float, val halo: Float)

/** Đọc hiệu ứng, bộ lọc và chuyển cảnh từ assets/gl. Thêm hiệu ứng mới chỉ cần thêm một khối "//@" ở đó. */
class Catalog(read: (String) -> String) {
    val common = read("common.glsl")
    val color = read("color.glsl")
    val effects = blocks(read("effects.glsl")).map { (h, b) -> FxDef(h[0], h[1], h[2], h[3].toFloat(), b) }
    val transitions = blocks(read("transitions.glsl")).map { (h, b) -> FxDef(h[0], h[1], "", 1f, b) }
    val looks = rows(read("looks.txt"), 1f) { p, v -> LookDef(p[0], p[1], p[2], v(3), v(4), v(5), v(6)) } +
        rows(read("films.txt"), .01f) { p, v -> LookDef(p[0], p[1], p[2], v(3), v(4), v(5), v(6), Film(v(7), v(8), FloatArray(3), v(9)[0], v(9)[1])) } +
        rows(read("films_bw.txt"), .01f) { p, v -> val a = v(3); LookDef(p[0], p[1], p[2], floatArrayOf(a[0], a[1], 0f, a[2]), v(5), v(6), floatArrayOf(1f, 1f, 1f), Film(FloatArray(3), FloatArray(3), v(4), v(7)[0], v(7)[1])) }
    private val fxById = effects.associateBy { it.id }
    private val trById = transitions.associateBy { it.id }
    private val lookById = looks.associateBy { it.id }

    fun fx(id: String) = fxById[id]
    fun transition(id: String) = trById[id]
    fun look(id: String?) = id?.let { lookById[it] }

    private fun rows(s: String, unit: Float, make: (List<String>, (Int) -> FloatArray) -> LookDef) = s.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
        val p = line.split('|')
        make(p) { i -> p[i].trim().split(Regex(" +")).map { it.toFloat() * unit }.toFloatArray() }
    }

    private fun blocks(s: String) = s.split(Regex("(?m)^//@ ")).drop(1).map {
        val nl = it.indexOf('\n')
        it.substring(0, nl).trim().split('|') to it.substring(nl + 1)
    }

    companion object {
        @Volatile private var inst: Catalog? = null
        fun get(ctx: Context): Catalog = inst ?: synchronized(this) {
            inst ?: Catalog { f -> ctx.applicationContext.assets.open("gl/$f").bufferedReader().use { it.readText() } }.also { inst = it }
        }
    }
}
