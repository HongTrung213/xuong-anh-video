package vn.xuong.app.video

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.opengl.GLES20.*
import android.opengl.Matrix
import vn.xuong.app.ai.Brain
import vn.xuong.app.ai.Vision
import vn.xuong.app.core.Flow
import vn.xuong.app.core.SpecDraw
import vn.xuong.app.core.TextSpec
import vn.xuong.app.core.arrange
import vn.xuong.app.gl.*
import java.nio.ByteBuffer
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
    fun render(pr: Project, i: Int, localMs: Long, raw: Source, w: Int, h: Int, pips: List<Pair<Pip, Source>> = emptyList(), bind: () -> Unit) {
        val c = pr.clips[i]
        val src = matte(raw, c, localMs)
        glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glDisable(GL_SCISSOR_TEST); glDisable(GL_CULL_FACE)
        val fw = w.toFloat(); val fh = h.toFloat()
        var bg = 0
        if (c.fit == Fit.BLUR && c.cut != Cut.REMOVE) {
            val tw = 96; val th = max(8, 96 * h / w)
            tinyA = fit(tinyA, tw, th); tinyB = fit(tinyB, tw, th)
            place(src, c, true, fw, fh, 1.1f, 0f, 0f, tinyA!!, 0, 0f)
            val p = styler.program("soft") { cat.common + "void main() { gl_FragColor = disc(vUv, 0.12); }" }
            for ((a, b) in listOf(tinyA!! to tinyB!!, tinyB!! to tinyA!!)) { b.bind(); p.use(); styler.common(p, a.tex, tw, th, 0f); p.draw() }
            bg = tinyA!!.tex
        }
        base = fit(base, w, h)
        val (zoom, panX, panY) = c.shot(localMs, fw, fh)
        place(src, c, c.fit == Fit.FILL, fw, fh, zoom, panX, panY, base!!, bg, if (c.fit == Fit.WHITE) 1f else 0f)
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
            for ((q, s) in pips.sortedBy { it.first.lane }) drawPip(q, matte(s, q.clip, now - q.startMs), now, w, h)
            cur = stage!!.tex
        }
        bind()
        styler.copy(cur, false)
        drawOverlays(pr, now, w, h)
    }

    private class Cutter(val full: Fbo, val out: Fbo, val small: Fbo, val tex: Int) { var mask: FloatArray? = null; var ms = -1L; var used = 0L }
    private val cutters = HashMap<String, Cutter>()
    private var brain: Brain? = null
    private val seen = ByteBuffer.allocateDirect(MASK * MASK * 4)
    private val bytes = ByteBuffer.allocateDirect(MASK * MASK)

    /** Tách người khỏi nền của khung hình đang có. Trả về chính [src] nếu clip không bật tách nền. */
    private fun matte(src: Source, c: Clip, localMs: Long): Source {
        if (c.cut == Cut.NONE) return src
        glDisable(GL_BLEND)
        val k = min(1f, 1280f / max(c.w, c.h)); val w = max(2, (c.w * k).roundToInt()); val h = max(2, (c.h * k).roundToInt())
        // Bộ giải mã và bộ nhớ có hạn: chỉ giữ các clip vừa dùng
        cutters.entries.removeAll { (id, x) -> (id != c.id && tick - x.used > 60).also { if (it) drop(x) } }
        var t = cutters[c.id]
        if (t == null || t.full.w != w || t.full.h != h) { t?.let(::drop); t = Cutter(Fbo(w, h), Fbo(w, h), Fbo(MASK, MASK), newTexture()); cutters[c.id] = t }
        t.used = tick
        val raw = styler.program(if (src.oes) "raw-oes" else "raw") { (if (src.oes) "#extension GL_OES_EGL_image_external : require\n" else "") +
            "precision highp float; varying vec2 vUv; uniform ${if (src.oes) "samplerExternalOES" else "sampler2D"} uSrc; uniform mat4 uSt; void main() { gl_FragColor = texture2D(uSrc, (uSt * vec4(vUv, 0.0, 1.0)).xy); }" }
        t.full.bind(); raw.use(); raw.tex("uSrc", 0, src.tex, src.oes); raw.m4("uSt", src.st); raw.draw()
        t.small.bind(); styler.copy(t.full.tex, true)
        glPixelStorei(GL_PACK_ALIGNMENT, 1); seen.clear(); glReadPixels(0, 0, MASK, MASK, GL_RGBA, GL_UNSIGNED_BYTE, seen)
        val px = IntArray(MASK * MASK) { i -> -0x1000000 or (seen.get(i * 4).toInt() and 255 shl 16) or (seen.get(i * 4 + 1).toInt() and 255 shl 8) or (seen.get(i * 4 + 2).toInt() and 255) }
        val now = Vision.person(brain ?: Brain(ctx).also { brain = it }, px).v
        // Pha với khung trước cho viền khỏi rung; nhảy xa thì bỏ khung cũ
        val old = t.mask; if (old != null && localMs - t.ms in 0..200) for (i in now.indices) now[i] = now[i] * .65f + old[i] * .35f
        t.mask = now; t.ms = localMs
        bytes.clear(); for (y in MASK - 1 downTo 0) for (x in 0 until MASK) bytes.put((now[y * MASK + x].coerceIn(0f, 1f) * 255).toInt().toByte())
        bytes.rewind(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t.tex); glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_LUMINANCE, MASK, MASK, 0, GL_LUMINANCE, GL_UNSIGNED_BYTE, bytes); glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        val p = styler.program("matte") { cat.common + "uniform sampler2D uMask; uniform float uBlur; void main() { float a = smoothstep(0.35, 0.75, texture2D(uMask, vUv).r); vec4 c = texture2D(uTex, vUv); gl_FragColor = uBlur > 0.5 ? mix(disc(vUv, 0.035), c, a) : c * a; }" }
        t.out.bind(); p.use(); styler.common(p, t.full.tex, w, h, 0f); p.tex("uMask", 1, t.tex); p.f("uBlur", if (c.cut == Cut.BLUR) 1f else 0f); p.draw()
        return Source(t.out.tex, false, UPRIGHT)
    }

    private fun drop(c: Cutter) { c.full.release(); c.out.release(); c.small.release(); deleteTexture(c.tex) }

    /** Hình chồng: lấy hình, xóa phông, chỉnh màu ở đúng cỡ sẽ hiện, rồi đặt lên [stage]. */
    private fun drawPip(q: Pip, src: Source, now: Long, w: Int, h: Int) {
        val short = min(w, h).toFloat(); val c = q.clip
        val a = animate(q.anim, now - q.startMs, q.endMs - now)
        val (mx, my, mr) = q.route.shift(now, q.startMs, q.endMs)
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
        Matrix.rotateM(m, 0, q.rot + a.rot + mr, 0f, 0f, 1f)
        Matrix.translateM(m, 0, -((q.cx + a.dx) * w + mx * short), -((1 - q.cy - a.dy) * h - my * short), 0f)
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
            val a = animate(o.anim, now - o.startMs, o.endMs - now)
            val (mx, my, mr) = o.route.shift(now, o.startMs, o.endMs)
            val spec = o.spec
            val t = (if (spec != null && spec.alive) under(spec, o.size * short) else texture(o, short))
            if (t != null) {
            val tw = t.w * o.size * short * a.scale; val th = t.h * o.size * short * a.scale
            val m = FloatArray(16)
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, .5f, .5f, 0f)
            Matrix.scaleM(m, 0, 1 / tw, -1 / th, 1f)
            Matrix.rotateM(m, 0, o.rot + a.rot + mr, 0f, 0f, 1f)
            Matrix.translateM(m, 0, -((o.cx + a.dx) * w + mx * short), -((1 - o.cy - a.dy) * h - my * short), 0f)
            Matrix.scaleM(m, 0, w.toFloat(), h.toFloat(), 1f)
            glEnable(GL_BLEND)
            glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE)
            p.use(); p.tex("uTex", 0, t.id); p.m4("uInv", m); p.f("uAlpha", o.opacity * a.alpha); p.draw()
            glDisable(GL_BLEND)
            }
            if (spec != null && spec.alive) letters(spec, now - o.startMs, o.size * short * a.scale, (o.cx + a.dx) * w + mx * short, (o.cy + a.dy) * h + my * short, o.rot + a.rot + mr, o.opacity * a.alpha, w, h)
        }
        if (overlays.size > 12) overlays.entries.removeAll { (_, v) -> (tick - v.used > 200).also { if (it) deleteTexture(v.id) } }
    }

    private class Sheet(val tex: Int, val atlas: SpecDraw.Atlas, val w: Float, val h: Float, var used: Long)
    private val sheets = HashMap<Any, Sheet>()

    private fun step(px: Float) = 1.3f.pow(kotlin.math.ceil(kotlin.math.ln(px.coerceIn(12f, 500f)) / kotlin.math.ln(1.3f)))

    private fun under(s: TextSpec, px: Float): Tex? {
        if (s.box == null && (s.rail == null || s.path == null)) return null
        val e = step(px); val key = Triple("under", s.copy(flow = Flow.STILL, lap = 3f), e.roundToInt())
        overlays[key]?.let { it.used = tick; return it }
        val b = specs.under(s, e, 2048) ?: return null
        val (w, h) = specs.measure(s)
        return Tex(uploadTexture(b), w, h, tick).also { overlays[key] = it }
    }

    /** Ghép từng chữ cái từ bảng chữ, mỗi chữ một vị trí và góc xoay riêng. [px] là cỡ chữ, [cx] [cy] là tâm theo pixel từ góc trên trái. */
    private fun letters(s: TextSpec, ms: Long, px: Float, cx: Float, cy: Float, rot: Float, alpha: Float, w: Int, h: Int) {
        val block = specs.block(s)
        val e = step(px); val key = s.plain to e.roundToInt()
        val sheet = sheets.getOrPut(key) { val a = specs.atlas(s, e, block); Sheet(uploadTexture(a.bmp), a, a.bmp.width.toFloat(), a.bmp.height.toFloat(), tick).also { a.bmp.recycle() } }
        sheet.used = tick
        val at = arrange(s, block, ms); val t = sheet.atlas; val n = t.index.size
        val v = FloatArray(block.text.size * t.passes * 30); var o = 0
        val cr = kotlin.math.cos(rot * RAD); val sr = kotlin.math.sin(rot * RAD)
        for (pass in 0 until t.passes) block.text.forEachIndexed { i, g ->
            val c = t.index[g] ?: return@forEachIndexed
            val a = at[i * 5 + 4]; if (a <= 0f) return@forEachIndexed
            val r = t.cells[pass * n + c]; val k = at[i * 5 + 3] / t.em
            val cg = kotlin.math.cos(at[i * 5 + 2] * RAD) * k; val sg = kotlin.math.sin(at[i * 5 + 2] * RAD) * k
            fun corner(right: Boolean, low: Boolean) {
                val x0 = if (right) r.width() / 2 else -r.width() / 2; val y0 = if (low) r.height() - t.base else -t.base
                val x = (at[i * 5] + x0 * cg - y0 * sg) * px; val y = (at[i * 5 + 1] + x0 * sg + y0 * cg) * px
                v[o++] = (cx + x * cr - y * sr) / w * 2 - 1; v[o++] = 1 - (cy + x * sr + y * cr) / h * 2
                v[o++] = (if (right) r.right else r.left) / sheet.w; v[o++] = (if (low) r.bottom else r.top) / sheet.h; v[o++] = a * alpha
            }
            corner(false, false); corner(true, false); corner(false, true); corner(true, false); corner(true, true); corner(false, true)
        }
        if (o == 0) return
        val p = letterProgram ?: Program("attribute vec2 aPos, aUv; attribute float aAlpha; varying vec2 vUv; varying float vA; void main() { vUv = aUv; vA = aAlpha; gl_Position = vec4(aPos, 0.0, 1.0); }",
            "precision highp float; varying vec2 vUv; varying float vA; uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, vUv) * vA; }").also { letterProgram = it }
        glEnable(GL_BLEND); glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE)
        p.use(); p.tex("uTex", 0, sheet.tex); p.drawMesh(v, o / 5)
        glDisable(GL_BLEND)
        if (sheets.size > 6) sheets.entries.removeAll { (_, x) -> (tick - x.used > 200).also { if (it) deleteTexture(x.tex) } }
    }
    private var letterProgram: Program? = null

    /** Kích thước trong [Tex] tính theo bội số của cỡ chữ. */
    private fun texture(o: Overlay, short: Float): Tex? {
        val spec = o.spec
        val key: Any
        if (spec != null) {
            val step = step(o.size * short)
            key = spec to step.roundToInt()
            overlays[key]?.let { it.used = tick; return it }
            val b = specs.render(spec, step, 2048)
            val (uw, uh) = specs.measure(spec)
            return Tex(uploadTexture(b), uw, uh, tick).also { overlays[key] = it }
        }
        key = o.image ?: return null
        overlays[key]?.let { it.used = tick; return it }
        val b = BitmapFactory.decodeFile(Uri.parse(key).path) ?: return null
        val k = 4f / max(b.width, b.height)
        return Tex(uploadTexture(b), b.width * k, b.height * k, tick).also { overlays[key] = it }
    }

    fun forgetLast() { lastOwner = null }

    fun release() {
        styler.release(); cutters.values.forEach(::drop); cutters.clear(); brain?.close(); brain = null
        listOf(base, mixed, tinyA, tinyB, last, stage, layer).forEach { it?.release() }
        base = null; mixed = null; tinyA = null; tinyB = null; last = null; stage = null; layer = null
        overlays.values.forEach { deleteTexture(it.id) }; overlays.clear()
        sheets.values.forEach { deleteTexture(it.tex) }; sheets.clear(); letterProgram?.release(); letterProgram = null
    }

    companion object {
        private const val MASK = 256
        private const val RAD = (Math.PI / 180).toFloat()
        val UPRIGHT = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        /** Dành cho ảnh tải bằng [uploadTexture], hàng đầu nằm ở v = 0. */
        val FLIPPED = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, 1f, 0f); Matrix.scaleM(it, 0, 1f, -1f, 1f) }
        fun overlayBox(ctx: Context, o: Overlay): Pair<Float, Float> {
            o.spec?.let { return SpecDraw.get(ctx).measure(it) }
            val op = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(o.image?.let { Uri.parse(it).path }, op)
            val k = 4f / max(1, max(abs(op.outWidth), abs(op.outHeight)))
            return abs(op.outWidth) * k to abs(op.outHeight) * k
        }
    }
}
