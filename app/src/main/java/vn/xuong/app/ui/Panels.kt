package vn.xuong.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import kotlinx.coroutines.CancellationException
import vn.xuong.app.core.*
import vn.xuong.app.gl.Catalog
import vn.xuong.app.gl.Offscreen
import kotlin.math.max
import kotlin.math.roundToInt

private val tiles = LruCache<String, ImageBitmap>(320)

/** Ảnh xem trước của một bộ lọc hay hiệu ứng, áp thử lên chính ảnh đang sửa. */
@Composable
private fun tile(key: String, src: Bitmap?, srcKey: String, grade: Grade, fx: List<FxUse>): ImageBitmap? {
    val ctx = LocalContext.current
    val k = "$srcKey/$key"
    return produceState(tiles[k], k, src) {
        if (value == null && src != null) try { value = Offscreen.get(ctx).process(src, grade, fx).asImageBitmap().also { tiles.put(k, it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }.value
}

fun tileSource(b: Bitmap): Bitmap {
    val k = 170f / max(b.width, b.height)
    return if (k >= 1) b else Bitmap.createScaledBitmap(b, max(1, (b.width * k).roundToInt()), max(1, (b.height * k).roundToInt()), true)
}

private enum class ColorTab(val label: String) { LOOK("Bộ lọc"), ADJUST("Chỉnh tay") }

@Composable
fun AdjustPanel(grade: Grade, set: (String, Grade) -> Unit) {
    var a by remember { mutableStateOf(Adj.EXPOSURE) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Slide(a.label, grade[a], if (a.signed) -1f..1f else 0f..1f, 0f) { set("adj$a", grade.with(a, it)) }
        Chips(Adj.entries, { if (grade[it] != 0f) it.label + " •" else it.label }, { it == a }) { a = it }
    }
}

@Composable
fun LookPanel(ctx: Context, grade: Grade, src: Bitmap?, srcKey: String, film: Boolean = false, set: (String, Grade) -> Unit) {
    val cat = remember { Catalog.get(ctx) }
    val groups = remember(film) { cat.looks.filter { (it.film != null) == film }.map { it.group }.distinct() }
    var g by remember(film) { mutableStateOf(cat.look(grade.look)?.group?.takeIf { it in groups } ?: groups[0]) }
    val list = cat.looks.filter { it.group == g }
    val row = rememberLazyListState(list.indexOfFirst { it.id == grade.look }.coerceAtLeast(0))
    var shown by remember(film) { mutableStateOf(g) }
    LaunchedEffect(g) { if (shown != g) { shown = g; row.scrollToItem(0) } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.heightIn(min = 56.dp)) {
            if (grade.look != null) Slide("Độ đậm của ${cat.look(grade.look)?.name ?: ""}", grade.lookAmt, 0f..1f, 1f) { set("look", grade.copy(lookAmt = it)) }
            else Hint(if (film) "Chọn một loại phim. Màu, hạt và quầng sáng đi theo từng loại." else "Chọn một bộ lọc để đổi màu cả khung hình")
        }
        LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            item { FxTile("Không", src?.asImageBitmap(), grade.look == null) { set("", grade.copy(look = null, lookAmt = 1f)) } }
            items(list, { it.id }) { l -> FxTile(l.name, tile("look:" + l.id, src, srcKey, Grade(look = l.id), emptyList()), grade.look == l.id) { set("", grade.copy(look = l.id, lookAmt = if (grade.look == l.id) grade.lookAmt else 1f)) } }
        }
        Chips(groups, { it }, { it == g }) { g = it }
    }
}

const val MAX_FX = 4

/** Nhóm hiệu ứng hạt, quầng sáng, sương và kính lọc. */
const val LENS = "Phim và ống kính"

@Composable
fun FxPanel(ctx: Context, fx: List<FxUse>, src: Bitmap?, srcKey: String, start: String? = null, set: (String, List<FxUse>) -> Unit) {
    val cat = remember { Catalog.get(ctx) }
    val groups = remember { cat.effects.map { it.group }.distinct() }
    var g by remember { mutableStateOf(start ?: cat.fx(fx.lastOrNull()?.id ?: "")?.group ?: groups[0]) }
    var focus by remember { mutableStateOf(fx.lastOrNull()?.id) }
    val cur = fx.find { it.id == focus } ?: fx.lastOrNull()
    val row = rememberLazyListState()
    LaunchedEffect(g) { row.scrollToItem(0) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.heightIn(min = 56.dp)) {
            if (cur != null) Slide("Độ mạnh của ${cat.fx(cur.id)?.name}", cur.amt, 0f..1f, cat.fx(cur.id)?.amt ?: .5f) { v -> set("fx" + cur.id, fx.map { if (it.id == cur.id) it.copy(amt = v) else it }) }
            else Hint("Chạm để bật, chạm lần nữa để tắt. Dùng được tối đa $MAX_FX hiệu ứng cùng lúc.")
        }
        LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(cat.effects.filter { it.group == g }, { it.id }) { d ->
                val on = fx.any { it.id == d.id }
                FxTile(d.name, tile("fx:" + d.id, src, srcKey, Grade(), listOf(FxUse(d.id, d.amt))), on) {
                    if (on && cur?.id != d.id) focus = d.id
                    else if (on) { set("", fx.filter { it.id != d.id }); focus = null }
                    else { set("", (fx + FxUse(d.id, d.amt)).takeLast(MAX_FX)); focus = d.id }
                }
            }
        }
        Chips(groups, { n -> if (fx.any { cat.fx(it.id)?.group == n }) "$n •" else n }, { it == g }) { g = it }
    }
}

