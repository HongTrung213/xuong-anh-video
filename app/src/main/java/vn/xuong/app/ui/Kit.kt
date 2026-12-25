package vn.xuong.app.ui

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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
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

val Ink = Color(0xFF131417)
val Panel = Color(0xFF1D1F24)
val Raised = Color(0xFF2A2D34)
val Line = Color(0xFF3A3E47)
val Paper = Color(0xFFEDEBE6)
val Dim = Color(0xFF9DA1AB)
val Amber = Color(0xFFFFB547)
val Jade = Color(0xFF6FB3A5)
val Alarm = Color(0xFFFF6B5E)

val BeViet = FontFamily(Font(R.font.bevietnam_regular), Font(R.font.bevietnam_medium, FontWeight.Medium), Font(R.font.bevietnam_bold, FontWeight.Bold), Font(R.font.bevietnam_black, FontWeight.Black))

@Composable
fun XuongTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.v() = copy(fontFamily = BeViet)
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Amber, onPrimary = Ink, secondary = Jade, onSecondary = Ink, secondaryContainer = Raised, onSecondaryContainer = Paper, background = Ink, onBackground = Paper, surface = Panel, onSurface = Paper,
            surfaceVariant = Raised, onSurfaceVariant = Dim, outline = Line, error = Alarm, surfaceContainerHigh = Panel, surfaceContainer = Panel, surfaceContainerHighest = Raised),
        typography = Typography(bodyLarge = base.bodyLarge.v(), bodyMedium = base.bodyMedium.v(), bodySmall = base.bodySmall.v(), labelLarge = base.labelLarge.v(), labelMedium = base.labelMedium.v(),
            labelSmall = base.labelSmall.v(), titleLarge = base.titleLarge.v(), titleMedium = base.titleMedium.v(), titleSmall = base.titleSmall.v(), headlineMedium = base.headlineMedium.v(), headlineSmall = base.headlineSmall.v()),
    ) { Surface(color = Ink, contentColor = Paper, content = content) }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = if (!enabled) Dim.copy(alpha = .4f) else if (active) Amber else Paper
    Column(
        Modifier.widthIn(min = 68.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c, modifier = Modifier.size(24.dp))
        Text(label, color = c, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Paper, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier, enabled) { Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = .3f)) }

@Composable
fun Chip(text: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (active) Amber else Raised).clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (active) Ink else Paper, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

@Composable
fun <T> Chips(list: List<T>, label: (T) -> String, active: (T) -> Boolean, modifier: Modifier = Modifier, pick: (T) -> Unit) =
    LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { items(list) { Chip(label(it), active(it)) { pick(it) } } }

/** Thanh kéo: chạm hai lần về giá trị gốc, không giật khi cuộn dọc. */
@Composable
fun Slide(label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, reset: Float = range.start, text: (Float) -> String = { "${(it * 100).roundToInt()}" }, modifier: Modifier = Modifier, onEnd: () -> Unit = {}, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    val now by rememberUpdatedState(value)
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, color = Dim, modifier = Modifier.weight(1f))
            Text(text(value), fontSize = 13.sp, color = if (value == reset) Dim else Amber, fontWeight = FontWeight.Medium)
        }
        val span = range.endInclusive - range.start
        Box(Modifier.fillMaxWidth().height(36.dp)
            .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range); setProgress { change(it.coerceIn(range)); end(); true } }
            .pointerInput(range, reset) {
                val pad = 10.dp.toPx()
                var lastTap = 0L
                awaitEachGesture {
                    val d = awaitFirstDown()
                    val w = size.width - pad * 2
                    fun at(x: Float) { var v = range.start + ((x - pad) / w).coerceIn(0f, 1f) * span; if (abs(v - reset) < span * .015f) v = reset; change(v) }
                    if (d.uptimeMillis - lastTap < 300) { change(reset); end(); lastTap = 0; return@awaitEachGesture }
                    val s = awaitHorizontalTouchSlopOrCancellation(d.id) { c, _ -> c.consume(); at(c.position.x) }
                    if (s != null) { horizontalDrag(s.id) { it.consume(); at(it.position.x) }; end() }
                    else if (currentEvent.changes.all { !it.pressed }) { lastTap = d.uptimeMillis; if (abs(d.position.x - pad - (now - range.start) / span * w) > 24.dp.toPx()) { at(d.position.x); end() } }
                }
            }
            .drawBehind {
                val pad = 10.dp.toPx(); val w = size.width - pad * 2; val y = size.height / 2; val th = 4.dp.toPx()
                fun x(v: Float) = pad + (v - range.start) / span * w
                drawRoundRect(Line, Offset(pad, y - th / 2), Size(w, th), CornerRadius(th))
                val a = x(reset); val b = x(value)
                drawRoundRect(Amber, Offset(minOf(a, b), y - th / 2), Size(abs(a - b), th), CornerRadius(th))
                drawCircle(Dim, 2.5.dp.toPx(), Offset(a, y))
                drawCircle(Paper, 9.dp.toPx(), Offset(b, y))
            })
    }
}

@Composable
fun Swatches(current: Int?, allowNone: Boolean = false, noneLabel: String = "Không", modifier: Modifier = Modifier, pick: (Int?) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (allowNone) item { Chip(noneLabel, current == null) { pick(null) } }
        item { Chip("Tự chọn", custom) { custom = !custom } }
        if (custom) item { HuePicker(current ?: -1) { pick(it) } }
        items(palette) { c ->
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(c)).border(BorderStroke(if (c == current) 3.dp else 1.dp, if (c == current) Amber else Line), CircleShape)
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
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing()
            TextButton(onClose) { Text("Xong", color = Amber, fontWeight = FontWeight.Bold) }
        }
        content()
    }
}

/** Ô chọn hiệu ứng có ảnh xem trước. */
@Composable
fun FxTile(name: String, thumb: ImageBitmap?, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(76.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(Raised).then(if (active) Modifier.border(2.5.dp, Amber, RoundedCornerShape(10.dp)) else Modifier)) {
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(name, fontSize = 11.sp, lineHeight = 14.sp, color = if (active) Amber else Dim, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 4.dp).heightIn(min = 28.dp))
    }
}

@Composable
fun Busy(label: String, progress: Float? = null, onCancel: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }, contentAlignment = Alignment.Center) {
        Column(Modifier.background(Panel, RoundedCornerShape(18.dp)).padding(28.dp).widthIn(min = 200.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (progress == null) CircularProgressIndicator(color = Amber) else {
                Text("${(progress * 100).roundToInt()}%", fontSize = 34.sp, fontWeight = FontWeight.Black)
                LinearProgressIndicator({ progress }, Modifier.padding(top = 12.dp).width(220.dp), color = Amber, trackColor = Raised)
            }
            Text(label, Modifier.padding(top = 16.dp).widthIn(max = 240.dp), textAlign = TextAlign.Center, fontSize = 14.sp)
            if (onCancel != null) TextButton(onCancel, Modifier.padding(top = 6.dp)) { Text("Hủy", color = Alarm) }
        }
    }
}

@Composable
fun rememberCenteredList(index: Int) = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, index - 1))
