package vn.xuong.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.xuong.app.video.*
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val CLIP_H = 56.dp
private val BAR_H = 28.dp

/** Xếp lớp phủ vào các hàng sao cho không đè nhau. */
fun lanes(list: List<Overlay>): Map<String, Int> {
    val ends = ArrayList<Long>()
    return list.sortedBy { it.startMs }.associate { o ->
        var i = ends.indexOfFirst { it <= o.startMs }
        if (i < 0) { ends += 0L; i = ends.size - 1 }
        ends[i] = o.endMs
        o.id to i
    }
}

@Composable
fun Timeline(vm: VideoVM, real: Project, pv: Preview, compact: Boolean, onAdd: () -> Unit, onMusic: () -> Unit, onJoint: (String) -> Unit) {
    val dens = LocalDensity.current
    var pps by remember { mutableFloatStateOf(with(dens) { 56.dp.toPx() }) }
    var width by remember { mutableIntStateOf(0) }
    /** Đang kéo mép clip: chỉ đổi hình trên dòng thời gian, thả tay mới ghi. */
    var trim by remember { mutableStateOf<Triple<String, Long, Long>?>(null) }
    val p = trim?.let { t -> real.update(t.first) { it.copy(inMs = t.second, outMs = t.third) } } ?: real
    val scroll = rememberScrollableState { d -> val b = pv.positionMs; pv.seek(b - (d / pps * 1000).toLong().let { if (it == 0L) (if (d > 0) 1L else -1L) else it }); if (pv.positionMs == b) 0f else d }
    val rows = remember(real.overlays) { lanes(real.overlays) }
    val laneCount = (rows.values.maxOrNull() ?: -1) + 1
    val shownLanes = if (compact) min(1, laneCount) else min(3, laneCount)

    fun x(ms: Long) = ((ms - pv.positionMs) / 1000f * pps + width / 2f).roundToInt()

    Box(
        Modifier.fillMaxWidth().height(20.dp + CLIP_H + 6.dp + (BAR_H + 4.dp) * shownLanes + if (compact) 4.dp else BAR_H + 10.dp).background(Color(0xFF17181C)).clipToBounds().onSizeChanged { width = it.width }
            .semantics { contentDescription = "Dòng thời gian" }
            .scrollable(scroll, Orientation.Horizontal)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (e.changes.count { it.pressed } >= 2) { pps = (pps * e.calculateZoom()).coerceIn(12f, 900f); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) { detectTapGestures { vm.clipId = null; vm.overlayId = null } }
            .drawBehind {
                val step = listOf(.5f, 1f, 2f, 5f, 10f, 30f, 60f).first { it * pps > 46.dp.toPx() || it == 60f }
                val t0 = max(0f, (pv.positionMs / 1000f - width / 2f / pps)); var k = ceil(t0 / step).toInt()
                val paint = android.graphics.Paint(1).apply { color = 0xFF7C808A.toInt(); textSize = 10.sp.toPx(); textAlign = android.graphics.Paint.Align.CENTER }
                while (k * step <= pv.positionMs / 1000f + width / 2f / pps) { val s = k * step; drawContext.canvas.nativeCanvas.drawText(if (s % 1 == 0f) "%d:%02d".format(s.toInt() / 60, s.toInt() % 60) else "·", x((s * 1000).toLong()).toFloat(), 14.dp.toPx(), paint); k++ }
            },
    ) {
        p.clips.forEachIndexed { i, c ->
            key(c.id) {
                val start = p.startOf(i)
                val w = with(dens) { max(2f, c.durMs / 1000f * pps - 2.dp.toPx()).toDp() }
                val on = vm.clipId == c.id
                Box(Modifier.offset { IntOffset(x(start), 20.dp.roundToPx()) }.size(w, CLIP_H).clip(RoundedCornerShape(7.dp)).background(Raised)
                    .semantics { contentDescription = "Clip ${i + 1}" }
                    .clickable { vm.clipId = if (on) null else c.id; vm.overlayId = null }
                    .drawBehind {
                        val tw = (size.height * (c.w / c.h.toFloat()).coerceIn(.5f, 1.8f))
                        val off = x(start)
                        var k = max(0, ((-off) / tw).toInt())
                        while (k * tw < size.width && off + k * tw < width) {
                            val ms = min(c.outMs - 1, c.inMs + (k * tw / pps * 1000 * c.speed).toLong())
                            val im = vm.thumbs[vm.thumbKey(c, ms)]
                            if (im == null) vm.askThumb(c, ms) else {
                                val s = max(tw / im.width, size.height / im.height); val sw = min(im.width, (tw / s).roundToInt()); val sh = min(im.height, (size.height / s).roundToInt())
                                clipRect { drawImage(im, IntOffset((im.width - sw) / 2, (im.height - sh) / 2), IntSize(sw, sh), IntOffset((k * tw).roundToInt(), 0), IntSize(ceil(tw).toInt(), size.height.toInt())) }
                            }
                            k++
                        }
                    }
                    .then(if (on) Modifier.border(2.5.dp, Amber, RoundedCornerShape(7.dp)) else Modifier)) {
                    val tags = listOfNotNull(if (c.speed != 1f) "%.2f×".format(c.speed) else null, if (c.fx.isNotEmpty() || c.grade.look != null) "fx" else null, if (c.audio && c.volume == 0f) "tắt tiếng" else null)
                    if (tags.isNotEmpty()) Text(tags.joinToString(" · "), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = if (on) 20.dp else 4.dp, top = 4.dp).background(Color(0xB3131417), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }
        }
        // Mép kéo của clip đang chọn nằm trên cùng, vùng chạm rộng hơn phần nhìn thấy
        p.clips.indexOfFirst { it.id == vm.clipId }.takeIf { it >= 0 }?.let { i ->
            val c = p.clips[i]
            for (left in listOf(true, false)) key(c.id, left) {
                val edge = if (left) p.startOf(i) else p.startOf(i) + c.durMs
                Handle(Modifier.offset { IntOffset(x(edge) - (if (left) 14 else 18).dp.roundToPx(), 20.dp.roundToPx()) }, CLIP_H, if (left) "Kéo đầu clip" else "Kéo cuối clip", c.id to left,
                    onDrag = { dx ->
                        val b = trim ?: Triple(c.id, c.inMs, c.outMs)
                        val d = (dx / pps * 1000 * c.speed).toLong(); val m = (Project.MIN * c.speed).toLong() + 1
                        val lim = if (c.image) 60_000L else c.srcMs
                        trim = if (left) b.copy(second = (b.second + d).coerceIn(0, b.third - m)) else b.copy(third = (b.third + d).coerceIn(b.second + m, lim))
                    },
                    onEnd = {
                        trim?.let { t ->
                            trim = null
                            vm.edit { x -> x.update(t.first) { if (it.image) it.copy(inMs = 0, outMs = t.third - t.second, srcMs = max(it.srcMs, t.third - t.second)) else it.copy(inMs = t.second, outMs = t.third) } }
                            vm.project?.let { n -> val k = n.clips.indexOfFirst { it.id == t.first }; if (k >= 0) pv.seek(if (left) n.startOf(k) else n.startOf(k) + n.clips[k].durMs - 50) }
                        }
                    })
            }
        }
        p.clips.forEachIndexed { i, c ->
            if (i > 0 && trim == null) key("j" + c.id) {
                Box(Modifier.offset { IntOffset(x(p.startOf(i)) - 20.dp.roundToPx(), 20.dp.roundToPx() + 8.dp.roundToPx()) }.size(40.dp).semantics { contentDescription = "Chuyển cảnh trước clip ${i + 1}" }.clickable { onJoint(c.id) }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).background(if (c.trans != null) Amber else Paper, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Icon(if (c.trans != null) Icons.Outlined.SwapHoriz else Icons.Outlined.Add, null, tint = Ink, modifier = Modifier.size(18.dp)) }
                }
            }
        }

        val top = 20.dp + CLIP_H + 6.dp
        p.overlays.forEach { o ->
            val lane = rows[o.id] ?: 0
            val on = vm.overlayId == o.id
            if (lane < shownLanes || on) key(o.id) {
                val y = top + (BAR_H + 4.dp) * min(lane, max(0, shownLanes - 1))
                Box(Modifier.offset { IntOffset(x(o.startMs), y.roundToPx()) }.size(with(dens) { max(8f, (o.endMs - o.startMs) / 1000f * pps).toDp() }, BAR_H).clip(RoundedCornerShape(6.dp)).background(if (on) Amber else Jade)
                    .clickable { vm.overlayId = if (on) null else o.id; vm.clipId = null }
                    .then(if (on) Modifier.pointerInput(o.id) { var acc = 0f; detectHorizontalDragGestures { ch, dx -> ch.consume(); acc += dx; val d = (acc / pps * 1000).toLong(); if (d != 0L) { acc -= d / 1000f * pps; val end = vm.project?.durMs ?: 0; vm.editOverlay("omv") { v -> val s = (v.startMs + d).coerceIn(0, max(0, end - (v.endMs - v.startMs))); v.copy(startMs = s, endMs = s + v.endMs - v.startMs) } } } } else Modifier),
                    contentAlignment = Alignment.CenterStart) { Text(o.spec?.let { it.shape?.label ?: it.text.lineSequence().first() } ?: "Ảnh dán", color = Ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp)) }
                if (on) for (left in listOf(true, false)) key(left) {
                    Handle(Modifier.offset { IntOffset(x(if (left) o.startMs else o.endMs) - (if (left) 14 else 18).dp.roundToPx(), y.roundToPx()) }, BAR_H, if (left) "Kéo đầu chữ" else "Kéo cuối chữ", o.id to left,
                        onDrag = { dx -> val d = (dx / pps * 1000).toLong(); val end = vm.project?.durMs ?: 0; vm.editOverlay("otr") { if (left) it.copy(startMs = (it.startMs + d).coerceIn(0, it.endMs - 200)) else it.copy(endMs = (it.endMs + d).coerceIn(it.startMs + 200, max(it.startMs + 200, end))) } }, onEnd = {})
                }
            }
        }
        if (!compact) {
            val y = top + (BAR_H + 4.dp) * shownLanes
            val m = p.music
            val len = if (m == null) p.durMs else if (m.loop) p.durMs else min(p.durMs, m.srcMs - m.inMs)
            Row(Modifier.offset { IntOffset(x(0), y.roundToPx()) }.size(with(dens) { max(120.dp.toPx(), len / 1000f * pps).toDp() }, BAR_H).clip(RoundedCornerShape(6.dp)).background(if (m == null) Raised else Color(0xFF4B5F8F)).clickable(onClick = onMusic).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MusicNote, null, tint = if (m == null) Dim else Paper, modifier = Modifier.size(16.dp))
                Text(m?.name ?: "Chưa có nhạc nền", fontSize = 12.sp, color = if (m == null) Dim else Paper, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Box(Modifier.offset { IntOffset(max(x(p.durMs) + 10.dp.roundToPx(), 0), 28.dp.roundToPx()) }.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Paper).clickable(onClick = onAdd).semantics { contentDescription = "Thêm clip vào cuối" }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, null, tint = Ink) }
        Box(Modifier.align(Alignment.TopCenter).width(2.dp).fillMaxHeight().background(Paper))
    }
}

@Composable
private fun Handle(modifier: Modifier, h: androidx.compose.ui.unit.Dp, label: String, key: Any, onDrag: (Float) -> Unit, onEnd: () -> Unit) {
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    Box(modifier.size(32.dp, h).semantics { contentDescription = label }.pointerInput(key) { detectHorizontalDragGestures(onDragEnd = { end() }, onDragCancel = { end() }) { c, dx -> c.consume(); drag(dx) } }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(12.dp, h).background(Amber, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) { Box(Modifier.size(2.dp, 12.dp).background(Ink)) }
    }
}
