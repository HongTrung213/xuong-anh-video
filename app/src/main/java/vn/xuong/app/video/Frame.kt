package vn.xuong.app.video

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.opengl.GLES20.*
import android.opengl.Matrix
import vn.xuong.app.core.SpecDraw
import vn.xuong.app.gl.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Nguồn hình của một khung: texture thường hoặc texture từ bộ giải mã. */
class Source(val tex: Int, val oes: Boolean, val st: FloatArray)

/**
 * Dựng một khung hình hoàn chỉnh của video: đặt hình vào khung, màu, hiệu ứng, chuyển cảnh rồi chữ.
 * Xem trước và xuất file dùng chung lớp này nên kết quả giống nhau.
 */
class FrameRenderer(private val ctx: Context) {
    private val cat = Catalog.get(ctx)
    private val styler = Styler(cat)
    private val specs = SpecDraw.get(ctx)
    private var base: Fbo? = null
    private var mixed: Fbo? = null
    private var tinyA: Fbo? = null
    private var tinyB: Fbo? = null
    private var last: Fbo? = null
    private var stage: Fbo? = null
    private var layer: Fbo? = null
    private var lastOwner: String? = null
    private class Tex(val id: Int, val w: Float, val h: Float, var used: Long)
    private val overlays = HashMap<Any, Tex>()
    private var tick = 0L

    private fun fit(f: Fbo?, w: Int, h: Int): Fbo = if (f != null && f.w == w && f.h == h) f else { f?.release(); Fbo(w, h) }

