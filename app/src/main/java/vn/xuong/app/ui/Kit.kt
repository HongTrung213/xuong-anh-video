package vn.xuong.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.xuong.app.R
import vn.xuong.app.core.palette
import kotlin.math.abs
import kotlin.math.roundToInt

// Màu theo vai trò. Chỗ nào cần màu đều lấy từ đây, không viết mã màu riêng trong từng màn hình.
val Ink = Color(0xFF0B0E17)
val Panel = Color(0xFF161B28)
val Raised = Color(0xFF232A3B)
val Line = Color(0xFF333C52)
/** Rãnh thanh kéo: phải nổi trên [Panel] ít nhất 3:1. */
val Groove = Color(0xFF64718F)
val Paper = Color(0xFFF5F7FB)
val Dim = Color(0xFF94A3B8)
/** Màu chính: nền của nút quan trọng nhất, viền của thứ đang chọn. Chữ đặt lên trên dùng [Ink]. */
val Rose = Color(0xFFEC4899)
/** Hồng nhạt hơn cho chữ và biểu tượng, để đủ tương phản trên nền tối. */
val Blush = Color(0xFFF472B6)
/** Nền của lựa chọn đang bật, đi kèm viền [Rose]. Nền hồng đặc chỉ dành cho nút chính. */
val Tint = Color(0xFF45203A)
val Sky = Color(0xFF60A5FA)
val Violet = Color(0xFFA78BFA)
val Cyan = Color(0xFF22D3EE)
val Alarm = Color(0xFFF87171)
val Shade = Color(0xB30B0E17)

val BeViet = FontFamily(Font(R.font.bevietnam_regular), Font(R.font.bevietnam_medium, FontWeight.Medium), Font(R.font.bevietnam_bold, FontWeight.Bold), Font(R.font.bevietnam_black, FontWeight.Black))

private fun face(size: Int, line: Int, w: FontWeight) = TextStyle(fontFamily = BeViet, fontSize = size.sp, lineHeight = line.sp, fontWeight = w)

/** Năm cỡ chữ cho cả app: 28, 20, 16, 14, 12. */
private val scale = run {
    val big = face(28, 36, FontWeight.Black); val title = face(20, 28, FontWeight.Bold); val head = face(16, 24, FontWeight.Bold)
    val body = face(14, 20, FontWeight.Normal); val label = face(12, 16, FontWeight.Medium)
    Typography(headlineLarge = big, headlineMedium = big, headlineSmall = title, titleLarge = title, titleMedium = head, titleSmall = head,
        bodyLarge = face(16, 24, FontWeight.Normal), bodyMedium = body, bodySmall = label, labelLarge = face(14, 20, FontWeight.Bold), labelMedium = label, labelSmall = label)
}
val Txt: Typography @Composable @ReadOnlyComposable get() = MaterialTheme.typography

@Composable
fun XuongTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Rose, onPrimary = Ink, secondary = Violet, onSecondary = Ink, secondaryContainer = Raised, onSecondaryContainer = Paper, tertiary = Sky, onTertiary = Ink, background = Ink, onBackground = Paper, surface = Panel, onSurface = Paper,
            surfaceVariant = Raised, onSurfaceVariant = Dim, outline = Line, error = Alarm, onError = Ink, surfaceContainerHigh = Panel, surfaceContainer = Panel, surfaceContainerLow = Panel, surfaceContainerHighest = Raised),
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(24.dp)),
        typography = scale,
    ) { Surface(color = Ink, contentColor = Paper, content = content) }
}

/** Bảng mới mở thì trồi nhẹ lên từ dưới. Máy tắt hiệu ứng chuyển động thì hiện ngay. */
@Composable
fun Modifier.rise(): Modifier {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(200, easing = LinearOutSlowInEasing)) }
    return graphicsLayer { alpha = .3f + .7f * t.value; translationY = (1 - t.value) * 24.dp.toPx() }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Paper, enabled: Boolean = true, onClick: () -> Unit) {
    val c = if (enabled) tint else tint.copy(alpha = .38f)
    Column(
        modifier.heightIn(min = 76.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c, modifier = Modifier.size(24.dp))
        Text(label, color = c, style = Txt.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

class Act(val icon: ImageVector, val label: String, val danger: Boolean = false, val go: () -> Unit)
/** Một nhóm công cụ. Nhóm không có [acts] thì bấm vào là mở thẳng bảng của nó. */
class Group(val label: String, val acts: List<Act> = emptyList(), val open: (() -> Unit)? = null)

/**
 * Thanh công cụ hai tầng: các nút của nhóm đang mở nằm trên, tên nhóm nằm dưới.
 * Mỗi nhóm tối đa năm nút nên lúc nào cũng thấy đủ, không phải vuốt ngang đi tìm.
 */
@Composable
fun Dock(groups: List<Group>, at: String, enabled: Boolean = true, pick: (String) -> Unit) {
    val g = groups.find { it.label == at && it.open == null } ?: groups.first { it.open == null }
    Column(Modifier.fillMaxWidth().background(Panel)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp)) {
            g.acts.forEach { a -> ToolButton(a.icon, a.label, Modifier.weight(1f), if (a.danger) Alarm else Paper, enabled, a.go) }
        }
        if (groups.size > 1) {
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                groups.forEach { x ->
                    val on = x === g
                    Row(Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).selectable(on, enabled, Role.Tab) { if (x.open != null) x.open.invoke() else pick(x.label) }.padding(horizontal = 12.dp)
                        .drawBehind { if (on) drawRoundRect(Rose, Offset(0f, size.height - 4.dp.toPx()), Size(size.width, 3.dp.toPx()), CornerRadius(2.dp.toPx())) }, verticalAlignment = Alignment.CenterVertically) {
                        if (x.open != null) Icon(Icons.Outlined.AutoFixHigh, null, Modifier.padding(end = 6.dp).size(18.dp), tint = Blush)
                        Text(x.label, style = Txt.labelLarge, maxLines = 1, color = if (x.open != null) Blush else if (on) Paper else Dim)
                    }
                }
            }
        }
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Paper, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier.size(48.dp), enabled) { Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = .38f)) }

