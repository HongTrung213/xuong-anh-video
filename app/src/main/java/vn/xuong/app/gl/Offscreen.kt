package vn.xuong.app.gl

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import vn.xuong.app.core.FxUse
import vn.xuong.app.core.Grade
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** Áp chỉnh màu và hiệu ứng lên ảnh tĩnh, không cần màn hình. Mỗi thể hiện có một luồng GPU riêng. */
class Offscreen(ctx: Context) {
    private val cat = Catalog.get(ctx)
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "xuong-gl").apply { priority = 6 } }.asCoroutineDispatcher()
    private var styler: Styler? = null
    private var buf: ByteBuffer? = null

    suspend fun process(src: Bitmap, grade: Grade, fx: List<FxUse>, time: Float = 2.37f): Bitmap = withContext(dispatcher) {
        val st = styler ?: run { Egl(); Styler(cat).also { styler = it } }
        val safe = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        val w = safe.width
        val h = safe.height
        val up = uploadTexture(safe)
        val work = Fbo(w, h)
        try {
            work.bind(); st.copy(up, true)
            val res = st.apply(work.tex, w, h, grade, fx, time)
            val out = Fbo(w, h)
            try {
                out.bind(); st.copy(res, true)
                val size = w * h * 4
                val b = buf?.takeIf { it.capacity() >= size } ?: ByteBuffer.allocateDirect(size).also { if (size < 16_000_000) buf = it }
                b.clear(); b.limit(size)
                GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
                GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b)
                val e = GLES20.glGetError()
                if (e != 0) throw GlError("GPU báo lỗi $e khi xử lý ảnh $w x $h")
                b.position(0)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(b); setHasAlpha(src.hasAlpha()) }
            } finally { out.release() }
        } finally { deleteTexture(up); work.release() }
    }

    companion object {
        @Volatile private var inst: Offscreen? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: Offscreen(ctx.applicationContext).also { inst = it } }
    }
}