    private fun place(src: Source, c: Clip, cover: Boolean, outW: Float, outH: Float, zoom: Float, panX: Float, panY: Float, fbo: Fbo, bg: Int, color: Float) {
        val odd = c.turns % 2 == 1
        val vw = (if (odd) c.h else c.w).toFloat(); val vh = (if (odd) c.w else c.h).toFloat()
        val k = (if (cover) max(outW / vw, outH / vh) else min(outW / vw, outH / vh)) * zoom
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, .5f, .5f, 0f)
        Matrix.scaleM(m, 0, (if (c.flip) -1 else 1) / (c.w * k), 1 / (c.h * k), 1f)
        Matrix.rotateM(m, 0, 90f * c.turns, 0f, 0f, 1f)
        Matrix.translateM(m, 0, -panX * outW, panY * outH, 0f)
        Matrix.scaleM(m, 0, outW, outH, 1f)
        Matrix.translateM(m, 0, -.5f, -.5f, 0f)
        val p = styler.program(if (src.oes) "base-oes" else "base") {
            (if (src.oes) "#extension GL_OES_EGL_image_external : require\n" else "") + """
            precision highp float; varying vec2 vUv;
            uniform ${if (src.oes) "samplerExternalOES" else "sampler2D"} uSrc; uniform sampler2D uTex; uniform mat4 uSt, uInv; uniform float uBg, uColor;
            void main() {
              vec2 u = (uInv * vec4(vUv, 0.0, 1.0)).xy;
              vec4 b = uBg > 0.5 ? vec4(texture2D(uTex, vUv).rgb * 0.62, 1.0) : vec4(vec3(uColor), 1.0);
              vec4 c = texture2D(uSrc, (uSt * vec4(clamp(u, 0.001, 0.999), 0.0, 1.0)).xy);
              float i = step(0.0, u.x) * step(u.x, 1.0) * step(0.0, u.y) * step(u.y, 1.0);
              gl_FragColor = vec4(mix(b.rgb, c.rgb + b.rgb * (1.0 - c.a), i), 1.0);
            }"""
        }
        fbo.bind(); p.use()
        p.tex("uTex", 1, bg); p.tex("uSrc", 0, src.tex, src.oes)
        p.m4("uSt", src.st); p.m4("uInv", m); p.f("uBg", if (bg != 0) 1f else 0f); p.f("uColor", color)
        p.draw()
    }

    /** Vẽ vào khung đích do [bind] chọn. [localMs] tính từ đầu clip, theo thời gian đã đổi tốc độ. */
    fun render(pr: Project, i: Int, localMs: Long, src: Source, w: Int, h: Int, pips: List<Pair<Pip, Source>> = emptyList(), bind: () -> Unit) {
        val c = pr.clips[i]
        glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glDisable(GL_SCISSOR_TEST); glDisable(GL_CULL_FACE)
        val fw = w.toFloat(); val fh = h.toFloat()
        var bg = 0
        if (c.fit == Fit.BLUR) {
            val tw = 96; val th = max(8, 96 * h / w)
            tinyA = fit(tinyA, tw, th); tinyB = fit(tinyB, tw, th)
            place(src, c, true, fw, fh, 1.1f, 0f, 0f, tinyA!!, 0, 0f)
            val p = styler.program("soft") { cat.common + "void main() { gl_FragColor = disc(vUv, 0.12); }" }
            for ((a, b) in listOf(tinyA!! to tinyB!!, tinyB!! to tinyA!!)) { b.bind(); p.use(); styler.common(p, a.tex, tw, th, 0f); p.draw() }
            bg = tinyA!!.tex
        }
        base = fit(base, w, h)
        place(src, c, c.fit == Fit.FILL, fw, fh, c.zoom, c.panX, c.panY, base!!, bg, if (c.fit == Fit.WHITE) 1f else 0f)
        val now = pr.startOf(i) + localMs
        var cur = styler.apply(base!!.tex, w, h, c.grade, c.fx, (now % 600_000) / 1000f)

        val tm = pr.transMs(i)
        val prev = last
        if (tm > 0 && localMs < tm && prev != null && lastOwner == pr.clips[i - 1].id && prev.w == w && prev.h == h) {
            val d = cat.transition(c.trans!!)
            if (d != null) {
                mixed = fit(mixed, w, h)
                val p = styler.program("tr:" + d.id) {
                    cat.common + "uniform sampler2D uPrev; uniform float uP;\nvec4 A(vec2 u) { return texture2D(uPrev, mirrorUv(u)); }\nvec4 B(vec2 u) { return texture2D(uTex, mirrorUv(u)); }\n" +
                        d.body + "\nvoid main() { gl_FragColor = vec4(tr(vUv, uP).rgb, 1.0); }"
                }
                val x = (localMs / tm.toFloat()).coerceIn(0f, 1f)
                mixed!!.bind(); p.use(); styler.common(p, cur, w, h, now / 1000f); p.tex("uPrev", 1, prev.tex); p.f("uP", x * x * (3 - 2 * x))
                p.draw()
                cur = mixed!!.tex
            }
        }
        if (pr.transMs(i + 1) > 0 && c.durMs - localMs < 400) {
            last = fit(last, w, h); last!!.bind(); styler.copy(cur, false); lastOwner = c.id
        }

        if (pips.isNotEmpty()) {
            stage = fit(stage, w, h); stage!!.bind(); styler.copy(cur, false)
            for ((q, s) in pips.sortedBy { it.first.lane }) drawPip(q, s, now, w, h)
            cur = stage!!.tex
        }
        bind()
        styler.copy(cur, false)
        drawOverlays(pr, now, w, h)
    }

    /** Hình chồng: lấy hình, xóa phông, chỉnh màu ở đúng cỡ sẽ hiện, rồi đặt lên [stage]. */
    private fun drawPip(q: Pip, src: Source, now: Long, w: Int, h: Int) {
        val short = min(w, h).toFloat(); val c = q.clip
        val a = animate(q.anim, now - q.startMs, q.endMs - now)
        val (bw, bh) = q.box
        val pw = bw * q.size * short; val ph = bh * q.size * short
        val k = min(1f, 2.5f * short / max(pw, ph))
        val lw = max(2, (pw * k).roundToInt()); val lh = max(2, (ph * k).roundToInt())
        layer = fit(layer, lw, lh)
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, .5f, .5f, 0f)
        Matrix.scaleM(m, 0, if (c.flip) -1f else 1f, 1f, 1f)
        Matrix.rotateM(m, 0, 90f * c.turns, 0f, 0f, 1f)
        Matrix.translateM(m, 0, -.5f, -.5f, 0f)
        val p = styler.program(if (src.oes) "pip-oes" else "pip") {
            (if (src.oes) "#extension GL_OES_EGL_image_external : require\n" else "") + """
            precision highp float; varying vec2 vUv;
            uniform ${if (src.oes) "samplerExternalOES" else "sampler2D"} uSrc; uniform mat4 uSt, uTurn; uniform vec3 uKey; uniform float uKeyAmt;
            vec2 chroma(vec3 c) { return vec2(dot(c, vec3(-0.169, -0.331, 0.5)), dot(c, vec3(0.5, -0.419, -0.081))); }
            void main() {
              vec4 c = texture2D(uSrc, (uSt * vec4(clamp((uTurn * vec4(vUv, 0.0, 1.0)).xy, 0.001, 0.999), 0.0, 1.0)).xy);
              if (uKeyAmt > 0.0) {
                float d = distance(chroma(c.rgb), chroma(uKey)), r = uKeyAmt * 0.5;
                float keep = smoothstep(r, r + 0.1, d);
                float spill = 1.0 - smoothstep(r, r + 0.3, d);
                if (uKey.g > uKey.b) c.g = mix(c.g, min(c.g, max(c.r, c.b)), spill); else c.b = mix(c.b, min(c.b, max(c.r, c.g)), spill);
                c *= keep;
              }
              gl_FragColor = c;
            }"""
        }
        layer!!.bind(); p.use()
        p.tex("uSrc", 0, src.tex, src.oes); p.m4("uSt", src.st); p.m4("uTurn", m)
        val key = q.key ?: 0
        p.v3("uKey", floatArrayOf((key shr 16 and 255) / 255f, (key shr 8 and 255) / 255f, (key and 255) / 255f)); p.f("uKeyAmt", if (q.key == null) 0f else max(.02f, q.keyAmt))
        p.draw()
        val tex = styler.apply(layer!!.tex, lw, lh, c.grade, c.fx, (now % 600_000) / 1000f)

        val tw = pw * a.scale; val th = ph * a.scale
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, .5f, .5f, 0f)
        Matrix.scaleM(m, 0, 1 / tw, 1 / th, 1f)
        Matrix.rotateM(m, 0, q.rot + a.rot, 0f, 0f, 1f)
        Matrix.translateM(m, 0, -(q.cx + a.dx) * w, -(1 - q.cy - a.dy) * h, 0f)
        Matrix.scaleM(m, 0, w.toFloat(), h.toFloat(), 1f)
        val o = styler.program("pip-put") {
            """precision highp float; varying vec2 vUv; uniform sampler2D uTex; uniform mat4 uInv; uniform float uAlpha, uRound; uniform vec2 uSize;
            void main() {
              vec2 u = (uInv * vec4(vUv, 0.0, 1.0)).xy;
              float r = uRound * 0.5 * min(uSize.x, uSize.y);
              vec2 d = abs(u - 0.5) * uSize - uSize * 0.5 + r;
              float e = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
              gl_FragColor = texture2D(uTex, clamp(u, 0.0, 1.0)) * uAlpha * clamp(0.5 - e, 0.0, 1.0);
            }"""
        }
        stage!!.bind(false)
        glEnable(GL_BLEND)
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE)
        o.use(); o.tex("uTex", 0, tex); o.m4("uInv", m); o.f("uAlpha", q.opacity * a.alpha); o.f("uRound", q.round); o.f("uSize", tw, th); o.draw()
        glDisable(GL_BLEND)
    }

    private fun drawOverlays(pr: Project, now: Long, w: Int, h: Int) {
        tick++
        val short = min(w, h).toFloat()
        val p = styler.program("overlay") {
            "precision highp float; varying vec2 vUv; uniform sampler2D uTex; uniform mat4 uInv; uniform float uAlpha; void main() { vec2 u = (uInv * vec4(vUv, 0.0, 1.0)).xy; float i = step(0.0, u.x) * step(u.x, 1.0) * step(0.0, u.y) * step(u.y, 1.0); gl_FragColor = texture2D(uTex, u) * uAlpha * i; }"
        }
        for (o in pr.overlays) {
            if (now < o.startMs || now >= o.endMs) continue
            val t = texture(o, short) ?: continue
            val a = animate(o.anim, now - o.startMs, o.endMs - now)
            val tw = t.w * o.size * short * a.scale; val th = t.h * o.size * short * a.scale
            val m = FloatArray(16)
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, .5f, .5f, 0f)
            Matrix.scaleM(m, 0, 1 / tw, -1 / th, 1f)
            Matrix.rotateM(m, 0, o.rot + a.rot, 0f, 0f, 1f)
            Matrix.translateM(m, 0, -(o.cx + a.dx) * w, -(1 - o.cy - a.dy) * h, 0f)
            Matrix.scaleM(m, 0, w.toFloat(), h.toFloat(), 1f)
            glEnable(GL_BLEND)
            glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE)
            p.use(); p.tex("uTex", 0, t.id); p.m4("uInv", m); p.f("uAlpha", o.opacity * a.alpha); p.draw()
            glDisable(GL_BLEND)
        }
        if (overlays.size > 12) overlays.entries.removeAll { (_, v) -> (tick - v.used > 200).also { if (it) deleteTexture(v.id) } }
    }

    /** Kích thước trong [Tex] tính theo bội số của cỡ chữ. */
    private fun texture(o: Overlay, short: Float): Tex? {
        val spec = o.spec
        val key: Any
        if (spec != null) {
            val step = 1.3f.pow(kotlin.math.ceil(kotlin.math.ln((o.size * short).coerceIn(12f, 500f)) / kotlin.math.ln(1.3f)))
            key = spec to step.roundToInt()
            overlays[key]?.let { it.used = tick; return it }
            val b = specs.render(spec, step, 2048)
            val u = specs.render(spec, 60f, 4096)
            return Tex(uploadTexture(b), u.width / 60f, u.height / 60f, tick).also { overlays[key] = it }
        }
        key = o.image ?: return null
        overlays[key]?.let { it.used = tick; return it }
        val b = BitmapFactory.decodeFile(Uri.parse(key).path) ?: return null
        val k = 4f / max(b.width, b.height)
        return Tex(uploadTexture(b), b.width * k, b.height * k, tick).also { overlays[key] = it }
    }

    fun forgetLast() { lastOwner = null }

    fun release() {
        styler.release()
        listOf(base, mixed, tinyA, tinyB, last, stage, layer).forEach { it?.release() }
        base = null; mixed = null; tinyA = null; tinyB = null; last = null; stage = null; layer = null
        overlays.values.forEach { deleteTexture(it.id) }; overlays.clear()
    }

    companion object {
        val UPRIGHT = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        /** Dành cho ảnh tải bằng [uploadTexture], hàng đầu nằm ở v = 0. */
        val FLIPPED = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, 1f, 0f); Matrix.scaleM(it, 0, 1f, -1f, 1f) }
        fun overlayBox(ctx: Context, o: Overlay): Pair<Float, Float> {
            o.spec?.let { val b = SpecDraw.get(ctx).render(it, 60f); return b.width / 60f to b.height / 60f }
            val op = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(o.image?.let { Uri.parse(it).path }, op)
            val k = 4f / max(1, max(abs(op.outWidth), abs(op.outHeight)))
            return abs(op.outWidth) * k to abs(op.outHeight) * k
        }
    }
}
