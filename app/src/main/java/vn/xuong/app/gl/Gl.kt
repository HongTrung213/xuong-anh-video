package vn.xuong.app.gl

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GlError(m: String) : RuntimeException(m)

/** Ngữ cảnh OpenGL gắn với một luồng. */
class Egl {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val idle: EGLSurface

    init {
        val v = IntArray(2)
        if (!EGL14.eglInitialize(display, v, 0, v, 1)) throw GlError("eglInitialize")
        val cfg = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
        )
        EGL14.eglChooseConfig(display, attrs, 0, cfg, 0, 1, n, 0)
        config = cfg[0] ?: throw GlError("Không có cấu hình EGL")
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) throw GlError("eglCreateContext")
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(null)
    }

    fun window(surface: Any): EGLSurface? =
        EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0).takeIf { it != EGL14.EGL_NO_SURFACE }

    fun makeCurrent(s: EGLSurface?): Boolean = EGL14.eglMakeCurrent(display, s ?: idle, s ?: idle, context)
    fun swap(s: EGLSurface) = EGL14.eglSwapBuffers(display, s)
    fun destroy(s: EGLSurface) { makeCurrent(null); EGL14.eglDestroySurface(display, s) }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }
}

private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
    .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

const val PLAIN_VS = "attribute vec2 aPos; varying vec2 vUv; void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }"

class Program(vs: String, fs: String) {
    val id = glCreateProgram()
    private val locs = HashMap<String, Int>()
    private val pos: Int

    init {
        for ((type, src) in listOf(GL_VERTEX_SHADER to vs, GL_FRAGMENT_SHADER to fs)) {
            val s = glCreateShader(type)
            glShaderSource(s, src)
            glCompileShader(s)
            val ok = IntArray(1)
            glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) throw GlError("Shader: " + glGetShaderInfoLog(s))
            glAttachShader(id, s)
            glDeleteShader(s)
        }
        glLinkProgram(id)
        val ok = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw GlError("Link: " + glGetProgramInfoLog(id))
        pos = glGetAttribLocation(id, "aPos")
    }

    private fun loc(n: String) = locs.getOrPut(n) { glGetUniformLocation(id, n) }
    fun use() = glUseProgram(id)
    fun f(n: String, a: Float) = glUniform1f(loc(n), a)
    fun f(n: String, a: Float, b: Float) = glUniform2f(loc(n), a, b)
    fun v3(n: String, v: FloatArray) = glUniform3fv(loc(n), 1, v, 0)
    fun v4(n: String, v: FloatArray) = glUniform4fv(loc(n), 1, v, 0)
    fun m4(n: String, v: FloatArray) = glUniformMatrix4fv(loc(n), 1, false, v, 0)

    fun tex(n: String, unit: Int, tex: Int, oes: Boolean = false) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(if (oes) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D, tex)
        glUniform1i(loc(n), unit)
    }

    fun draw() {
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glEnableVertexAttribArray(pos)
        glVertexAttribPointer(pos, 2, GL_FLOAT, false, 0, quad)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glDisableVertexAttribArray(pos)
        glActiveTexture(GL_TEXTURE0)
    }

    /** Vẽ các tam giác; mỗi đỉnh gồm x, y, u, v, độ hiện. */
    fun drawMesh(v: FloatArray, vertices: Int) {
        val b = ByteBuffer.allocateDirect(vertices * 20).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v, 0, vertices * 5) }
        val uv = glGetAttribLocation(id, "aUv"); val al = glGetAttribLocation(id, "aAlpha")
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        for ((at, size, from) in listOf(Triple(pos, 2, 0), Triple(uv, 2, 2), Triple(al, 1, 4))) {
            b.position(from); glEnableVertexAttribArray(at); glVertexAttribPointer(at, size, GL_FLOAT, false, 20, b)
        }
        glDrawArrays(GL_TRIANGLES, 0, vertices)
        for (at in listOf(pos, uv, al)) glDisableVertexAttribArray(at)
        glActiveTexture(GL_TEXTURE0)
    }

    fun release() = glDeleteProgram(id)
}

fun newTexture(target: Int = GL_TEXTURE_2D): Int {
    val t = IntArray(1)
    glGenTextures(1, t, 0)
    glBindTexture(target, t[0])
    glTexParameteri(target, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    return t[0]
}

/** Tải ảnh lên GPU. Hàng đầu của ảnh nằm ở v = 0. */
fun uploadTexture(b: Bitmap): Int {
    val t = newTexture()
    GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0)
    return t
}

fun deleteTexture(t: Int) = glDeleteTextures(1, intArrayOf(t), 0)

class Fbo(val w: Int, val h: Int) {
    val tex = newTexture()
    private val fb: Int

    init {
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        val f = IntArray(1)
        glGenFramebuffers(1, f, 0)
        fb = f[0]
        glBindFramebuffer(GL_FRAMEBUFFER, fb)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) throw GlError("FBO $w x $h")
    }

    fun bind(clear: Boolean = true) {
        glBindFramebuffer(GL_FRAMEBUFFER, fb)
        glViewport(0, 0, w, h)
        if (clear) { glClearColor(0f, 0f, 0f, 0f); glClear(GL_COLOR_BUFFER_BIT) }
    }

    fun release() { deleteTexture(tex); glDeleteFramebuffers(1, intArrayOf(fb), 0) }
}
