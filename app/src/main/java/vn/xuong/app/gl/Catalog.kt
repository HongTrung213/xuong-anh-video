package vn.xuong.app.gl

import android.content.Context

class FxDef(val id: String, val name: String, val group: String, val amt: Float, val body: String)
class LookDef(val id: String, val name: String, val group: String, val l1: FloatArray, val shadow: FloatArray, val light: FloatArray, val gamma: FloatArray)

/** Đọc hiệu ứng, bộ lọc và chuyển cảnh từ assets/gl. Thêm hiệu ứng mới chỉ cần thêm một khối "//@" ở đó. */
class Catalog(read: (String) -> String) {
    val common = read("common.glsl")
    val color = read("color.glsl")
    val effects = blocks(read("effects.glsl")).map { (h, b) -> FxDef(h[0], h[1], h[2], h[3].toFloat(), b) }
    val transitions = blocks(read("transitions.glsl")).map { (h, b) -> FxDef(h[0], h[1], "", 1f, b) }
    val looks = read("looks.txt").trim().lines().map { line ->
        val p = line.split('|')
        fun v(i: Int) = p[i].trim().split(' ').map { it.toFloat() }.toFloatArray()
        LookDef(p[0], p[1], p[2], v(3), v(4), v(5), v(6))
    }
    private val fxById = effects.associateBy { it.id }
    private val trById = transitions.associateBy { it.id }
    private val lookById = looks.associateBy { it.id }

    fun fx(id: String) = fxById[id]
    fun transition(id: String) = trById[id]
    fun look(id: String?) = id?.let { lookById[it] }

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
