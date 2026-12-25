package vn.xuong.app.ui

import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.xuong.app.core.SpecDraw
import vn.xuong.app.core.TextSpec
import vn.xuong.app.photo.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Tool { NONE, CROP, ADJUST, LOOK, FX, TEXT, STICKER, BRUSH, CUT, REMOVE, LAYERS, AI, SKIN }
private enum class CutMode(val label: String) { ERASE("Tẩy"), RESTORE("Khôi phục"), WAND("Đũa thần") }

private class Look(val scale: Float, val ox: Float, val oy: Float) {
    fun toDoc(p: Offset) = Offset((p.x - ox) / scale, (p.y - oy) / scale)
    fun toView(x: Float, y: Float) = Offset(x * scale + ox, y * scale + oy)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoScreen(vm: PhotoVM, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tool by remember { mutableStateOf(Tool.NONE) }
    var color by remember { mutableIntStateOf(0xFFE8362B.toInt()) }
    var size by remember { mutableFloatStateOf(24f) }
    var soft by remember { mutableFloatStateOf(.2f) }
    var strength by remember { mutableFloatStateOf(1f) }
    var cut by remember { mutableStateOf(CutMode.ERASE) }
    var tol by remember { mutableFloatStateOf(.12f) }
    var saveAsk by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf(Rect(0f, 0f, 1f, 1f)) }
    var cropBase by remember { mutableStateOf<Doc?>(null) }
    var angle by remember { mutableFloatStateOf(0f) }
    var ratio by remember { mutableStateOf<Float?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) vm.addImage(it) }
    val doc = vm.doc

    fun endCrop() { cropBase = null; vm.draft = null; angle = 0f; ratio = null; tool = Tool.NONE }
    // Ngừng tay vài giây là lưu nháp, để app có bị tắt ngang cũng không mất việc đang làm.
    LaunchedEffect(vm.doc) { delay(4000); vm.autosave() }
    fun exit() { scope.launch { vm.autosave(); vm.close(); onExit() } }
    LaunchedEffect(tool, vm.selected) { if (tool != Tool.TEXT) vm.draw = false }
    BackHandler { when { vm.busy != null -> if (vm.progress != null) vm.cancelWork(); vm.draw -> vm.draw = false; tool == Tool.CROP -> endCrop(); tool != Tool.NONE -> tool = Tool.NONE; else -> exit() } }

    fun focusPix() { if (vm.current == null) vm.selected = doc?.layers?.lastOrNull { it.pix != null && !it.paint }?.id ?: doc?.layers?.lastOrNull()?.id }
    fun open(t: Tool) {
        if (t in setOf(Tool.ADJUST, Tool.LOOK, Tool.FX, Tool.CUT, Tool.REMOVE)) focusPix()
        if (t in setOf(Tool.CUT, Tool.REMOVE) && vm.current?.pix == null) doc?.layers?.lastOrNull { it.pix != null && !it.paint }?.let { vm.selected = it.id }
        if (t in setOf(Tool.ADJUST, Tool.LOOK, Tool.FX, Tool.CUT, Tool.REMOVE) && vm.current == null) { vm.message = "Hãy thêm ảnh hoặc chữ trước"; return }
        if (t == Tool.CROP) { cropBase = doc; crop = Rect(0f, 0f, 1f, 1f); vm.draft = doc }
        if (t == Tool.TEXT && vm.current?.spec?.let { it.shape == null } != true) vm.addSpec(TextSpec("Chữ của bạn"), "Chữ")
        tool = t
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Outlined.ArrowBack, "Quay lại") { if (tool == Tool.CROP) endCrop() else exit() }
                IconBtn(Icons.AutoMirrored.Outlined.Undo, "Hoàn tác", vm.canUndo && tool != Tool.CROP) { vm.undo() }
                IconBtn(Icons.AutoMirrored.Outlined.Redo, "Làm lại", vm.canRedo && tool != Tool.CROP) { vm.redo() }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(48.dp).semantics { contentDescription = "Giữ để xem ảnh gốc" }.pointerInput(Unit) { detectTapGestures(onPress = { vm.compare = true; tryAwaitRelease(); vm.compare = false }) }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Compare, null, tint = Paper) }
                IconBtn(Icons.Outlined.Layers, "Các lớp", tint = if (tool == Tool.LAYERS) Amber else Paper) { tool = if (tool == Tool.LAYERS) Tool.NONE else Tool.LAYERS }
                Button({ saveAsk = true }, enabled = doc != null && tool != Tool.CROP, contentPadding = PaddingValues(horizontal = 18.dp)) { Text("Lưu", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(8.dp))
            }

            Stage(vm, tool, color, size, soft, strength, cut, tol, crop, { crop = it }, ratio, Modifier.weight(1f)) { vm.openPath = false; tool = Tool.TEXT }

            val cur = vm.current
            val ctx = LocalContext.current
            val srcKey = cur?.let { it.pix?.id ?: it.spec.hashCode().toString() } ?: ""
            val src = remember(srcKey) { cur?.pix?.let { tileSource(it.bmp) } ?: cur?.spec?.let { SpecDraw.get(ctx).render(it, 48f) } }
            val sub = cur?.name ?: ""
            when (tool) {
                Tool.NONE -> {
                    if (cur != null && !cur.locked) QuickBar(vm, cur) { vm.openPath = false; tool = Tool.TEXT }
                    LazyRow(Modifier.fillMaxWidth().background(Panel).padding(vertical = 4.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        item { ToolButton(Icons.Outlined.AutoFixHigh, "Tự động", enabled = doc != null) { tool = Tool.AI } }
                        item { ToolButton(Icons.Outlined.Crop, "Cắt xoay", enabled = doc != null) { open(Tool.CROP) } }
                        item { ToolButton(Icons.Outlined.PhotoFilter, "Bộ lọc", enabled = doc != null) { open(Tool.LOOK) } }
                        item { ToolButton(Icons.Outlined.AutoAwesome, "Hiệu ứng", enabled = doc != null) { open(Tool.FX) } }
                        item { ToolButton(Icons.Outlined.Tune, "Chỉnh màu", enabled = doc != null) { open(Tool.ADJUST) } }
                        item { ToolButton(Icons.Outlined.Title, "Chữ", enabled = doc != null) { vm.openPath = false; vm.selected = null; open(Tool.TEXT) } }
                        item { ToolButton(Icons.Outlined.Gesture, "Chữ theo nét", enabled = doc != null) { vm.addSpec(TextSpec("Chữ uốn theo nét bạn vẽ"), "Chữ"); vm.openPath = true; tool = Tool.TEXT; vm.draw = true } }
                        item { ToolButton(Icons.Outlined.EmojiEmotions, "Nhãn dán", enabled = doc != null) { tool = Tool.STICKER } }
                        item { ToolButton(Icons.Outlined.AddPhotoAlternate, "Thêm ảnh", enabled = doc != null) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
                        item { ToolButton(Icons.Outlined.ContentCut, "Tách nền", enabled = doc != null) { open(Tool.CUT) } }
                        item { ToolButton(Icons.Outlined.HideImage, "Xóa vật", enabled = doc != null) { open(Tool.REMOVE) } }
                        item { ToolButton(Icons.Outlined.Brush, "Cọ vẽ", enabled = doc != null) { tool = Tool.BRUSH } }
                    }
                }
                Tool.AI -> PanelBox("Tự động", { tool = Tool.NONE }) { JobList(listOf(
                    Job(Icons.Outlined.AutoFixHigh, "Tự chỉnh", "Cân sáng và màu, sửa lại được trong Chỉnh màu") { tool = Tool.NONE; vm.autoTone() },
                    Job(Icons.Outlined.Face, "Mịn da", "Chỉ làm mịn vùng mặt, giữ mắt, môi và tóc") { focusPix(); tool = Tool.SKIN },
                    Job(Icons.Outlined.ZoomIn, "Làm nét, phóng 2 lần", "Làm rõ ảnh nhỏ hoặc hơi mờ. Ảnh lớn có thể mất vài phút.") { tool = Tool.NONE; vm.sharpen() },
                    Job(Icons.Outlined.ContentCut, "Tách nền", "Giữ người hoặc bất kỳ vật nào, bỏ phần nền") { open(Tool.CUT) },
                    Job(Icons.Outlined.HideImage, "Xóa vật", "Tô lên thứ muốn bỏ, máy vẽ lại phần nền phía sau") { open(Tool.REMOVE) },
                )) }
                Tool.SKIN -> PanelBox("Mịn da", { tool = Tool.NONE }) {
                    var v by remember(cur?.pix?.id) { mutableFloatStateOf(vm.skin) }
                    Slide("Mức mịn", v, reset = 0f, onEnd = { vm.smoothSkin(v) }) { v = it }
                    Chips(listOf("Tắt" to 0f, "Nhẹ" to .35f, "Vừa" to .6f, "Nhiều" to .9f), { it.first }, { it.second == vm.skin }, Modifier.padding(vertical = 8.dp)) { vm.smoothSkin(it.second) }
                }
                Tool.ADJUST -> PanelBox("Chỉnh màu · $sub", { tool = Tool.NONE }, { if (cur?.grade?.adj?.isNotEmpty() == true) TextButton({ vm.editLayer { it.copy(grade = it.grade.copy(adj = emptyMap())) } }) { Text("Đặt lại") } }) { if (cur != null) AdjustPanel(cur.grade) { k, g -> vm.editLayer(k) { it.copy(grade = g) } } }
                Tool.LOOK -> PanelBox("Bộ lọc · $sub", { tool = Tool.NONE }) { if (cur != null) LookPanel(ctx, cur.grade, src, srcKey) { k, g -> vm.editLayer(k) { it.copy(grade = g) } } }
                Tool.FX -> PanelBox("Hiệu ứng · $sub", { tool = Tool.NONE }, { if (cur?.fx?.isNotEmpty() == true) TextButton({ vm.editLayer { it.copy(fx = emptyList()) } }) { Text("Bỏ hết") } }) { if (cur != null) FxPanel(ctx, cur.fx, src, srcKey) { k, f -> vm.editLayer(k) { it.copy(fx = f) } } }
                Tool.TEXT -> { val s = cur?.spec; if (s == null) LaunchedEffect(Unit) { tool = Tool.NONE } else PanelBox(if (s.shape != null) "Hình khối" else "Chữ", { tool = Tool.NONE }) { TextPanel(s, PathKit(vm.draw, doc!!.w / (cur.em * cur.at.scale), cur.em * cur.at.scale / min(doc.w, doc.h), { vm.draw = true }, { v -> val px = v * min(doc.w, doc.h); vm.editLayer("tsize") { l -> val old = l.em * l.at.scale; l.copy(em = px, at = l.at.copy(scale = 1f), spec = l.spec?.copy(path = l.spec.path?.map { it * old / px })) } }), start = if (vm.openPath) "Theo nét" else null) { k, n -> vm.editLayer(k) { it.copy(spec = n, name = if (n.shape == null) n.text.lineSequence().first().take(18).ifEmpty { "Chữ" } else it.name) } } } }
                Tool.STICKER -> PanelBox("Nhãn dán", { tool = Tool.NONE }) { StickerPanel { s, n -> vm.addSpec(s, n) } }
                Tool.BRUSH -> PanelBox("Cọ vẽ", { tool = Tool.NONE }) {
                    Swatches(color) { color = it ?: color }
                    Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }, Modifier.padding(top = 10.dp)) { size = it }
                    Slide("Độ mềm", soft, reset = .2f) { soft = it }
                    Slide("Độ đậm", strength, .05f..1f, 1f) { strength = it }
                }
                Tool.CUT -> PanelBox("Tách nền · $sub", { tool = Tool.NONE }, { if (cur?.mask != null) TextButton({ vm.clearMask() }) { Text("Đặt lại") } }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ vm.cutSubject() }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Tự tách nền", maxLines = 1) }
                        FilledTonalButton({ vm.cutPerson() }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Chỉ giữ người", maxLines = 1) }
                        FilledTonalButton({ vm.portrait() }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Làm mờ nền", maxLines = 1) }
                    }
                    Chips(CutMode.entries, { it.label }, { it == cut }, Modifier.padding(vertical = 8.dp)) { cut = it }
                    if (cut == CutMode.WAND) { Text("Chạm vào vùng màu muốn xóa", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp)); Slide("Độ rộng màu", tol, .02f.. .5f, .12f) { tol = it } }
                    else { Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }) { size = it }; Slide("Độ mềm", soft, reset = .2f) { soft = it } }
                    if (cur?.mask != null) TextButton({ vm.invertMask() }, Modifier.padding(horizontal = 8.dp)) { Text("Đảo ngược vùng đã tách") }
                }
                Tool.REMOVE -> PanelBox("Xóa vật · $sub", { tool = Tool.NONE }) {
                    Text("Tô kín vật muốn xóa, cả bóng của nó, rồi nhấc tay.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                    Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }, Modifier.padding(top = 8.dp)) { size = it }
                }
                Tool.LAYERS -> LayersPanel(vm) { tool = Tool.NONE }
                Tool.CROP -> Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).padding(vertical = 10.dp)) {
                    val b = cropBase
                    fun rebuild(n: Doc?, a: Float) { cropBase = n; angle = a; vm.draft = n?.straighten(a) }
                    fun fitRatio(r: Float?, d: Doc?) { ratio = r; crop = if (r == null || d == null) crop else { val dr = d.w.toFloat() / d.h; if (r > dr) Rect(0f, .5f - dr / r / 2, 1f, .5f + dr / r / 2) else Rect(.5f - r / dr / 2, 0f, .5f + r / dr / 2, 1f) } }
                    Slide("Xoay thẳng", angle, -30f..30f, 0f, { "%.1f°".format(it) }) { rebuild(b, it) }
                    Chips(listOf<Pair<String, Float?>>("Tự do" to null, "1:1" to 1f, "4:5" to .8f, "3:4" to .75f, "9:16" to 9f / 16, "4:3" to 4f / 3, "3:2" to 1.5f, "16:9" to 16f / 9), { it.first }, { it.second == ratio }, Modifier.padding(vertical = 8.dp)) { fitRatio(it.second, b) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ToolButton(Icons.Outlined.Rotate90DegreesCw, "Quay 90°") { rebuild(b?.turn(), angle); crop = Rect(0f, 0f, 1f, 1f); fitRatio(ratio, b?.turn()) }
                        ToolButton(Icons.Outlined.Flip, "Lật ngang") { rebuild(b?.mirror(true), -angle) }
                        ToolButton(Icons.Outlined.SwapVert, "Lật dọc") { rebuild(b?.mirror(false), -angle) }
                        Spacer(Modifier.weight(1f))
                        TextButton({ endCrop() }) { Text("Hủy", color = Dim) }
                        Button({ val d = vm.draft; val r = crop; if (d != null) vm.edit { d.crop(r.left * d.w, r.top * d.h, r.width * d.w, r.height * d.h) }; endCrop() }) { Text("Cắt", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        vm.busy?.let { b -> Busy(b, vm.progress, if (vm.progress != null) ({ vm.cancelWork() }) else null) }
    }

    if (saveAsk) ModalBottomSheet({ saveAsk = false }, containerColor = Panel) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Lưu ảnh vào Thư viện", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Kích thước ${doc?.w} × ${doc?.h}", color = Dim, fontSize = 13.sp)
            Button({ saveAsk = false; vm.export(false) }, Modifier.fillMaxWidth()) { Text("JPG, nhẹ, hợp để đăng mạng") }
            FilledTonalButton({ saveAsk = false; vm.export(true) }, Modifier.fillMaxWidth()) { Text("PNG, giữ nền trong suốt") }
        }
    }
    vm.saved?.let { SavedDialog("Đã lưu ảnh", "Ảnh nằm trong Thư viện, thư mục Pictures/Xuong.", it, vm.savedMime) { vm.saved = null } }
    vm.message?.let { Notice(it) { vm.message = null; if (vm.doc == null && vm.busy == null) onExit() } }
}

