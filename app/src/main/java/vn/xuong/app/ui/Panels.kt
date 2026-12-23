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

private val tiles = LruCache<String, ImageBitmap>(260)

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
fun LookPanel(ctx: Context, grade: Grade, src: Bitmap?, srcKey: String, set: (String, Grade) -> Unit) {
    val cat = remember { Catalog.get(ctx) }
    val groups = remember { cat.looks.map { it.group }.distinct() }
    var g by remember { mutableStateOf(cat.look(grade.look)?.group ?: groups[0]) }
    val list = cat.looks.filter { it.group == g }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.heightIn(min = 56.dp)) {
            if (grade.look != null) Slide("Độ đậm của ${cat.look(grade.look)?.name ?: ""}", grade.lookAmt, 0f..1f, 1f) { set("look", grade.copy(lookAmt = it)) }
            else Text("Chọn một bộ lọc để đổi màu cả khung hình", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            item { FxTile("Không", src?.asImageBitmap(), grade.look == null) { set("", grade.copy(look = null, lookAmt = 1f)) } }
            items(list, { it.id }) { l -> FxTile(l.name, tile("look:" + l.id, src, srcKey, Grade(look = l.id), emptyList()), grade.look == l.id) { set("", grade.copy(look = l.id, lookAmt = if (grade.look == l.id) grade.lookAmt else 1f)) } }
        }
        Chips(groups, { it }, { it == g }) { g = it }
    }
}

const val MAX_FX = 4

@Composable
fun FxPanel(ctx: Context, fx: List<FxUse>, src: Bitmap?, srcKey: String, set: (String, List<FxUse>) -> Unit) {
    val cat = remember { Catalog.get(ctx) }
    val groups = remember { cat.effects.map { it.group }.distinct() }
    var g by remember { mutableStateOf(cat.fx(fx.lastOrNull()?.id ?: "")?.group ?: groups[0]) }
    var focus by remember { mutableStateOf(fx.lastOrNull()?.id) }
    val cur = fx.find { it.id == focus } ?: fx.lastOrNull()
    val row = rememberLazyListState()
    LaunchedEffect(g) { row.scrollToItem(0) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.heightIn(min = 56.dp)) {
            if (cur != null) Slide("Độ mạnh của ${cat.fx(cur.id)?.name}", cur.amt, 0f..1f, cat.fx(cur.id)?.amt ?: .5f) { v -> set("fx" + cur.id, fx.map { if (it.id == cur.id) it.copy(amt = v) else it }) }
            else Text("Chạm để bật, chạm lần nữa để tắt. Dùng được tối đa $MAX_FX hiệu ứng cùng lúc.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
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

private enum class TextTab(val label: String) { TYPE("Nội dung"), STYLE("Kiểu có sẵn"), FONT("Phông"), COLOR("Màu"), STROKE("Viền"), SHADOW("Bóng"), BOX("Nền"), SPACE("Căn chỉnh") }

@Composable
fun TextPanel(spec: TextSpec, extra: List<Pair<String, @Composable () -> Unit>> = emptyList(), set: (String, TextSpec) -> Unit) {
    val shape = spec.shape != null
    val tabs = TextTab.entries.filter { !shape || it in setOf(TextTab.COLOR, TextTab.STROKE, TextTab.SHADOW) }.map { it.label } + extra.map { it.first }
    var tab by remember(shape) { mutableStateOf(tabs[0]) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Chips(tabs, { it }, { it == tab }) { tab = it }
        Column(Modifier.fillMaxWidth().heightIn(min = 118.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            when (tab) {
                "Nội dung" -> BasicTextField(spec.text, { set("text", spec.copy(text = it.take(400))) },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Raised, RoundedCornerShape(12.dp)).padding(14.dp).heightIn(min = 44.dp, max = 90.dp).verticalScroll(rememberScrollState()),
                    textStyle = TextStyle(color = Paper, fontSize = 17.sp, fontFamily = BeViet), cursorBrush = SolidColor(Amber),
                    decorationBox = { f -> if (spec.text.isEmpty()) Text("Nhập chữ ở đây", color = Dim, fontSize = 17.sp); f() })
                "Kiểu có sẵn" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(textPresets) { p -> SpecTile(p.spec.copy(text = "Chữ"), p.name) { set("", p.spec.copy(text = spec.text, align = spec.align)) } }
                }
                "Phông" -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(fontNames.entries.toList()) { (id, n) -> SpecTile(TextSpec("Việt", font = id, color = if (spec.font == id) 0xFFFFB547.toInt() else -1), n) { set("", spec.copy(font = id)) } }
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
fun Label(t: String) = Text(t, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))

@Composable
fun SpecTile(spec: TextSpec, name: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val b = remember(spec) { SpecDraw.get(ctx).render(spec, if (spec.shape != null) 40f else 64f).asImageBitmap() }
    Column(Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick, Modifier.size(88.dp, 62.dp), shape = RoundedCornerShape(10.dp), color = Color(0xFF3A3E47)) {
            androidx.compose.foundation.Image(b, name, Modifier.padding(8.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        }
        Text(name, fontSize = 11.sp, color = Dim, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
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
            items(Shape.entries.toList()) { s -> SpecTile(TextSpec(shape = s, color = 0xFFFFB547.toInt()), s.label) { pick(TextSpec(shape = s, color = 0xFFFFB547.toInt()), s.label) } }
        } else androidx.compose.foundation.lazy.grid.LazyHorizontalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(3), Modifier.height(156.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
            items(emojis.size) { i -> Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { TextButton({ pick(TextSpec(emojis[i]), emojis[i]) }, contentPadding = PaddingValues(0.dp)) { Text(emojis[i], fontSize = 28.sp) } } }
        }
    }
}
