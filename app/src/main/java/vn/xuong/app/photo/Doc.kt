package vn.xuong.app.photo

import android.graphics.Bitmap
import android.graphics.BlendMode
import kotlinx.serialization.Serializable
import vn.xuong.app.core.FxUse
import vn.xuong.app.core.Grade
import vn.xuong.app.core.TextSpec
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

fun newId() = UUID.randomUUID().toString().take(12)

/** Ảnh bất biến kèm mã, để so sánh nhanh và lưu file một lần. */
class Pix(val bmp: Bitmap, val id: String = newId()) {
    override fun equals(other: Any?) = other is Pix && other.id == id
    override fun hashCode() = id.hashCode()
}

enum class Blend(val label: String, val mode: BlendMode?) {
    NORMAL("Thường", null), MULTIPLY("Nhân tối", BlendMode.MULTIPLY), SCREEN("Màn sáng", BlendMode.SCREEN),
    OVERLAY("Phủ", BlendMode.OVERLAY), SOFT("Sáng dịu", BlendMode.SOFT_LIGHT), HARD("Sáng gắt", BlendMode.HARD_LIGHT),
    DARKEN("Lấy tối", BlendMode.DARKEN), LIGHTEN("Lấy sáng", BlendMode.LIGHTEN), DODGE("Né màu", BlendMode.COLOR_DODGE),
    BURN("Cháy màu", BlendMode.COLOR_BURN), DIFF("Khác biệt", BlendMode.DIFFERENCE), ADD("Cộng", BlendMode.PLUS),
    COLOR("Màu", BlendMode.COLOR), LUMA("Độ chói", BlendMode.LUMINOSITY),
}

/** Vị trí trên khung: tâm, tỉ lệ, góc (độ), lật. */
@Serializable
data class Place(val cx: Float, val cy: Float, val scale: Float = 1f, val rot: Float = 0f, val flipX: Boolean = false, val flipY: Boolean = false) {
    fun toDoc(px: Float, py: Float, w: Float, h: Float): Pair<Float, Float> {
        val x = (px - w / 2) * scale * if (flipX) -1 else 1
        val y = (py - h / 2) * scale * if (flipY) -1 else 1
        val a = rot * PI / 180
        return (cx + x * cos(a) - y * sin(a)).toFloat() to (cy + x * sin(a) + y * cos(a)).toFloat()
    }

    fun toLayer(dx: Float, dy: Float, w: Float, h: Float): Pair<Float, Float> {
        val a = -rot * PI / 180
        val x = (dx - cx) * cos(a) - (dy - cy) * sin(a)
        val y = (dx - cx) * sin(a) + (dy - cy) * cos(a)
        return (x / scale * (if (flipX) -1 else 1) + w / 2).toFloat() to (y / scale * (if (flipY) -1 else 1) + h / 2).toFloat()
    }
}

data class Layer(
    val name: String,
    val at: Place,
    val pix: Pix? = null,
    val spec: TextSpec? = null,
    val em: Float = 100f,
    val mask: Pix? = null,
    val opacity: Float = 1f,
    val blend: Blend = Blend.NORMAL,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val paint: Boolean = false,
    val grade: Grade = Grade(),
    val fx: List<FxUse> = emptyList(),
    val id: String = newId(),
    /** Có giá trị thì đây là lớp khung ảnh. */
    val frame: FrameUse? = null,
    /** Có giá trị thì đây là vùng chỉnh riêng của lớp [Region.from]. */
    val region: Region? = null,
) {
    /** Lớp ảnh thường, không phải nét vẽ, khung hay vùng chỉnh. */
    val photo get() = pix != null && !paint && frame == null && region == null
}

data class Doc(val w: Int, val h: Int, val bg: Int = 0, val layers: List<Layer> = emptyList()) {
    /** Vùng chỉnh luôn đi theo ảnh gốc của nó, và mất theo khi ảnh bị xóa. */
    fun synced(): Doc {
        if (layers.none { it.region != null }) return this
        return copy(layers = layers.mapNotNull { l -> val r = l.region ?: return@mapNotNull l; val s = layer(r.from)
            if (s?.pix == null) null else if (s.pix == l.pix && s.at == l.at) l else l.copy(pix = s.pix, at = s.at) })
    }

    /** Chỗ đặt một lớp mới nằm ngay trên ảnh [id] và các vùng chỉnh của nó. */
    fun above(id: String) = layers.indexOfLast { it.id == id || it.region?.from == id } + 1

    fun layer(id: String?) = layers.find { it.id == id }
    fun update(id: String, f: (Layer) -> Layer) = copy(layers = layers.map { if (it.id == id) f(it) else it })

    fun crop(l: Float, t: Float, cw: Float, ch: Float) = copy(
        w = cw.toInt().coerceAtLeast(16), h = ch.toInt().coerceAtLeast(16),
        layers = layers.map { it.copy(at = it.at.copy(cx = it.at.cx - l, cy = it.at.cy - t)) },
    )

    /** Quay cả khung 90 độ theo chiều kim đồng hồ. */
    fun turn() = Doc(h, w, bg, layers.map { it.copy(at = it.at.copy(cx = h - it.at.cy, cy = it.at.cx, rot = norm(it.at.rot + 90))) })

    fun mirror(horizontal: Boolean) = copy(layers = layers.map {
        val a = it.at
        it.copy(at = if (horizontal) a.copy(cx = w - a.cx, rot = norm(-a.rot), flipX = !a.flipX) else a.copy(cy = h - a.cy, rot = norm(-a.rot), flipY = !a.flipY))
    })

    /** Xoay nhẹ cho thẳng rồi phóng vừa đủ để không hở góc. */
    fun straighten(deg: Float): Doc {
        val a = deg * PI / 180
        val s = abs(sin(a)); val c = abs(cos(a))
        val k = max(c + s * h / w, c + s * w / h).toFloat()
        return copy(layers = layers.map {
            val x = it.at.cx - w / 2f; val y = it.at.cy - h / 2f
            it.copy(at = it.at.copy(
                cx = (w / 2f + k * (x * cos(a) - y * sin(a))).toFloat(), cy = (h / 2f + k * (x * sin(a) + y * cos(a))).toFloat(),
                scale = it.at.scale * k, rot = norm(it.at.rot + deg),
            ))
        })
    }

    companion object {
        fun norm(d: Float): Float { var x = d % 360; if (x > 180) x -= 360; if (x <= -180) x += 360; return x }
    }
}

enum class StrokeKind { PAINT, ERASE, RESTORE, REMOVE }

/** Nét cọ đang vẽ, tọa độ theo pixel của layer. */
class Stroke(val kind: StrokeKind, val layerId: String, val color: Int, val size: Float, val soft: Float, val opacity: Float, val pts: List<Float>)
