package vn.xuong.app.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Vùng chỉnh màu riêng trên ảnh [from]. Tâm theo tỉ lệ ảnh; [size] là bán kính hoặc bề rộng dải chuyển, theo cạnh ngắn. */
@Serializable
data class Region(
    val kind: Kind, val from: String, val x: Float = .5f, val y: Float = if (kind == Kind.BAND) .45f else .5f,
    val size: Float = if (kind == Kind.BAND) .3f else .35f, val soft: Float = .6f,
    /** Hướng của dải, độ. 0 là phủ nửa trên. */
    val turn: Float = 0f, val flip: Boolean = false,
) {
    enum class Kind(val label: String, val movable: Boolean) { ROUND("Hình tròn", true), BAND("Dải chuyển", true), SUBJECT("Chủ thể", false), BACK("Nền", false), HAND("Tô tay", false) }

    /** Mặt nạ của vùng tròn hoặc dải chuyển cho ảnh rộng [w] cao [h]. Vùng mờ nên không cần nét. */
    fun mask(w: Int, h: Int): Pix {
        val k = min(1f, 900f / max(w, h)); val mw = max(1, (w * k).roundToInt()); val mh = max(1, (h * k).roundToInt())
        val r = max(1f, size * min(mw, mh)); val cx = x * mw; val cy = y * mh
        // Dải màu thẳng đổi thành đường cong mềm bằng vài điểm mốc
        val at = FloatArray(STEPS + 1) { it / STEPS.toFloat() }
        val col = IntArray(STEPS + 1) { val t = 1 - at[it]; val s = t * t * (3 - 2 * t); Color.argb(((if (flip) 1 - s else s) * 255).roundToInt(), 0, 0, 0) }
        val shade: Shader = if (kind == Kind.BAND) {
            val a = turn * PI / 180; val dx = (-sin(a) * r / 2).toFloat(); val dy = (cos(a) * r / 2).toFloat()
            LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, col, at, Shader.TileMode.CLAMP)
        } else {
            val inner = 1 - soft.coerceIn(.01f, 1f)
            RadialGradient(cx, cy, r, intArrayOf(col[0]) + col, floatArrayOf(0f) + FloatArray(STEPS + 1) { inner + (1 - inner) * at[it] }, Shader.TileMode.CLAMP)
        }
        val b = Bitmap.createBitmap(mw, mh, Bitmap.Config.ALPHA_8)
        Canvas(b).drawPaint(Paint().apply { shader = shade })
        return Pix(b)
    }

    private companion object { const val STEPS = 12 }
}
