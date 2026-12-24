package vn.xuong.app.core

import kotlinx.serialization.Serializable

/** Các thanh kéo chỉnh màu. [uniform] là tên biến trong color.glsl. */
enum class Adj(val label: String, val uniform: String, val signed: Boolean = true) {
    EXPOSURE("Độ sáng", "uExp"),
    CONTRAST("Tương phản", "uCon"),
    HIGHLIGHT("Vùng sáng", "uHi"),
    SHADOW("Vùng tối", "uSh"),
    SATURATION("Bão hòa", "uSat"),
    VIBRANCE("Rực rỡ", "uVib"),
    TEMP("Nhiệt màu", "uTemp"),
    TINT("Sắc hồng", "uTint"),
    HUE("Đổi màu", "uHue"),
    FADE("Phai màu", "uFade", false),
    SHARP("Sắc nét", "uSharp", false),
    CLARITY("Chi tiết", "uClar"),
    VIGNETTE("Tối viền", "uVig", false),
    GRAIN("Hạt phim", "uGrain", false),
}

@Serializable
data class Grade(val adj: Map<Adj, Float> = emptyMap(), val look: String? = null, val lookAmt: Float = 1f) {
    val isNeutral get() = look == null && adj.values.all { it == 0f }
    operator fun get(a: Adj) = adj[a] ?: 0f
    fun with(a: Adj, v: Float) = copy(adj = if (v == 0f) adj - a else adj + (a to v))
}

@Serializable
data class FxUse(val id: String, val amt: Float)

enum class Shape(val label: String) {
    RECT("Vuông"), ROUND("Bo góc"), CIRCLE("Tròn"), LINE("Đường kẻ"), ARROW("Mũi tên"),
    HEART("Tim"), STAR("Sao"), BUBBLE("Bong bóng"), TRIANGLE("Tam giác"), RING("Vòng tròn"),
}

/** Chữ hoặc hình vẽ, dùng chung cho ảnh và video. */
@Serializable
data class TextSpec(
    val text: String = "",
    val font: String = "bevietnam_bold",
    val color: Int = -1,
    val color2: Int? = null,
    val stroke: Int = 0,
    val strokeWidth: Float = 0f,
    val shadow: Float = 0f,
    val shadowColor: Int = 0xFF000000.toInt(),
    val box: Int? = null,
    val align: Int = 1,
    val spacing: Float = 0f,
    val lineGap: Float = 1f,
    val shape: Shape? = null,
    /** Nét mà chữ nằm dọc theo: x, y, x, y... quanh tâm, đơn vị là cỡ chữ. */
    val path: List<Float>? = null,
    val flow: Flow = Flow.STILL,
    /** Số giây mỗi lượt chuyển động. */
    val lap: Float = 3f,
    /** Dàn chữ đều hết nét. */
    val even: Boolean = false,
    /** Khoảng cách từ nét tới chân chữ. */
    val lift: Float = .1f,
    /** Màu vẽ chính nét đó, null là không hiện. */
    val rail: Int? = null,
) {
    /** Phần quyết định hình dáng chữ cái, không tính cách sắp đặt. */
    val plain get() = copy(path = null, flow = Flow.STILL, lap = 3f, even = false, lift = .1f, rail = null)
    val alive get() = shape == null && (path != null || flow != Flow.STILL)
}

class TextPreset(val name: String, val spec: TextSpec)

private fun c(v: Long) = v.toInt()

val textPresets = listOf(
    TextPreset("Đơn giản", TextSpec(font = "bevietnam_bold")),
    TextPreset("Viền đen", TextSpec(font = "bevietnam_black", stroke = c(0xFF000000), strokeWidth = .14f)),
    TextPreset("Phụ đề", TextSpec(font = "bevietnam_medium", box = c(0xB3000000))),
    TextPreset("Nhãn vàng", TextSpec(font = "bevietnam_black", color = c(0xFF131417), box = c(0xFFFFC93C))),
    TextPreset("Lửa", TextSpec(font = "anton", color = c(0xFFFFE45C), color2 = c(0xFFFF3D1F), stroke = c(0xFF3B0A00), strokeWidth = .1f)),
    TextPreset("Neon hồng", TextSpec(font = "pacifico", color = c(0xFFFFE3F4), shadow = 1f, shadowColor = c(0xFFFF2E9A))),
    TextPreset("Neon xanh", TextSpec(font = "bungee", color = c(0xFFE0FFFB), shadow = 1f, shadowColor = c(0xFF00E5D0))),
    TextPreset("Đỏ trắng", TextSpec(font = "bungee", color = c(0xFFE8362B), stroke = -1, strokeWidth = .16f, shadow = .4f)),
    TextPreset("Viết tay", TextSpec(font = "dancing", shadow = .4f)),
    TextPreset("Tạp chí", TextSpec(font = "playfair", spacing = .06f)),
    TextPreset("Máy chữ", TextSpec(font = "vt323", color = c(0xFF7CFF9B))),
    TextPreset("Biển trời", TextSpec(font = "lobster", color = c(0xFFB5F3FF), color2 = c(0xFF2F80FF), stroke = -1, strokeWidth = .1f)),
    TextPreset("Ghi chú", TextSpec(font = "patrick", color = c(0xFF2B2B2B), box = c(0xFFFFF3B0))),
    TextPreset("Thư pháp", TextSpec(font = "charm", color = c(0xFFFFD98A), stroke = c(0xFF5A1A00), strokeWidth = .08f)),
)

val fontNames = linkedMapOf(
    "bevietnam_regular" to "Mảnh", "bevietnam_medium" to "Vừa", "bevietnam_bold" to "Đậm", "bevietnam_black" to "Rất đậm",
    "anton" to "Anton", "bungee" to "Bungee", "lobster" to "Lobster", "pacifico" to "Pacifico", "dancing" to "Dancing",
    "playfair" to "Playfair", "charm" to "Charm", "patrick" to "Viết tay", "vt323" to "Pixel",
)

val palette = listOf(
    0xFFFFFFFF, 0xFF131417, 0xFF8A8F98, 0xFFE8362B, 0xFFFF7A2F, 0xFFFFC93C, 0xFFB7E04A, 0xFF35B86B, 0xFF19C7B8,
    0xFF43B5FF, 0xFF2F5BFF, 0xFF7A4DFF, 0xFFD94DFF, 0xFFFF4D9D, 0xFFFFC2D6, 0xFFF3E3C3, 0xFF9A6237, 0xFF5A1A00,
).map { it.toInt() }