/** Nhìn thấy cao 40dp nhưng vùng chạm đủ 48dp. */
@Composable
fun Chip(text: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val back by animateColorAsState(if (active) Tint else Raised, tween(150), label = "chip")
    Box(modifier.heightIn(min = 48.dp).semantics { contentDescription = text }.selectable(active, interactionSource = null, indication = null, role = Role.RadioButton, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(back).then(if (active) Modifier.border(1.5.dp, Rose, RoundedCornerShape(20.dp)) else Modifier).clickable(onClick = onClick).clearAndSetSemantics { }.padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(text, color = Paper, style = Txt.labelLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1)
        }
    }
}

@Composable
fun <T> Chips(list: List<T>, label: (T) -> String, active: (T) -> Boolean, modifier: Modifier = Modifier, pick: (T) -> Unit) =
    LazyRow(modifier.fillMaxWidth(), rememberLazyListState(maxOf(0, list.indexOfFirst(active) - 1)), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { items(list) { Chip(label(it), active(it)) { pick(it) } } }

/** Thanh kéo: chạm hai lần về giá trị gốc, không giật khi cuộn dọc. */
@Composable
fun Slide(label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, reset: Float = range.start, text: (Float) -> String = { "${(it * 100).roundToInt()}" }, modifier: Modifier = Modifier, onEnd: () -> Unit = {}, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    val now by rememberUpdatedState(value)
    val buzz = LocalHapticFeedback.current
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Txt.bodyMedium, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Text(text(value), style = Txt.labelLarge.copy(fontFeatureSettings = "tnum"), color = if (value == reset) Dim else Paper)
        }
        val span = range.endInclusive - range.start
        Box(Modifier.fillMaxWidth().height(40.dp)
            .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range); setProgress { change(it.coerceIn(range)); end(); true } }
            .pointerInput(range, reset) {
                val pad = 10.dp.toPx()
                var lastTap = 0L
                awaitEachGesture {
                    val d = awaitFirstDown()
                    val w = size.width - pad * 2
                    fun at(x: Float) { var v = range.start + ((x - pad) / w).coerceIn(0f, 1f) * span; if (abs(v - reset) < span * .015f) v = reset; if (v == reset && now != reset) buzz.performHapticFeedback(HapticFeedbackType.SegmentTick); change(v) }
                    if (d.uptimeMillis - lastTap < 300) { change(reset); end(); lastTap = 0; return@awaitEachGesture }
                    val s = awaitHorizontalTouchSlopOrCancellation(d.id) { c, _ -> c.consume(); at(c.position.x) }
                    if (s != null) { horizontalDrag(s.id) { it.consume(); at(it.position.x) }; end() }
                    else if (currentEvent.changes.all { !it.pressed }) { lastTap = d.uptimeMillis; if (abs(d.position.x - pad - (now - range.start) / span * w) > 24.dp.toPx()) { at(d.position.x); end() } }
                }
            }
            .drawBehind {
                val pad = 10.dp.toPx(); val w = size.width - pad * 2; val y = size.height / 2; val th = 4.dp.toPx()
                fun x(v: Float) = pad + (v - range.start) / span * w
                drawRoundRect(Groove, Offset(pad, y - th / 2), Size(w, th), CornerRadius(th))
                val a = x(reset); val b = x(value)
                drawRoundRect(Rose, Offset(minOf(a, b), y - th / 2), Size(abs(a - b), th), CornerRadius(th))
                drawCircle(Dim, 2.5.dp.toPx(), Offset(a, y))
                drawCircle(Paper, 10.dp.toPx(), Offset(b, y))
            })
    }
        IconBtn(Icons.Outlined.Refresh, "Đưa $label về mức gốc", value != reset, Dim) { onChange(reset); onEnd() }
    }
}