private enum class TextTab(val label: String) { TYPE("Nội dung"), PATH("Theo nét"), LETTERS("Từng chữ"), STYLE("Kiểu có sẵn"), FONT("Phông"), COLOR("Màu"), STROKE("Viền"), SHADOW("Bóng"), BOX("Nền"), SPACE("Căn chỉnh") }

/** Những gì bảng chữ cần từ màn hình đang mở để làm chữ theo nét. [wide] là bề rộng khung tính theo cỡ chữ. */
class PathKit(val drawing: Boolean, val wide: Float, val size: Float, val draw: (TextSpec) -> Unit, val resize: (Float) -> Unit, val replay: (() -> Unit)? = null)

@Composable
fun TextPanel(spec: TextSpec, kit: PathKit, extra: List<Pair<String, @Composable () -> Unit>> = emptyList(), start: String? = null, set: (String, TextSpec) -> Unit) {
    val shape = spec.shape != null
    val tabs = TextTab.entries.filter { !shape || it in setOf(TextTab.COLOR, TextTab.STROKE, TextTab.SHADOW) }.filter { it != TextTab.LETTERS || kit.replay != null }.map { it.label }.toMutableList().apply {
        // Di chuyển đứng cạnh hai thẻ chuyển động kia cho dễ thấy, phần còn lại nối vào cuối
        val (near, far) = extra.map { it.first }.partition { it == "Di chuyển" }
        addAll(indexOf(TextTab.LETTERS.label).coerceAtLeast(0) + if (shape) 0 else 1, near); addAll(far)
    }
    var tab by remember(shape) { mutableStateOf(start?.takeIf { it in tabs } ?: tabs[0]) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Chips(tabs, { it }, { it == tab }) { tab = it }
        Column(Modifier.fillMaxWidth().heightIn(min = 118.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            when (tab) {
                "Theo nét" -> PathTab(spec, kit, set)
                "Từng chữ" -> LettersTab(spec, kit, set)
                "Nội dung" -> BasicTextField(spec.text, { set("text", spec.copy(text = it.take(400))) },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Raised, RoundedCornerShape(12.dp)).padding(14.dp).heightIn(min = 44.dp, max = 90.dp).verticalScroll(rememberScrollState()),
                    textStyle = TextStyle(color = Paper, fontSize = 16.sp, lineHeight = 24.sp, fontFamily = BeViet), cursorBrush = SolidColor(Blush),
                    decorationBox = { f -> if (spec.text.isEmpty()) Text("Nhập chữ ở đây", color = Dim, style = Txt.bodyLarge); f() })
                "Kiểu có sẵn" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(textPresets) { p -> SpecTile(p.spec.copy(text = "Chữ"), p.name) { set("", p.spec.copy(text = spec.text, align = spec.align, path = spec.path, flow = spec.flow, lap = spec.lap, even = spec.even, lift = spec.lift, rail = spec.rail)) } }
                }
                "Phông" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(fontNames.entries.toList()) { (id, n) -> SpecTile(TextSpec("Việt", font = id, color = if (spec.font == id) 0xFFF472B6.toInt() else -1), n) { set("", spec.copy(font = id)) } }
                }
                "Màu" -> { Swatches(spec.color) { c -> set("color", spec.copy(color = c ?: -1)) }; Label("Màu chuyển xuống dưới"); Swatches(spec.color2, true) { set("color2", spec.copy(color2 = it)) } }
                "Viền" -> { Slide("Độ dày viền", spec.strokeWidth, 0f..0.4f, 0f, { "${(it * 250).roundToInt()}" }) { set("stroke", spec.copy(strokeWidth = it, stroke = if (spec.stroke == 0) 0xFF000000.toInt() else spec.stroke)) }
                    Swatches(spec.stroke) { c -> set("strokec", spec.copy(stroke = c ?: 0, strokeWidth = if (spec.strokeWidth == 0f) .12f else spec.strokeWidth)) } }
                "Bóng" -> { Slide("Độ lan của bóng", spec.shadow) { set("shadow", spec.copy(shadow = it)) }; Swatches(spec.shadowColor) { c -> set("shadowc", spec.copy(shadowColor = c ?: 0, shadow = if (spec.shadow == 0f) .6f else spec.shadow)) } }
                "Nền" -> { Swatches(spec.box?.let { it or 0xFF000000.toInt() }, true) { c -> set("box", spec.copy(box = c?.let { (it and 0xFFFFFF) or ((spec.box ?: -0x1000000) and -0x1000000) })) }
                    if (spec.box != null) Slide("Độ đậm của nền", (spec.box ushr 24) / 255f, .05f..1f, 1f) { v -> set("boxa", spec.copy(box = (spec.box and 0xFFFFFF) or ((v * 255).roundToInt() shl 24))) } }
                "Căn chỉnh" -> { Chips(listOf(0, 1, 2), { listOf("Trái", "Giữa", "Phải")[it] }, { it == spec.align }) { set("", spec.copy(align = it)) }
                    Slide("Giãn chữ", spec.spacing, -.05f.. .5f, 0f) { set("sp", spec.copy(spacing = it)) }; Slide("Giãn dòng", spec.lineGap, .6f..2f, 1f) { set("lg", spec.copy(lineGap = it)) } }
                else -> extra.find { it.first == tab }?.second?.invoke()
            }
        }
    }
}