@Composable
private fun QuickBar(vm: PhotoVM, l: Layer, editText: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center) {
        if (l.spec != null) TextButton(editText) { Text(if (l.spec.shape != null) "Sửa hình" else "Sửa chữ", color = Amber) }
        IconBtn(Icons.Outlined.ContentCopy, "Nhân đôi") { vm.duplicate(l.id) }
        IconBtn(Icons.Outlined.Flip, "Lật ngang") { vm.editLayer { it.copy(at = it.at.copy(flipX = !it.at.flipX)) } }
        IconBtn(Icons.Outlined.ArrowUpward, "Đưa lên trên") { vm.moveLayer(l.id, true) }
        IconBtn(Icons.Outlined.ArrowDownward, "Đưa xuống dưới") { vm.moveLayer(l.id, false) }
        IconBtn(Icons.Outlined.Delete, "Xóa lớp", tint = Alarm) { vm.deleteLayer(l.id) }
    }
}

@Composable
private fun LayersPanel(vm: PhotoVM, close: () -> Unit) {
    val d = vm.doc ?: return
    val cur = vm.current
    val ctx = LocalContext.current
    PanelBox("Các lớp", close) {
        if (cur != null) {
            Slide("Độ trong của ${cur.name}", cur.opacity, reset = 1f) { v -> vm.editLayer("op") { it.copy(opacity = v) } }
            Chips(Blend.entries, { it.label }, { it == cur.blend }, Modifier.padding(vertical = 6.dp)) { b -> vm.editLayer { it.copy(blend = b) } }
        }
        LazyColumn(Modifier.heightIn(max = 230.dp)) {
            items(d.layers.reversed(), { it.id }) { l ->
                val on = l.id == vm.selected
                Row(Modifier.fillMaxWidth().background(if (on) Raised else Color.Transparent).clickable { vm.selected = l.id }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val t = remember(l.pix?.id, l.spec) { (l.pix?.let { tileSource(it.bmp) } ?: SpecDraw.get(ctx).render(l.spec!!, 40f)).asImageBitmap() }
                    Image(t, null, Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).background(Line))
                    Text(l.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, color = if (on) Amber else Paper)
                    if (on) { IconBtn(Icons.Outlined.ArrowUpward, "Đưa lên trên") { vm.moveLayer(l.id, true) }; IconBtn(Icons.Outlined.ArrowDownward, "Đưa xuống dưới") { vm.moveLayer(l.id, false) }; IconBtn(Icons.Outlined.Delete, "Xóa lớp", tint = Alarm) { vm.deleteLayer(l.id) } }
                    else {
                        IconBtn(if (l.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (l.locked) "Mở khóa" else "Khóa", tint = Dim) { vm.edit { x -> x.update(l.id) { it.copy(locked = !it.locked) } } }
                        IconBtn(if (l.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (l.visible) "Ẩn lớp" else "Hiện lớp", tint = Dim) { vm.edit { x -> x.update(l.id) { it.copy(visible = !it.visible) } } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stage(
    vm: PhotoVM, tool: Tool, color: Int, size: Float, soft: Float, strength: Float, cut: CutMode, tol: Float,
    crop: Rect, setCrop: (Rect) -> Unit, ratio: Float?, modifier: Modifier, editText: () -> Unit,
) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var trail by remember { mutableStateOf(emptyList<Offset>()) }
    val doc = vm.draft ?: vm.doc
    LaunchedEffect(doc?.w, doc?.h, tool == Tool.CROP) { zoom = 1f; pan = Offset.Zero }

    fun look(): Look? {
        val d = vm.draft ?: vm.doc ?: return null
        if (box.width == 0) return null
        val m = if (tool == Tool.CROP) 60f else 24f
        val s = min((box.width - m) / d.w, (box.height - m) / d.h) * zoom
        return Look(s, box.width / 2f - d.w * s / 2 + pan.x, box.height / 2f - d.h * s / 2 + pan.y)
    }

    val brush = when (tool) {
        Tool.BRUSH -> StrokeKind.PAINT
        Tool.REMOVE -> StrokeKind.REMOVE
        Tool.CUT -> when (cut) { CutMode.ERASE -> StrokeKind.ERASE; CutMode.RESTORE -> StrokeKind.RESTORE; else -> null }
        else -> null
    }
    val opts by rememberUpdatedState(listOf(color, size, soft, strength, tol))
    val cropNow by rememberUpdatedState(crop)
    val ratioNow by rememberUpdatedState(ratio)

    Box(modifier.fillMaxWidth().clipToBounds().onSizeChanged { box = it }
        .semantics { contentDescription = "Khung ảnh" }
        .pointerInput(tool, brush, cut) {
            val slop = viewConfiguration.touchSlop
            val grab = 26.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                val v0 = look() ?: return@awaitEachGesture
                val start = down.position
                if (vm.draw) {
                    trail = listOf(start)
                    drag(down.id) { c -> trail = trail + c.historical.map { it.position } + c.position; c.consume() }
                    val pts = trail.map { v0.toDoc(it) }; trail = emptyList()
                    vm.finishDraw(pts.flatMap { listOf(it.x, it.y) })
                    return@awaitEachGesture
                }
                if (tool == Tool.CROP) {
                    val d = vm.draft ?: return@awaitEachGesture
                    val r0 = cropNow
                    val a = v0.toView(r0.left * d.w, r0.top * d.h); val b = v0.toView(r0.right * d.w, r0.bottom * d.h)
                    val l = abs(start.x - a.x) < grab; val r = !l && abs(start.x - b.x) < grab; val t = abs(start.y - a.y) < grab; val bt = !t && abs(start.y - b.y) < grab
                    drag(down.id) { c ->
                        c.consume()
                        val dx = (c.position.x - start.x) / v0.scale / d.w; val dy = (c.position.y - start.y) / v0.scale / d.h
                        setCrop(dragCrop(r0, dx, dy, l, t, r, bt, ratioNow?.let { it * d.h / d.w }))
                    }
                    return@awaitEachGesture
                }
                val kind = brush
                if (kind != null) {
                    val l = vm.strokeTarget(kind) ?: return@awaitEachGesture
                    val n = vm.render.natural(l)
                    val pts = ArrayList<Float>()
                    fun push(p: Offset) { val q = v0.toDoc(p); val (x, y) = l.at.toLayer(q.x, q.y, n.x, n.y); pts += x; pts += y }
                    val o = opts
                    fun show() { vm.live = Stroke(kind, l.id, o[0] as Int, (o[1] as Float).dp.toPx() / v0.scale / l.at.scale, if (kind == StrokeKind.REMOVE) 0f else o[2] as Float, if (kind == StrokeKind.PAINT) o[3] as Float else if (kind == StrokeKind.REMOVE) 1f else 1f, pts.toList()) }
                    push(start); finger = start
                    var two = false
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } >= 2) { if (!two) { two = true; vm.live = null; finger = null }; zoom = (zoom * e.calculateZoom()).coerceIn(.5f, 12f); pan += e.calculatePan(); e.changes.forEach { it.consume() } }
                        else if (!two) e.changes.firstOrNull { it.id == down.id }?.let { c -> if (c.positionChanged()) { c.historical.forEach { h -> push(h.position) }; push(c.position); show(); c.consume(); finger = c.position } }
                        if (e.changes.none { it.pressed }) break
                    }
                    finger = null
                    if (!two) { if (vm.live == null) show(); vm.commitStroke() }
                    return@awaitEachGesture
                }

                val sel = vm.current?.takeIf { !it.locked && it.visible && tool != Tool.CUT }
                val corner = sel?.let { val n = vm.render.natural(it); val (x, y) = it.at.toDoc(n.x, n.y, n.x, n.y); v0.toView(x, y) }
                val onHandle = corner != null && (corner - start).getDistance() < grab
                var moved = false
                val at0 = sel?.at
                while (true) {
                    val e = awaitPointerEvent()
                    val many = e.changes.count { it.pressed } >= 2
                    val c = e.changes.first()
                    if (!moved && (many || (c.position - start).getDistance() > slop)) moved = true
                    if (moved && e.changes.any { it.positionChanged() }) {
                        if (sel == null) { if (many) zoom = (zoom * e.calculateZoom()).coerceIn(.5f, 12f); if (many || zoom > 1f) pan += e.calculatePan() }
                        else if (onHandle && !many) {
                            val o = v0.toView(at0!!.cx, at0.cy); val p = c.position - o; val q = corner!! - o
                            val k = hypot(p.x, p.y) / max(1f, hypot(q.x, q.y)); val a = (atan2(p.y, p.x) - atan2(q.y, q.x)) * 180 / PI.toFloat()
                            vm.editLayer("move") { it.copy(at = it.at.copy(scale = (at0.scale * k).coerceIn(.01f, 60f), rot = snap(at0.rot + a))) }
                        } else {
                            val pn = e.calculatePan() / v0.scale; val z = if (many) e.calculateZoom() else 1f; val rt = if (many) e.calculateRotation() else 0f
                            vm.editLayer("move") { it.copy(at = it.at.copy(cx = it.at.cx + pn.x, cy = it.at.cy + pn.y, scale = (it.at.scale * z).coerceIn(.01f, 60f), rot = Doc.norm(it.at.rot + rt))) }
                        }
                        e.changes.forEach { it.consume() }
                    }
                    if (e.changes.none { it.pressed }) break
                }
                if (!moved) {
                    val p = v0.toDoc(start)
                    if (tool == Tool.CUT && cut == CutMode.WAND) vm.wand(p.x, p.y, opts[4] as Float)
                    else {
                        val h = vm.hit(p.x, p.y)
                        if (h != null && h.id == vm.selected && h.spec != null && tool == Tool.NONE) editText() else vm.selected = h?.id
                    }
                }
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            val v = look() ?: return@Canvas
            val d = doc ?: return@Canvas
            val img = vm.preview ?: return@Canvas
            val o = Offset(v.ox, v.oy); val sz = Size(d.w * v.scale, d.h * v.scale)
            if (d.bg ushr 24 < 255) {
                drawRect(Color(0xFF44474E), o, sz)
                val q = 9.dp.toPx()
                var y = max(0f, o.y); 
                while (y < min(this.size.height, o.y + sz.height)) {
                    var x = max(0f, o.x) + if (((y - max(0f, o.y)) / q).roundToInt() % 2 == 0) 0f else q
                    while (x < min(this.size.width, o.x + sz.width)) { drawRect(Color(0xFF5A5E66), Offset(x, y), Size(min(q, o.x + sz.width - x), min(q, o.y + sz.height - y))); x += q * 2 }
                    y += q
                }
            }
            drawImage(img, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()), dstSize = IntSize(max(1, sz.width.roundToInt()), max(1, sz.height.roundToInt())), filterQuality = FilterQuality.Medium)
            if (vm.draw) {
                drawRect(Amber, o, sz, style = Outline(2.dp.toPx()))
                if (trail.size > 1) drawPath(Path().apply { moveTo(trail[0].x, trail[0].y); trail.drop(1).forEach { lineTo(it.x, it.y) } }, Amber, style = Outline(4.dp.toPx()))
            } else if (tool == Tool.CROP) {
                val a = v.toView(crop.left * d.w, crop.top * d.h); val b = v.toView(crop.right * d.w, crop.bottom * d.h)
                val shade = Color(0xB3131417)
                drawRect(shade, Offset.Zero, Size(this.size.width, a.y)); drawRect(shade, Offset(0f, b.y), Size(this.size.width, this.size.height - b.y))
                drawRect(shade, Offset(0f, a.y), Size(a.x, b.y - a.y)); drawRect(shade, Offset(b.x, a.y), Size(this.size.width - b.x, b.y - a.y))
                for (i in 1..2) { val x = a.x + (b.x - a.x) * i / 3; val y = a.y + (b.y - a.y) * i / 3; drawLine(Color(0x80FFFFFF), Offset(x, a.y), Offset(x, b.y)); drawLine(Color(0x80FFFFFF), Offset(a.x, y), Offset(b.x, y)) }
                drawRect(Paper, a, Size(b.x - a.x, b.y - a.y), style = Outline(1.5.dp.toPx()))
                val g = 20.dp.toPx(); val th = 4.dp.toPx()
                for ((p, sx, sy) in listOf(Triple(a, 1, 1), Triple(Offset(b.x, a.y), -1, 1), Triple(Offset(a.x, b.y), 1, -1), Triple(b, -1, -1))) { drawLine(Amber, p, p + Offset(g * sx, 0f), th); drawLine(Amber, p, p + Offset(0f, g * sy), th) }
            } else if (tool != Tool.BRUSH && tool != Tool.REMOVE && !vm.compare) {
                val l = vm.current
                if (l != null && !l.locked && l.visible) {
                    val n = vm.render.natural(l)
                    fun pt(x: Float, y: Float) = l.at.toDoc(x, y, n.x, n.y).let { v.toView(it.first, it.second) }
                    val c = listOf(pt(0f, 0f), pt(n.x, 0f), pt(n.x, n.y), pt(0f, n.y))
                    drawPath(Path().apply { moveTo(c[0].x, c[0].y); c.drop(1).forEach { lineTo(it.x, it.y) }; close() }, Amber, style = Outline(1.5.dp.toPx()))
                    if (tool != Tool.CUT) { drawCircle(Ink, 11.dp.toPx(), c[2]); drawCircle(Amber, 9.dp.toPx(), c[2]) }
                }
            }
            finger?.let { drawCircle(Color.White, size.dp.toPx() / 2, it, style = Outline(1.5.dp.toPx())) }
        }
    }
}

private fun snap(a: Float): Float { val n = Doc.norm(a); for (k in intArrayOf(-180, -90, 0, 90, 180)) if (abs(n - k) < 3f) return Doc.norm(k.toFloat()); return n }

/** [k] là tỉ lệ rộng/cao tính trong hệ 0..1 của khung. */
internal fun dragCrop(r: Rect, dx: Float, dy: Float, l: Boolean, t: Boolean, rt: Boolean, b: Boolean, k: Float?): Rect {
    val m = .04f
    if (!l && !t && !rt && !b) { val x = dx.coerceIn(-r.left, 1 - r.right); val y = dy.coerceIn(-r.top, 1 - r.bottom); return r.translate(Offset(x, y)) }
    var x0 = r.left; var y0 = r.top; var x1 = r.right; var y1 = r.bottom
    if (l) x0 = (x0 + dx).coerceIn(0f, x1 - m); if (rt) x1 = (x1 + dx).coerceIn(x0 + m, 1f)
    if (t) y0 = (y0 + dy).coerceIn(0f, y1 - m); if (b) y1 = (y1 + dy).coerceIn(y0 + m, 1f)
    if (k == null) return Rect(x0, y0, x1, y1)
    var w = if (l || rt) x1 - x0 else (y1 - y0) * k
    val maxW = if (l) x1 else 1 - x0
    val maxH = if (t) y1 else 1 - y0
    w = min(w, min(maxW, maxH * k)); val h = w / k
    if (l) x0 = x1 - w else x1 = x0 + w
    if (t) y0 = y1 - h else y1 = y0 + h
    return Rect(x0, y0, x1, y1)
}