@Composable
fun Swatches(current: Int?, allowNone: Boolean = false, noneLabel: String = "Không", modifier: Modifier = Modifier, pick: (Int?) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (allowNone) item { Chip(noneLabel, current == null) { pick(null) } }
        item { Chip("Tự chọn", custom) { custom = !custom } }
        if (custom) item { HuePicker(current ?: -1) { pick(it) } }
        items(palette) { c ->
            Box(Modifier.size(48.dp).padding(4.dp).clip(CircleShape).background(Color(c)).border(BorderStroke(if (c == current) 3.dp else 1.dp, if (c == current) Rose else Line), CircleShape)
                .semantics { contentDescription = "Màu #%06X".format(c and 0xFFFFFF) }.clickable { pick(c) })
        }
    }
}

/** Kéo ngang chọn sắc, kéo dọc chọn đậm nhạt. */
@Composable
private fun HuePicker(current: Int, pick: (Int) -> Unit) {
    val cb by rememberUpdatedState(pick)
    Box(Modifier.size(210.dp, 56.dp).clip(RoundedCornerShape(12.dp)).pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume()
            fun at(o: Offset) {
                val y = (o.y / size.height).coerceIn(0f, 1f)
                cb(android.graphics.Color.HSVToColor(floatArrayOf((o.x / size.width).coerceIn(0f, 1f) * 360, if (y < .5f) y * 2 else 1f, if (y < .5f) 1f else 1.5f - y)))
            }
            at(d.position)
            while (true) { val e = awaitPointerEvent(); val c = e.changes.firstOrNull() ?: break; c.consume(); if (!c.pressed) break; at(c.position) }
        }
    }.drawBehind {
        drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360, 1f, 1f) }))
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White, Color.Transparent, Color.Black.copy(alpha = .5f))))
    }.border(1.dp, Color(current), RoundedCornerShape(12.dp)))
}

@Composable
fun PanelBox(title: String, onClose: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().rise().background(Panel, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).padding(top = 4.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Txt.titleMedium, modifier = Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing()
            TextButton(onClose) { Icon(Icons.Outlined.Check, null, Modifier.size(20.dp)); Text("Xong", Modifier.padding(start = 6.dp)) }
        }
        content()
    }
}

/** Câu giải thích ngắn trong bảng. */
@Composable
fun Hint(text: String, hot: Boolean = false, modifier: Modifier = Modifier) = Text(text, modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = if (hot) Blush else Dim, style = Txt.bodyMedium)

/** Nút chính của một tờ chọn, luôn rộng hết khổ và nằm cuối. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Button(onClick, modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text(text, style = Txt.titleMedium) }

@Composable
fun SheetTitle(text: String, note: String? = null) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
    Text(text, style = Txt.titleLarge, modifier = Modifier.semantics { heading() })
    if (note != null) Text(note, style = Txt.bodyMedium, color = Dim, modifier = Modifier.padding(top = 4.dp))
}

/** Ô chọn hiệu ứng có ảnh xem trước. Đang chọn thì có cả viền lẫn dấu tích, không chỉ khác màu. */
@Composable
fun FxTile(name: String, thumb: ImageBitmap?, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(80.dp).clip(RoundedCornerShape(12.dp)).selectable(active, role = Role.RadioButton, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(80.dp).clip(RoundedCornerShape(12.dp)).background(Raised).then(if (active) Modifier.border(3.dp, Rose, RoundedCornerShape(12.dp)) else Modifier)) {
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (active) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(20.dp).background(Rose, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = Ink) }
        }
        Text(name, style = Txt.labelMedium, color = if (active) Paper else Dim, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 4.dp).heightIn(min = 32.dp))
    }
}

/** Ô chọn khung: thấy trọn cả khung, không cắt bớt. */
@Composable
fun FrameTile(name: String, thumb: ImageBitmap?, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(96.dp).clip(RoundedCornerShape(12.dp)).selectable(active, role = Role.RadioButton, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp, 120.dp).clip(RoundedCornerShape(12.dp)).background(Raised).then(if (active) Modifier.border(3.dp, Rose, RoundedCornerShape(12.dp)) else Modifier)) {
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
            if (active) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(20.dp).background(Rose, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = Ink) }
        }
        Text(name, style = Txt.labelMedium, color = if (active) Paper else Dim, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 4.dp).heightIn(min = 32.dp))
    }
}

@Composable
fun Busy(label: String, progress: Float? = null, onCancel: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().background(Color(0xCC05070C)).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }, contentAlignment = Alignment.Center) {
        Column(Modifier.width(296.dp).background(Panel, RoundedCornerShape(24.dp)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (progress == null) CircularProgressIndicator(trackColor = Raised) else {
                Text("${(progress * 100).roundToInt()}%", style = Txt.headlineLarge.copy(fontFeatureSettings = "tnum"))
                LinearProgressIndicator({ progress }, Modifier.padding(top = 12.dp).fillMaxWidth().height(6.dp), trackColor = Raised, drawStopIndicator = {})
            }
            Text(label, Modifier.padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = Txt.bodyMedium)
            if (onCancel != null) FilledTonalButton(onCancel, Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("Hủy") }
        }
    }
}

@Composable
fun rememberCenteredList(index: Int) = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, index - 1))