@Composable
private fun PathTab(spec: TextSpec, kit: PathKit, set: (String, TextSpec) -> Unit) {
    val has = spec.path != null
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item { Chip(if (has) "Vẽ lại" else "Vẽ nét", kit.drawing || !has) { kit.draw(spec) } }
        if (has) item { Chip("Bỏ nét", false) { set("", spec.copy(path = null, rail = null, flow = if (spec.flow.onPath) Flow.STILL else spec.flow)) } }
        items(Sketch.presets) { n -> Chip(n, false) {
            // Rộng vừa đủ cho chữ, nhưng luôn nằm gọn trong khung
            val w = minOf(max(spec.text.length * .6f, 5f), kit.wide * .82f) * if (n == "Chữ S") .8f else 1f
            set("", spec.copy(path = Sketch.preset(n, w), flow = if (kit.replay != null && spec.flow == Flow.STILL) Flow.RUN else spec.flow, lap = if (spec.flow == Flow.STILL) Flow.RUN.lap else spec.lap)); kit.replay?.invoke()
        } }
    }
    if (kit.drawing) Hint("Đặt ngón tay lên khung hình và kéo một nét bất kỳ. Nhấc tay là xong.", true)
    else if (!has) Hint("Vẽ một nét trên khung hình, chữ sẽ uốn theo đúng nét đó.")
    if (has) Column(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Dàn đều", spec.even) { set("", spec.copy(even = !spec.even)) }
            Chip("Lật chữ", false) { set("", spec.copy(path = spec.path?.let { Sketch.reverse(it) })) }
        }
        val from = remember { kit.size }
        Slide("Cỡ chữ", kit.size, .02f.. .4f, from) { v -> kit.resize(v) }
        Slide("Cách nét", spec.lift, -1.2f..1.2f, .1f) { set("lift", spec.copy(lift = it)) }
        Label("Hiện nét"); Swatches(spec.rail, true) { set("rail", spec.copy(rail = it)) }
    }
}

