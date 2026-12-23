package vn.xuong.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VideoLibrary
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
import androidx.compose.ui.zIndex
import vn.xuong.app.video.*
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val CLIP_H = 56.dp
private val BAR_H = 28.dp
private val PIP_H = 40.dp
private val GAP = 4.dp
private val RULER = 20.dp
private val Tape = Color(0xFF4B5F8F)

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

/** Phần đang kéo dở của một đoạn ở hàng phụ. Chỉ khi thả tay mới ghi vào dự án. */
private class Drag(val id: String, val start: Long, val inMs: Long, val outMs: Long, val dy: Float = 0f)

@Composable
fun Timeline(vm: VideoVM, real: Project, pv: Preview, compact: Boolean, onAdd: () -> Unit, onPip: () -> Unit, onSound: () -> Unit, onJoint: (String) -> Unit) {
    val dens = LocalDensity.current
    var pps by remember { mutableFloatStateOf(with(dens) { 56.dp.toPx() }) }
    var width by remember { mutableIntStateOf(0) }
    /** Đang kéo mép clip: chỉ đổi hình trên dòng thời gian, thả tay mới ghi. */
    var trim by remember { mutableStateOf<Triple<String, Long, Long>?>(null) }
    var drag by remember { mutableStateOf<Drag?>(null) }
    val p = trim?.let { t -> real.copy(clips = real.clips.map { if (it.id == t.first) it.copy(inMs = t.second, outMs = t.third) else it }) } ?: real
    val scroll = rememberScrollableState { d -> val b = pv.positionMs; pv.seek(b - (d / pps * 1000).toLong().let { if (it == 0L) (if (d > 0) 1L else -1L) else it }); if (pv.positionMs == b) 0f else d }
    val rows = remember(real.overlays) { lanes(real.overlays) }
    val textLanes = (rows.values.maxOrNull() ?: -1) + 1
    val pipLanes = p.pips.maxOfOrNull { it.lane + 1 } ?: 0
    val soundLanes = p.sounds.maxOfOrNull { it.lane + 1 } ?: 0

    // Từ trên xuống: các hàng video chồng, hàng chính, chữ, rồi tới các hàng âm thanh
    fun pipY(lane: Int) = BAR_H + GAP + (PIP_H + GAP) * (pipLanes - 1 - lane)
    val mainY = BAR_H + GAP + (PIP_H + GAP) * pipLanes
    fun textY(lane: Int) = mainY + CLIP_H + 6.dp + (BAR_H + GAP) * lane
    fun soundY(lane: Int) = textY(textLanes) + (BAR_H + GAP) * lane
    val content = soundY(soundLanes) + BAR_H + 6.dp
    val area = content.coerceAtMost(if (compact) 92.dp else 236.dp)
    val down = rememberScrollState()
    val focus = when {
        vm.pipId != null -> vm.pip?.let { pipY(it.lane) to PIP_H }
        vm.soundId != null -> vm.sound?.let { soundY(it.lane) to BAR_H }
        vm.overlayId != null -> rows[vm.overlayId]?.let { textY(it) to BAR_H }
        else -> mainY to CLIP_H
    } ?: (mainY to CLIP_H)
    // Đang chọn gì thì cuộn cho hàng đó nằm gọn trong phần nhìn thấy
    LaunchedEffect(focus, area, down.maxValue) {
        val top = with(dens) { focus.first.toPx() }; val end = top + with(dens) { focus.second.toPx() }; val h = with(dens) { area.toPx() }
        if (top < down.value) down.animateScrollTo((top - 8).toInt().coerceAtLeast(0)) else if (end > down.value + h) down.animateScrollTo((end - h + 8).toInt())
    }

    fun x(ms: Long) = ((ms - pv.positionMs) / 1000f * pps + width / 2f).roundToInt()
    fun ms(px: Float) = (px / pps * 1000).toLong()
    fun wide(ms: Long) = with(dens) { max(8f, ms / 1000f * pps).toDp() }

    Box(
        Modifier.fillMaxWidth().height(RULER + area).background(Color(0xFF17181C)).clipToBounds().onSizeChanged { width = it.width }
            .semantics { contentDescription = "Dòng thời gian" }
            .scrollable(scroll, Orientation.Horizontal)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (e.changes.count { it.pressed } >= 2) { pps = (pps * e.calculateZoom()).coerceIn(12f, 900f); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) { detectTapGestures { vm.pick() } }
            .drawBehind {
                val step = listOf(.5f, 1f, 2f, 5f, 10f, 30f, 60f).first { it * pps > 46.dp.toPx() || it == 60f }
                val t0 = max(0f, (pv.positionMs / 1000f - width / 2f / pps)); var k = ceil(t0 / step).toInt()
                val paint = android.graphics.Paint(1).apply { color = 0xFF7C808A.toInt(); textSize = 10.sp.toPx(); textAlign = android.graphics.Paint.Align.CENTER }
                while (k * step <= pv.positionMs / 1000f + width / 2f / pps) { val s = k * step; drawContext.canvas.nativeCanvas.drawText(if (s % 1 == 0f) "%d:%02d".format(s.toInt() / 60, s.toInt() % 60) else "·", x((s * 1000).toLong()).toFloat(), 14.dp.toPx(), paint); k++ }
            },
    ) {
        Box(Modifier.padding(top = RULER).fillMaxWidth().height(area).verticalScroll(down)) { Box(Modifier.fillMaxWidth().height(content)) {
            AddRow("Thêm video hoặc ảnh chồng lên", Icons.Outlined.VideoLibrary, Modifier.offset { IntOffset(x(0), 0) }, onPip)

            // --- hàng video chồng ---
            p.pips.forEach { q0 -> key(q0.id) {
                val d = drag?.takeIf { it.id == q0.id }
                val c = if (d != null) q0.clip.copy(inMs = d.inMs, outMs = d.outMs) else q0.clip
                val start = d?.start ?: q0.startMs
                val on = vm.pipId == q0.id
                val y = pipY(q0.lane)
                Box(Modifier.zIndex(if (d != null) 2f else 0f).offset { IntOffset(x(start), y.roundToPx() + (d?.dy ?: 0f).roundToInt()) }.size(wide(c.durMs), PIP_H).clip(RoundedCornerShape(6.dp)).background(Raised)
                    .semantics { contentDescription = "Video chồng hàng ${q0.lane + 1}" }
                    .clickable { if (on) vm.pick() else vm.pick(pip = q0.id) }
                    .film(vm, c, { x(start) }, { pps }, { width })
                    .border(if (on) 2.5.dp else 1.dp, if (on) Amber else Jade, RoundedCornerShape(6.dp))
                    .then(if (on) Modifier.move(q0.id, { dx, dy ->
                        val b = drag ?: Drag(q0.id, q0.startMs, q0.clip.inMs, q0.clip.outMs)
                        drag = Drag(b.id, (b.start + ms(dx)).coerceAtLeast(0), b.inMs, b.outMs, b.dy + dy)
                    }) {
                        drag?.let { b -> drag = null; val by = (-b.dy / with(dens) { (PIP_H + GAP).toPx() }).roundToInt(); vm.editPip { it.copy(startMs = b.start, lane = (it.lane + by).coerceIn(-1, pipLanes)) } }
                    } else Modifier)) {
                    val tags = listOfNotNull(if (c.speed != 1f) "%.2f×".format(c.speed) else null, if (c.fx.isNotEmpty() || c.grade.look != null || q0.key != null) "fx" else null, if (c.audio && c.volume == 0f) "tắt tiếng" else null)
                    if (tags.isNotEmpty()) Tag(tags.joinToString(" · "), on)
                }
                if (on) for (left in listOf(true, false)) key(left) {
                    Handle(Modifier.zIndex(3f).offset { IntOffset(x(if (left) start else start + c.durMs) - (if (left) 14 else 18).dp.roundToPx(), y.roundToPx() + (d?.dy ?: 0f).roundToInt()) }, PIP_H, if (left) "Kéo đầu video chồng" else "Kéo cuối video chồng", q0.id to left,
                        onDrag = { dx ->
                            val b = drag ?: Drag(q0.id, q0.startMs, q0.clip.inMs, q0.clip.outMs)
                            val sp = q0.clip.speed; val m = (Project.MIN * sp).toLong() + 1
                            drag = if (left) {
                                // Ảnh kéo dài về trước được, video thì chỉ tới đầu file
                                val low = if (q0.clip.image) b.outMs - 60_000 else 0L
                                val v = (b.inMs + (ms(dx) * sp).toLong()).coerceIn(max(low, b.inMs - (b.start * sp).toLong()), b.outMs - m)
                                Drag(b.id, b.start + ((v - b.inMs) / sp).toLong(), v, b.outMs)
                            } else Drag(b.id, b.start, b.inMs, (b.outMs + (ms(dx) * sp).toLong()).coerceIn(b.inMs + m, if (q0.clip.image) b.inMs + 60_000 else q0.clip.srcMs))
                        },
                        onEnd = { drag?.let { b -> drag = null; vm.editPip { v -> v.copy(startMs = b.start, clip = if (v.clip.image) v.clip.copy(inMs = 0, outMs = b.outMs - b.inMs, srcMs = max(v.clip.srcMs, b.outMs - b.inMs)) else v.clip.copy(inMs = b.inMs, outMs = b.outMs)) } } })
                }
            } }

            // --- hàng chính ---
            p.clips.forEachIndexed { i, c ->
                key(c.id) {
                    val start = p.startOf(i)
                    val w = with(dens) { max(2f, c.durMs / 1000f * pps - 2.dp.toPx()).toDp() }
                    val on = vm.clipId == c.id
                    Box(Modifier.offset { IntOffset(x(start), mainY.roundToPx()) }.size(w, CLIP_H).clip(RoundedCornerShape(7.dp)).background(Raised)
                        .semantics { contentDescription = "Clip ${i + 1}" }
                        .clickable { if (on) vm.pick() else vm.pick(clip = c.id) }
                        .film(vm, c, { x(start) }, { pps }, { width })
                        .then(if (on) Modifier.border(2.5.dp, Amber, RoundedCornerShape(7.dp)) else Modifier)) {
                        val tags = listOfNotNull(if (c.speed != 1f) "%.2f×".format(c.speed) else null, if (c.fx.isNotEmpty() || c.grade.look != null) "fx" else null, if (c.audio && c.volume == 0f) "tắt tiếng" else null)
                        if (tags.isNotEmpty()) Tag(tags.joinToString(" · "), on)
                    }
                }
            }
            // Mép kéo của clip đang chọn nằm trên cùng, vùng chạm rộng hơn phần nhìn thấy
            p.clips.indexOfFirst { it.id == vm.clipId }.takeIf { it >= 0 }?.let { i ->
                val c = p.clips[i]
                for (left in listOf(true, false)) key(c.id, left) {
                    val edge = if (left) p.startOf(i) else p.startOf(i) + c.durMs
                    Handle(Modifier.offset { IntOffset(x(edge) - (if (left) 14 else 18).dp.roundToPx(), mainY.roundToPx()) }, CLIP_H, if (left) "Kéo đầu clip" else "Kéo cuối clip", c.id to left,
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
                    Box(Modifier.offset { IntOffset(x(p.startOf(i)) - 20.dp.roundToPx(), mainY.roundToPx() + 8.dp.roundToPx()) }.size(40.dp).semantics { contentDescription = "Chuyển cảnh trước clip ${i + 1}" }.clickable { onJoint(c.id) }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(24.dp).background(if (c.trans != null) Amber else Paper, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Icon(if (c.trans != null) Icons.Outlined.SwapHoriz else Icons.Outlined.Add, null, tint = Ink, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            Box(Modifier.offset { IntOffset(max(x(p.durMs) + 10.dp.roundToPx(), 0), mainY.roundToPx() + 8.dp.roundToPx()) }.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Paper).clickable(onClick = onAdd).semantics { contentDescription = "Thêm clip vào cuối" }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, null, tint = Ink) }

            // --- chữ và nhãn dán ---
            p.overlays.forEach { o -> key(o.id) {
                val on = vm.overlayId == o.id
                val y = textY(rows[o.id] ?: 0)
                Box(Modifier.offset { IntOffset(x(o.startMs), y.roundToPx()) }.size(wide(o.endMs - o.startMs), BAR_H).clip(RoundedCornerShape(6.dp)).background(if (on) Amber else Jade)
                    .clickable { if (on) vm.pick() else vm.pick(overlay = o.id) }
                    .then(if (on) Modifier.pointerInput(o.id) { var acc = 0f; detectHorizontalDragGestures { ch, dx -> ch.consume(); acc += dx; val d = (acc / pps * 1000).toLong(); if (d != 0L) { acc -= d / 1000f * pps; val end = vm.project?.durMs ?: 0; vm.editOverlay("omv") { v -> val s = (v.startMs + d).coerceIn(0, max(0, end - (v.endMs - v.startMs))); v.copy(startMs = s, endMs = s + v.endMs - v.startMs) } } } } else Modifier),
                    contentAlignment = Alignment.CenterStart) { Text(o.spec?.let { it.shape?.label ?: it.text.lineSequence().first() } ?: "Ảnh dán", color = Ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp)) }
                if (on) for (left in listOf(true, false)) key(left) {
                    Handle(Modifier.offset { IntOffset(x(if (left) o.startMs else o.endMs) - (if (left) 14 else 18).dp.roundToPx(), y.roundToPx()) }, BAR_H, if (left) "Kéo đầu chữ" else "Kéo cuối chữ", o.id to left,
                        onDrag = { dx -> val d = (dx / pps * 1000).toLong(); val end = vm.project?.durMs ?: 0; vm.editOverlay("otr") { if (left) it.copy(startMs = (it.startMs + d).coerceIn(0, it.endMs - 200)) else it.copy(endMs = (it.endMs + d).coerceIn(it.startMs + 200, max(it.startMs + 200, end))) } }, onEnd = {})
                }
            } }

            // --- hàng âm thanh ---
            p.sounds.forEach { s0 -> key(s0.id) {
                LaunchedEffect(s0.uri) { vm.askWave(s0.uri) }
                val d = drag?.takeIf { it.id == s0.id }
                val s = if (d != null) s0.copy(startMs = d.start, inMs = d.inMs, outMs = d.outMs) else s0
                val on = vm.soundId == s0.id
                val y = soundY(s0.lane)
                Box(Modifier.zIndex(if (d != null) 2f else 0f).offset { IntOffset(x(s.startMs), y.roundToPx() + (d?.dy ?: 0f).roundToInt()) }.size(wide(s.len(p.durMs)), BAR_H).clip(RoundedCornerShape(6.dp)).background(Tape)
                    .semantics { contentDescription = "Âm thanh hàng ${s0.lane + 1}" }
                    .clickable { if (on) vm.pick() else vm.pick(sound = s0.id) }
                    .drawBehind {
                        val w = vm.waves[s.uri] ?: return@drawBehind
                        if (w.isEmpty()) return@drawBehind
                        val off = x(s.startMs); val gap = 3.dp.toPx(); val once = s.onceMs / 1000f * pps
                        var k = max(0, (-off / gap).toInt())
                        while (k * gap < size.width && off + k * gap < width) {
                            val at = s.inMs + ((k * gap % once) / pps * 1000 * s.speed).toLong()
                            val v = (w.getOrElse((at / Wave.STEP_MS).toInt()) { 0f } * min(1f, .25f + s.volume)).coerceIn(.04f, 1f)
                            drawLine(Color(0x99C9D6FF), Offset(k * gap, size.height / 2 * (1 - v)), Offset(k * gap, size.height / 2 * (1 + v)), 1.5.dp.toPx()); k++
                        }
                    }
                    .then(if (on) Modifier.border(2.dp, Amber, RoundedCornerShape(6.dp)) else Modifier)
                    .then(if (on) Modifier.move(s0.id, { dx, dy ->
                        val b = drag ?: Drag(s0.id, s0.startMs, s0.inMs, s0.outMs)
                        drag = Drag(b.id, (b.start + ms(dx)).coerceAtLeast(0), b.inMs, b.outMs, b.dy + dy)
                    }) {
                        drag?.let { b -> drag = null; val by = (b.dy / with(dens) { (BAR_H + GAP).toPx() }).roundToInt(); vm.editSound { it.copy(startMs = b.start, lane = (it.lane + by).coerceIn(-1, soundLanes)) } }
                    } else Modifier), contentAlignment = Alignment.CenterStart) {
                    Text((if (s.loop) "↻ " else "") + s.name, fontSize = 12.sp, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (on) 18.dp else 6.dp, end = 6.dp).background(Color(0x80131417), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
                }
                if (on) for (left in listOf(true, false)) if (left || !s0.loop) key(left) {
                    Handle(Modifier.zIndex(3f).offset { IntOffset(x(if (left) s.startMs else s.startMs + s.len(p.durMs)) - (if (left) 14 else 18).dp.roundToPx(), y.roundToPx() + (d?.dy ?: 0f).roundToInt()) }, BAR_H, if (left) "Kéo đầu âm thanh" else "Kéo cuối âm thanh", s0.id to left,
                        onDrag = { dx ->
                            val b = drag ?: Drag(s0.id, s0.startMs, s0.inMs, s0.outMs); val m = (Project.MIN * s0.speed).toLong() + 1
                            drag = if (left) { val v = (b.inMs + (ms(dx) * s0.speed).toLong()).coerceIn(max(0, b.inMs - (b.start * s0.speed).toLong()), b.outMs - m); Drag(b.id, b.start + ((v - b.inMs) / s0.speed).toLong(), v, b.outMs) }
                            else Drag(b.id, b.start, b.inMs, (b.outMs + (ms(dx) * s0.speed).toLong()).coerceIn(b.inMs + m, s0.srcMs))
                        },
                        onEnd = { drag?.let { b -> drag = null; vm.editSound { it.copy(startMs = b.start, inMs = b.inMs, outMs = b.outMs) } } })
                }
            } }
            AddRow(if (p.sounds.isEmpty()) "Thêm nhạc hoặc âm thanh" else "Thêm hàng âm thanh", Icons.Outlined.MusicNote, Modifier.offset { IntOffset(x(0), soundY(soundLanes).roundToPx()) }, onSound)
        } }
        Box(Modifier.align(Alignment.TopCenter).width(2.dp).fillMaxHeight().background(Paper))
    }
}

@Composable
private fun AddRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.height(BAR_H).clip(RoundedCornerShape(6.dp)).background(Raised).clickable(onClick = onClick).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Dim, modifier = Modifier.size(16.dp))
        Text(text, fontSize = 12.sp, color = Dim, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun Tag(text: String, on: Boolean) = Text(text, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = if (on) 20.dp else 4.dp, top = 4.dp).background(Color(0xB3131417), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp))

/** Dải ảnh nhỏ của clip, chỉ vẽ phần đang nằm trong màn hình. */
private fun Modifier.film(vm: VideoVM, c: Clip, x: () -> Int, pps: () -> Float, width: () -> Int) = drawBehind {
    val tw = (size.height * (c.w / c.h.toFloat()).coerceIn(.5f, 1.8f))
    val off = x()
    var k = max(0, ((-off) / tw).toInt())
    while (k * tw < size.width && off + k * tw < width()) {
        val ms = min(c.outMs - 1, c.inMs + (k * tw / pps() * 1000 * c.speed).toLong())
        val im = vm.thumbs[vm.thumbKey(c, ms)]
        if (im == null) vm.askThumb(c, ms) else {
            val s = max(tw / im.width, size.height / im.height); val sw = min(im.width, (tw / s).roundToInt()); val sh = min(im.height, (size.height / s).roundToInt())
            clipRect { drawImage(im, IntOffset((im.width - sw) / 2, (im.height - sh) / 2), IntSize(sw, sh), IntOffset((k * tw).roundToInt(), 0), IntSize(ceil(tw).toInt(), size.height.toInt())) }
        }
        k++
    }
}

/** Kéo một đoạn theo cả hai chiều: ngang để đổi thời điểm, dọc để đổi hàng. */
@Composable
private fun Modifier.move(key: Any, onDrag: (Float, Float) -> Unit, onEnd: () -> Unit): Modifier {
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    return pointerInput(key) { detectDragGestures(onDragEnd = { end() }, onDragCancel = { end() }) { c, d -> c.consume(); drag(d.x, d.y) } }
}

@Composable
private fun Handle(modifier: Modifier, h: androidx.compose.ui.unit.Dp, label: String, key: Any, onDrag: (Float) -> Unit, onEnd: () -> Unit) {
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    Box(modifier.size(32.dp, h).semantics { contentDescription = label }.pointerInput(key) { detectHorizontalDragGestures(onDragEnd = { end() }, onDragCancel = { end() }) { c, dx -> c.consume(); drag(dx) } }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(12.dp, h).background(Amber, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) { Box(Modifier.size(2.dp, 12.dp).background(Ink)) }
    }
}
