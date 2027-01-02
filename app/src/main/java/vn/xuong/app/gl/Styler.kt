package vn.xuong.app.gl

import vn.xuong.app.core.Adj
import vn.xuong.app.core.FxUse
import vn.xuong.app.core.Grade

/** Chạy chỉnh màu, bộ lọc và hiệu ứng trên một texture. Chỉ dùng trong luồng OpenGL. */
class Styler(val cat: Catalog) {
    private val programs = HashMap<String, Program>()
    private var a: Fbo? = null
    private var b: Fbo? = null

    fun program(key: String, fs: () -> String) = programs.getOrPut(key) { Program(PLAIN_VS, fs()) }

    private fun target(w: Int, h: Int, notTex: Int): Fbo {
        fun ok(f: Fbo?) = f != null && f.w == w && f.h == h
        if (!ok(a)) { a?.release(); a = Fbo(w, h) }
        if (a!!.tex != notTex) return a!!
        if (!ok(b)) { b?.release(); b = Fbo(w, h) }
        return b!!
    }

    /** Trả về texture kết quả: chính [tex] nếu không có gì để làm, hoặc texture tạm của Styler, sống tới lần gọi sau. */
    fun apply(tex: Int, w: Int, h: Int, grade: Grade, fx: List<FxUse>, time: Float): Int {
        var cur = tex
        if (!grade.isNeutral) {
            val out = target(w, h, cur)
            val p = program("color") { cat.common + cat.color }
            out.bind(); p.use(); common(p, cur, w, h, time)
            for (x in Adj.entries) p.f(x.uniform, grade[x])
            val l = cat.look(grade.look)
            p.f("uLook", if (l == null) 0f else grade.lookAmt)
            if (l != null) { p.v4("uL1", l.l1); p.v3("uLs", l.shadow); p.v3("uLh", l.light); p.v3("uLg", l.gamma)
                val m = l.film ?: PLAIN
                p.v4("uFm", floatArrayOf(if (l.film == null) 0f else 1f, m.grain, m.halo, l.l1[3])); p.v3("uFh", m.hue); p.v3("uFs", m.sat); p.v3("uBw", m.mono) }
            p.draw()
            cur = out.tex
        }
        for (u in fx) {
            val d = cat.fx(u.id) ?: continue
            val out = target(w, h, cur)
            val p = program("fx:" + d.id) { cat.common + d.body + "\nvoid main() { vec4 c = fx(vUv); gl_FragColor = vec4(clamp(c.rgb, 0.0, c.a), c.a); }" }
            out.bind(); p.use(); common(p, cur, w, h, time); p.f("uAmt", u.amt)
            p.draw()
            cur = out.tex
        }
        return cur
    }

    fun common(p: Program, tex: Int, w: Int, h: Int, time: Float) {
        p.tex("uTex", 0, tex); p.f("uRes", w.toFloat(), h.toFloat()); p.f("uTime", time)
    }

    fun copy(tex: Int, flip: Boolean) {
        val p = program(if (flip) "flip" else "copy") {
            "precision highp float; varying vec2 vUv; uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, ${if (flip) "vec2(vUv.x, 1.0 - vUv.y)" else "vUv"}); }"
        }
        p.use(); p.tex("uTex", 0, tex); p.draw()
    }

    private companion object { val PLAIN = Film(FloatArray(3), FloatArray(3), FloatArray(3), 0f, 0f) }

    fun release() {
        programs.values.forEach { it.release() }; programs.clear()
        a?.release(); b?.release(); a = null; b = null
    }
}