@Composable
private fun LettersTab(spec: TextSpec, kit: PathKit, set: (String, TextSpec) -> Unit) {
    Chips(Flow.entries, { it.label }, { it == spec.flow }) { f ->
        val n = spec.copy(flow = f, lap = f.lap)
        set("", n)
        if (f.onPath && spec.path == null) kit.draw(n) else kit.replay?.invoke()
    }
    if (kit.drawing) Hint("Kéo một nét trên khung hình để chữ chạy theo.", true)
    if (spec.flow != Flow.STILL) Slide("Số giây mỗi lượt", spec.lap, .3f..15f, spec.flow.lap, { "%.1f".format(it) }) { set("lap", spec.copy(lap = (it * 10).roundToInt() / 10f)) }
}

/** Bảng cho cả khối di chuyển theo nét vẽ. */
@Composable
fun RouteTab(route: Route?, drawing: Boolean, draw: () -> Unit, replay: () -> Unit, set: (String, Route?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            item { Chip(if (route != null) "Vẽ lại đường đi" else "Vẽ đường đi", drawing || route == null, onClick = draw) }
            if (route != null) {
                item { Chip("Tự xoay theo hướng đi", route.turn) { set("", route.copy(turn = !route.turn)); replay() } }
                item { Chip("Đi ngược lại", false) { set("", route.copy(pts = Sketch.reverse(route.pts))); replay() } }
                item { Chip("Bỏ đường đi", false) { set("", null) } }
            }
        }
        if (drawing) Hint("Kéo một nét trên khung hình. Cả khối sẽ đi theo nét đó.", true)
        if (route != null) Slide("Số giây mỗi lượt", route.lap, 0f..15f, 0f, { if (it < .3f) "vừa hết đoạn" else "%.1f".format(it) }) { v -> set("rlap", route.copy(lap = if (v < .3f) 0f else (v * 10).roundToInt() / 10f)) }
    }
}

@Composable
fun Label(t: String) = Text(t, style = Txt.labelLarge, modifier = Modifier.padding(horizontal = 20.dp))

@Composable
fun SpecTile(spec: TextSpec, name: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val b = remember(spec) { SpecDraw.get(ctx).render(spec, if (spec.shape != null) 40f else 64f).asImageBitmap() }
    Column(Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick, Modifier.size(88.dp, 62.dp), shape = RoundedCornerShape(12.dp), color = Raised) {
            androidx.compose.foundation.Image(b, name, Modifier.padding(8.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        }
        Text(name, style = Txt.labelMedium, color = Dim, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
    }
}

val emojis = ("😀 😂 🥹 😍 😘 😎 🤩 🥳 😭 😡 🤯 😱 🤔 😴 🙄 🤡 👻 💀 👽 🤖 ❤️ 🧡 💛 💚 💙 💜 🖤 💔 💕 💯 🔥 ✨ ⭐ 🌟 ⚡ 💥 💦 💨 🎉 🎊 🎁 🎂 🎈 🏆 🥇 🎮 🎧 🎬 📸 🎤 🎵 🎶 " +
    "👍 👎 👏 🙌 🙏 💪 👌 ✌️ 🤟 👉 👈 👆 👇 👀 💋 🐶 🐱 🐼 🦊 🐸 🐵 🦄 🐝 🦋 🌸 🌹 🌻 🌴 🍀 🍁 🌈 ☀️ 🌙 ☁️ ❄️ 🌊 🍕 🍔 🍜 🍰 🍓 🍉 🍺 ☕ 🚗 ✈️ 🚀 🏠 ⛰️ 🏖️ 💰 💎 👑 🕶️ 🎩 💡 ⏰ 📍 ✅ ❌ ❗ ❓ 🔴 🟡 🟢 🔵").split(' ')

@Composable
fun StickerPanel(pick: (TextSpec, String) -> Unit) {
    var shapes by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips(listOf(false, true), { if (it) "Hình khối" else "Biểu tượng" }, { it == shapes }) { shapes = it }
        if (shapes) LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(Shape.entries.toList()) { s -> SpecTile(TextSpec(shape = s, color = 0xFFEC4899.toInt()), s.label) { pick(TextSpec(shape = s, color = 0xFFEC4899.toInt()), s.label) } }
        } else androidx.compose.foundation.lazy.grid.LazyHorizontalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(3), Modifier.height(156.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
            items(emojis.size) { i -> Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { TextButton({ pick(TextSpec(emojis[i]), emojis[i]) }, contentPadding = PaddingValues(0.dp)) { Text(emojis[i], fontSize = 28.sp) } } }
        }
    }
}
