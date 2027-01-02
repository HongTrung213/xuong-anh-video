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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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

private enum class Tool { NONE, CROP, ADJUST, LOOK, FX, TEXT, STICKER, BRUSH, CUT, REMOVE, LAYERS, AI, FACE, FILM, LENS, FRAME, EXPOSE, REGION }
private enum class SpotTab(val label: String) { AREA("Vùng"), COLOR("Chỉnh màu"), LOOK("Bộ lọc"), FILM("Màu phim") }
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
    var group by rememberSaveable { mutableStateOf("Chỉnh") }
    var saveAsk by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf(Rect(0f, 0f, 1f, 1f)) }
    var cropBase by remember { mutableStateOf<Doc?>(null) }
    var angle by remember { mutableFloatStateOf(0f) }
    var ratio by remember { mutableStateOf<Float?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) vm.addImage(it) }
    val doc = vm.doc
    val pickMore = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoVM.MAX_EXPOSE - 1)) { if (it.isNotEmpty()) { vm.expose(it); tool = Tool.EXPOSE } }
    fun moreExposures() { if (doc?.layers?.any { it.photo } != true) vm.message = "Hãy thêm một ảnh trước, rồi chồng ảnh khác lên" else if (vm.exposeLeft < 1) vm.message = "Đã đủ ${PhotoVM.MAX_EXPOSE} lớp. Bỏ bớt một lớp phơi rồi thêm lại." else pickMore.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    var spotTab by remember { mutableStateOf(SpotTab.AREA) }

    fun endCrop() { cropBase = null; vm.draft = null; angle = 0f; ratio = null; tool = Tool.NONE }
    // Ngừng tay vài giây là lưu nháp, để app có bị tắt ngang cũng không mất việc đang làm.
    LaunchedEffect(vm.doc) { delay(4000); vm.autosave() }
    fun exit() { scope.launch { vm.autosave(); vm.close(); onExit() } }
    LaunchedEffect(tool, vm.selected) { if (tool != Tool.TEXT) vm.draw = false }
    // Rời bảng vùng thì chọn lại ảnh gốc, để các công cụ khác không chỉ tác động lên một vùng
    DisposableEffect(tool) { val was = tool; onDispose { if (was == Tool.EXPOSE) vm.leaveExposures() } }
    LaunchedEffect(tool) { if (tool == Tool.NONE && vm.current?.region != null) vm.selectPhoto() }
    BackHandler { when { vm.busy != null -> if (vm.progress != null) vm.cancelWork(); vm.draw -> vm.draw = false; tool == Tool.CROP -> endCrop(); tool != Tool.NONE -> tool = Tool.NONE; else -> exit() } }

    fun focusPix() { if (vm.current == null) vm.selected = doc?.layers?.lastOrNull { it.photo }?.id ?: doc?.layers?.lastOrNull()?.id }
    fun open(t: Tool) {
        val color = t in setOf(Tool.ADJUST, Tool.LOOK, Tool.FILM, Tool.FX, Tool.LENS); val pixel = t in setOf(Tool.CUT, Tool.REMOVE, Tool.FACE, Tool.REGION)
        if (color) { if (vm.current?.frame != null) vm.selectPhoto() else focusPix() }
        if (pixel && vm.selectPhoto() == null) { vm.message = "Hãy thêm một ảnh trước"; return }
        if (color && vm.current == null) { vm.message = "Hãy thêm ảnh hoặc chữ trước"; return }
        if (t == Tool.REGION) spotTab = SpotTab.AREA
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
                IconBtn(Icons.Outlined.Layers, "Các lớp", tint = if (tool == Tool.LAYERS) Blush else Paper) { tool = if (tool == Tool.LAYERS) Tool.NONE else Tool.LAYERS }
                Button({ saveAsk = true }, enabled = doc != null && tool != Tool.CROP, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Lưu", maxLines = 1, softWrap = false) }
                Spacer(Modifier.width(8.dp))
            }

            Stage(vm, tool, color, size, soft, strength, cut, tol, crop, { crop = it }, ratio, spotTab == SpotTab.AREA, Modifier.weight(1f)) { vm.openPath = false; tool = Tool.TEXT }

            val cur = vm.current
            val ctx = LocalContext.current
            val srcKey = cur?.let { it.pix?.id ?: it.spec.hashCode().toString() } ?: ""
            val src = remember(srcKey) { cur?.pix?.let { tileSource(it.bmp) } ?: cur?.spec?.let { SpecDraw.get(ctx).render(it, 48f) } }
            val sub = cur?.name ?: ""
            when (tool) {
                Tool.NONE -> {
                    if (cur != null && !cur.locked) QuickBar(vm, cur) { vm.openPath = false; tool = Tool.TEXT }
                    Dock(listOf(
                        Group("Tự động") { if (doc != null) tool = Tool.AI },
                        Group("Chỉnh", listOf(Act(Icons.Outlined.Crop, "Cắt xoay") { open(Tool.CROP) }, Act(Icons.Outlined.PhotoFilter, "Bộ lọc") { open(Tool.LOOK) }, Act(Icons.Outlined.Tune, "Chỉnh màu") { open(Tool.ADJUST) }, Act(Icons.Outlined.FilterCenterFocus, "Chỉnh vùng") { open(Tool.REGION) }, Act(Icons.Outlined.AutoAwesome, "Hiệu ứng") { open(Tool.FX) })),
                        Group("Phim", listOf(Act(Icons.Outlined.CameraRoll, "Màu phim") { open(Tool.FILM) }, Act(Icons.Outlined.Camera, "Ống kính") { open(Tool.LENS) }, Act(Icons.Outlined.FilterFrames, "Khung ảnh") { tool = Tool.FRAME }, Act(Icons.Outlined.Exposure, "Chồng phơi") { if (vm.exposures.isEmpty()) moreExposures() else { vm.selected = vm.exposures.last().id; tool = Tool.EXPOSE } })),
                        Group("Thêm", listOf(
                            Act(Icons.Outlined.Title, "Chữ") { vm.openPath = false; vm.selected = null; open(Tool.TEXT) },
                            Act(Icons.Outlined.Gesture, "Chữ theo nét") { vm.addSpec(TextSpec("Chữ uốn theo nét bạn vẽ"), "Chữ"); vm.openPath = true; tool = Tool.TEXT; vm.draw = true },
                            Act(Icons.Outlined.EmojiEmotions, "Nhãn dán") { tool = Tool.STICKER },
                            Act(Icons.Outlined.AddPhotoAlternate, "Thêm ảnh") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            Act(Icons.Outlined.Brush, "Cọ vẽ") { tool = Tool.BRUSH })),
                        Group("Người và vật", listOf(Act(Icons.Outlined.ContentCut, "Tách nền") { open(Tool.CUT) }, Act(Icons.Outlined.HideImage, "Xóa vật") { open(Tool.REMOVE) }, Act(Icons.Outlined.Face, "Chỉnh mặt") { open(Tool.FACE) })),
                    ), group, doc != null) { group = it }
                }
                Tool.AI -> PanelBox("Tự động", { tool = Tool.NONE }) { JobList(listOf(
                    Job(Icons.Outlined.AutoFixHigh, "Tự chỉnh", "Cân sáng và màu, sửa lại được trong Chỉnh màu") { tool = Tool.NONE; vm.autoTone() },
                    Job(Icons.Outlined.Face, "Chỉnh mặt", "Mịn da, sáng da, mờ quầng mắt, gọn mặt, mắt to") { open(Tool.FACE) },
                    Job(Icons.Outlined.ZoomIn, "Làm nét, phóng 2 lần", "Làm rõ ảnh nhỏ hoặc hơi mờ. Ảnh lớn có thể mất vài phút.") { tool = Tool.NONE; vm.sharpen() },
                    Job(Icons.Outlined.ContentCut, "Tách nền", "Giữ người hoặc bất kỳ vật nào, bỏ phần nền") { open(Tool.CUT) },
                    Job(Icons.Outlined.HideImage, "Xóa vật", "Tô lên thứ muốn bỏ, máy vẽ lại phần nền phía sau") { open(Tool.REMOVE) },
                )) }
                Tool.FACE -> PanelBox("Chỉnh mặt", { tool = Tool.NONE }, { if (vm.touch != PhotoVM.NO_TOUCH) TextButton({ vm.touchUp(PhotoVM.NO_TOUCH) }) { Text("Đặt lại") } }) { FacePanel(vm, cur) }
                Tool.FRAME -> FramePanel(vm) { tool = Tool.NONE }
                Tool.EXPOSE -> PanelBox("Chồng phơi", { tool = Tool.NONE }, { if (cur != null && vm.exposures.any { it.id == cur.id }) TextButton({ vm.deleteLayer(cur.id); vm.exposures.lastOrNull()?.let { vm.selected = it.id } }) { Text("Bỏ lớp này", color = Alarm) } }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val on = vm.exposures.find { it.id == cur?.id }
                        if (on != null) {
                            Slide("Độ đậm của ${on.name}", on.opacity, reset = .75f) { v -> vm.editLayer("op") { it.copy(opacity = v) } }
                            Chips(listOf(Blend.SCREEN, Blend.LIGHTEN, Blend.OVERLAY, Blend.SOFT, Blend.MULTIPLY, Blend.ADD, Blend.NORMAL), { it.label }, { it == on.blend }) { b -> vm.editLayer { it.copy(blend = b) } }
                            Hint("Kéo trên ảnh để dời lớp đang chọn, chụm hai ngón để phóng và xoay.")
                        } else Hint("Chọn một lớp phơi để chỉnh, hoặc chồng thêm ảnh. Tối đa ${PhotoVM.MAX_EXPOSE} lớp kể cả ảnh gốc.")
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { vm.exposures.forEach { l -> Chip(l.name, l.id == cur?.id) { vm.selected = l.id } }; if (vm.exposeLeft > 0) Chip("Thêm ảnh", false) { moreExposures() } }
                    }
                }
                Tool.REGION -> RegionPanel(vm, cur, src, srcKey, spotTab, { spotTab = it }, cut, { cut = it }, size, { size = it }, soft, { soft = it }) { tool = Tool.NONE }
                Tool.ADJUST -> PanelBox("Chỉnh màu · $sub", { tool = Tool.NONE }, { if (cur?.grade?.adj?.isNotEmpty() == true) TextButton({ vm.editLayer { it.copy(grade = it.grade.copy(adj = emptyMap())) } }) { Text("Đặt lại") } }) { if (cur != null) AdjustPanel(cur.grade) { k, g -> vm.editLayer(k) { it.copy(grade = g) } } }
                Tool.LOOK, Tool.FILM -> PanelBox(if (tool == Tool.FILM) "Màu phim · $sub" else "Bộ lọc · $sub", { tool = Tool.NONE }) { if (cur != null) LookPanel(ctx, cur.grade, src, srcKey, tool == Tool.FILM) { k, g -> vm.editLayer(k) { it.copy(grade = g) } } }
                Tool.FX, Tool.LENS -> PanelBox(if (tool == Tool.LENS) "Ống kính · $sub" else "Hiệu ứng · $sub", { tool = Tool.NONE }, { if (cur?.fx?.isNotEmpty() == true) TextButton({ vm.editLayer { it.copy(fx = emptyList()) } }) { Text("Bỏ hết") } }) { if (cur != null) FxPanel(ctx, cur.fx, src, srcKey, LENS.takeIf { tool == Tool.LENS }) { k, f -> vm.editLayer(k) { it.copy(fx = f) } } }
                Tool.TEXT -> { val s = cur?.spec; if (s == null) LaunchedEffect(Unit) { tool = Tool.NONE } else PanelBox(if (s.shape != null) "Hình khối" else "Chữ", { tool = Tool.NONE }) { TextPanel(s, PathKit(vm.draw, doc!!.w / (cur.em * cur.at.scale), cur.em * cur.at.scale / min(doc.w, doc.h), { vm.draw = true }, { v -> val px = v * min(doc.w, doc.h); vm.editLayer("tsize") { l -> val old = l.em * l.at.scale; l.copy(em = px, at = l.at.copy(scale = 1f), spec = l.spec?.copy(path = l.spec.path?.map { it * old / px })) } }), start = if (vm.openPath) "Theo nét" else null) { k, n -> vm.editLayer(k) { it.copy(spec = n, name = if (n.shape == null) n.text.lineSequence().first().take(18).ifEmpty { "Chữ" } else it.name) } } } }
                Tool.STICKER -> PanelBox("Nhãn dán", { tool = Tool.NONE }) { StickerPanel { s, n -> vm.addSpec(s, n) } }
                Tool.BRUSH -> PanelBox("Cọ vẽ", { tool = Tool.NONE }) {
                    Swatches(color) { color = it ?: color }
                    Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }, Modifier.padding(top = 10.dp)) { size = it }
                    Slide("Độ mềm", soft, reset = .2f) { soft = it }
                    Slide("Độ đậm", strength, .05f..1f, 1f) { strength = it }
                }
                Tool.CUT -> PanelBox("Tách nền · $sub", { tool = Tool.NONE }, { if (cur?.mask != null) TextButton({ vm.clearMask() }) { Text("Đặt lại") } }) {
                    MainButton("Tự tách nền") { vm.cutSubject() }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ vm.cutPerson() }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Chỉ giữ người", maxLines = 1) }
                        FilledTonalButton({ vm.portrait() }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Làm mờ nền", maxLines = 1) }
                    }
                    Label("Sửa tay bằng cọ")
                    Chips(CutMode.entries, { it.label }, { it == cut }, Modifier.padding(vertical = 8.dp)) { cut = it }
                    if (cut == CutMode.WAND) { Hint("Chạm vào vùng màu muốn xóa"); Slide("Độ rộng màu", tol, .02f.. .5f, .12f) { tol = it } }
                    else { Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }) { size = it }; Slide("Độ mềm", soft, reset = .2f) { soft = it } }
                    if (cur?.mask != null) TextButton({ vm.invertMask() }, Modifier.padding(horizontal = 8.dp)) { Text("Đảo ngược vùng đã tách") }
                }
                Tool.REMOVE -> PanelBox("Xóa vật · $sub", { tool = Tool.NONE }) {
                    Hint("Tô kín vật muốn xóa, cả bóng của nó, rồi nhấc tay.")
                    Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }, Modifier.padding(top = 8.dp)) { size = it }
                }
                Tool.LAYERS -> LayersPanel(vm) { tool = Tool.NONE }
                Tool.CROP -> Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).padding(vertical = 10.dp)) {
                    val b = cropBase
                    fun rebuild(n: Doc?, a: Float) { cropBase = n; angle = a; vm.draft = n?.straighten(a) }
                    fun fitRatio(r: Float?, d: Doc?) { ratio = r; crop = if (r == null || d == null) crop else { val dr = d.w.toFloat() / d.h; if (r > dr) Rect(0f, .5f - dr / r / 2, 1f, .5f + dr / r / 2) else Rect(.5f - r / dr / 2, 0f, .5f + r / dr / 2, 1f) } }
                    Slide("Xoay thẳng", angle, -30f..30f, 0f, { "%.1f°".format(it) }) { rebuild(b, it) }
                    Chips(listOf<Pair<String, Float?>>("Tự do" to null, "1:1" to 1f, "4:5" to .8f, "3:4" to .75f, "9:16" to 9f / 16, "4:3" to 4f / 3, "3:2" to 1.5f, "16:9" to 16f / 9), { it.first }, { it.second == ratio }, Modifier.padding(vertical = 8.dp)) { fitRatio(it.second, b) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ToolButton(Icons.Outlined.Rotate90DegreesCw, "Quay 90°", Modifier.width(68.dp)) { rebuild(b?.turn(), angle); crop = Rect(0f, 0f, 1f, 1f); fitRatio(ratio, b?.turn()) }
                        ToolButton(Icons.Outlined.Flip, "Lật ngang", Modifier.width(68.dp)) { rebuild(b?.mirror(true), -angle) }
                        ToolButton(Icons.Outlined.SwapVert, "Lật dọc", Modifier.width(68.dp)) { rebuild(b?.mirror(false), -angle) }
                        Spacer(Modifier.weight(1f))
                        TextButton({ endCrop() }) { Text("Hủy", color = Dim) }
                        Button({ val d = vm.draft; val r = crop; if (d != null) vm.edit { d.crop(r.left * d.w, r.top * d.h, r.width * d.w, r.height * d.h) }; endCrop() }) { Text("Cắt") }
                    }
                }
            }
        }
        vm.busy?.let { b -> Busy(b, vm.progress, if (vm.progress != null) ({ vm.cancelWork() }) else null) }
    }

    if (saveAsk) ModalBottomSheet({ saveAsk = false }, containerColor = Panel) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle("Lưu ảnh vào Thư viện", "Kích thước ${doc?.w} × ${doc?.h}. JPG nhẹ, hợp để đăng mạng. PNG giữ được nền trong suốt.")
            MainButton("Lưu JPG", Modifier.padding(top = 4.dp)) { saveAsk = false; vm.export(false) }
            FilledTonalButton({ saveAsk = false; vm.export(true) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Lưu PNG", style = Txt.titleMedium) }
        }
    }
    vm.saved?.let { SavedDialog("Đã lưu ảnh", "Ảnh nằm trong Thư viện, thư mục Pictures/Xuong.", it, vm.savedMime) { vm.saved = null } }
    vm.message?.let { Notice(it) { vm.message = null; if (vm.doc == null && vm.busy == null) onExit() } }
}

@Composable
private fun QuickBar(vm: PhotoVM, l: Layer, editText: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) { Row(Modifier.background(Panel, RoundedCornerShape(24.dp)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (l.spec != null) TextButton(editText) { Text(if (l.spec.shape != null) "Sửa hình" else "Sửa chữ") }
        IconBtn(Icons.Outlined.ContentCopy, "Nhân đôi") { vm.duplicate(l.id) }
        IconBtn(Icons.Outlined.Flip, "Lật ngang") { vm.editLayer { it.copy(at = it.at.copy(flipX = !it.at.flipX)) } }
        IconBtn(Icons.Outlined.ArrowUpward, "Đưa lên trên") { vm.moveLayer(l.id, true) }
        IconBtn(Icons.Outlined.ArrowDownward, "Đưa xuống dưới") { vm.moveLayer(l.id, false) }
        IconBtn(Icons.Outlined.Delete, "Xóa lớp", tint = Alarm) { vm.deleteLayer(l.id) }
    } }
}

@Composable
private fun FacePanel(vm: PhotoVM, cur: Layer?) {
    var at by rememberSaveable { mutableStateOf(Touch.SMOOTH) }
    var t by remember(cur?.pix?.id) { mutableStateOf(vm.touch) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Slide(at.label, t[at.ordinal], reset = 0f, onEnd = { vm.touchUp(t) }) { v -> t = t.toMutableList().apply { set(at.ordinal, v) } }
        Hint(at.note + ". Ảnh đổi khi bạn nhấc tay.")
        Chips(Touch.entries, { if (t[it.ordinal] > 0) it.label + " •" else it.label }, { it == at }) { at = it }
    }
}

@Composable
private fun FramePanel(vm: PhotoVM, close: () -> Unit) {
    val d = vm.doc ?: return
    val now = Frames.current(d)?.frame
    val pic = d.layers.lastOrNull { it.photo && it.blend == Blend.NORMAL }?.pix
    val thumbs by produceState(emptyList<androidx.compose.ui.graphics.ImageBitmap>(), pic?.id) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { val s = pic?.let { tileSource(it.bmp) }; Frames.all.map { Frames.preview(it, s).asImageBitmap() } } }
    PanelBox("Khung ảnh", close, { if (now != null) TextButton({ vm.frame(null) }) { Text("Bỏ khung") } }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Hint(if (now == null) "Ảnh được cắt vừa ô khung. Bỏ khung thì ảnh trở lại như cũ." else "Kéo ảnh để chọn phần hiện trong khung.")
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(Frames.all.size) { i -> val f = Frames.all[i]; FrameTile(f.name, thumbs.getOrNull(i), f.name == now?.name) { if (f.name != now?.name) vm.frame(f) } }
            }
        }
    }
}

@Composable
private fun RegionPanel(vm: PhotoVM, cur: Layer?, src: android.graphics.Bitmap?, srcKey: String, tab: SpotTab, setTab: (SpotTab) -> Unit, cut: CutMode, setCut: (CutMode) -> Unit, size: Float, setSize: (Float) -> Unit, soft: Float, setSoft: (Float) -> Unit, close: () -> Unit) {
    val r = cur?.region
    val ctx = LocalContext.current
    PanelBox(if (r != null) cur.name else "Chỉnh riêng một vùng", close, { if (r != null) TextButton({ val id = cur.id; vm.selectPhoto(); vm.deleteLayer(id) }) { Text("Xóa vùng", color = Alarm) } }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val spots = vm.spotsOf(cur)
            if (r == null) {
                Hint(if (spots.isEmpty()) "Chọn kiểu vùng, đặt lên ảnh rồi chỉnh màu riêng cho phần đó." else "Thêm vùng mới, hoặc chọn một vùng đã có để sửa.")
                Chips(Region.Kind.entries, { it.label }, { false }) { k -> if (k == Region.Kind.HAND) setCut(CutMode.RESTORE); setTab(if (k.movable || k == Region.Kind.HAND) SpotTab.AREA else SpotTab.COLOR); vm.addSpot(k) }
                if (spots.isNotEmpty()) Chips(spots, { it.name }, { false }) { vm.selected = it.id }
            } else {
                when (tab) {
                    SpotTab.AREA -> when (r.kind) {
                        Region.Kind.ROUND, Region.Kind.BAND -> {
                            Slide(if (r.kind == Region.Kind.ROUND) "Cỡ vùng" else "Độ dài chuyển", r.size, .03f..1.5f, .35f) { v -> vm.setRegion { it.copy(size = v) } }
                            if (r.kind == Region.Kind.ROUND) Slide("Mềm mép", r.soft, reset = .6f) { v -> vm.setRegion { it.copy(soft = v) } }
                            else Slide("Góc", r.turn, -180f..180f, 0f, { "${it.roundToInt()}°" }) { v -> vm.setRegion { it.copy(turn = v) } }
                            Hint("Phần màu hồng sẽ được chỉnh. Kéo trên ảnh để dời, chụm hai ngón để đổi cỡ.")
                        }
                        Region.Kind.HAND -> {
                            Chips(listOf(CutMode.RESTORE, CutMode.ERASE), { if (it == CutMode.ERASE) "Tẩy bớt" else "Tô vùng" }, { it == if (cut == CutMode.ERASE) cut else CutMode.RESTORE }) { setCut(it) }
                            Slide("Cỡ cọ", size, 2f..90f, 24f, { "${it.roundToInt()}" }, onChange = setSize); Slide("Độ mềm", soft, reset = .2f, onChange = setSoft)
                        }
                        else -> Hint("Phần màu hồng sẽ được chỉnh.")
                    }
                    SpotTab.COLOR -> AdjustPanel(cur.grade) { k, g -> vm.editLayer(k) { it.copy(grade = g) } }
                    else -> LookPanel(ctx, cur.grade, src, srcKey, tab == SpotTab.FILM) { k, g -> vm.editLayer(k) { it.copy(grade = g) } }
                }
                HorizontalDivider(color = Line)
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(SpotTab.entries) { x -> Chip(x.label, x == tab) { setTab(x) } }
                    item { Chip("Đảo vùng", false) { vm.flipRegion() } }
                    item { Chip("Vùng khác", false) { vm.selectPhoto() } }
                }
            }
        }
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
                    Text(l.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = Txt.bodyMedium, color = if (on) Blush else Paper)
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
    crop: Rect, setCrop: (Rect) -> Unit, ratio: Float?, showArea: Boolean, modifier: Modifier, editText: () -> Unit,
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
        Tool.REGION -> if (vm.current?.region?.kind == Region.Kind.HAND && showArea) when (cut) { CutMode.ERASE -> StrokeKind.ERASE; else -> StrokeKind.RESTORE } else null
        else -> null
    }
    val opts by rememberUpdatedState(listOf(color, size, soft, strength, tol))
    val cropNow by rememberUpdatedState(crop)
    val ratioNow by rememberUpdatedState(ratio)

    Box(modifier.fillMaxWidth().clipToBounds().onSizeChanged { box = it }
        .semantics { contentDescription = "Ảnh đang sửa" }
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

                val spot = vm.current?.takeIf { tool == Tool.REGION && it.region?.kind?.movable == true }
                if (spot != null || tool == Tool.FRAME && zoom <= 1f) {
                    var go = false
                    while (true) {
                        val e = awaitPointerEvent(); val many = e.changes.count { it.pressed } >= 2
                        if (!go && (many || (e.changes.first().position - start).getDistance() > slop)) go = true
                        if (go && e.changes.any { it.positionChanged() }) {
                            val p = e.calculatePan() / v0.scale
                            if (spot == null) vm.edit("frame") { Frames.shift(it, p.x, p.y) }
                            else {
                                val n = vm.render.natural(spot); val (ax, ay) = spot.at.toLayer(0f, 0f, n.x, n.y); val (bx, by) = spot.at.toLayer(p.x, p.y, n.x, n.y)
                                val z = if (many) e.calculateZoom() else 1f; val t = if (many) e.calculateRotation() else 0f
                                vm.setRegion { it.copy(x = (it.x + (bx - ax) / n.x).coerceIn(-.2f, 1.2f), y = (it.y + (by - ay) / n.y).coerceIn(-.2f, 1.2f), size = (it.size * z).coerceIn(.03f, 1.5f), turn = if (it.kind == Region.Kind.BAND) Doc.norm(it.turn + if (spot.at.flipX != spot.at.flipY) -t else t) else it.turn) }
                            }
                            e.changes.forEach { it.consume() }
                        }
                        if (e.changes.none { it.pressed }) break
                    }
                    return@awaitEachGesture
                }

                val sel = vm.current?.takeIf { !it.locked && it.visible && tool != Tool.CUT && tool != Tool.REGION && tool != Tool.FRAME }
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
                if (!moved && tool != Tool.REGION && tool != Tool.FRAME) {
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
                drawRect(Color(0xFF3A4256), o, sz)
                val q = 9.dp.toPx()
                var y = max(0f, o.y); 
                while (y < min(this.size.height, o.y + sz.height)) {
                    var x = max(0f, o.x) + if (((y - max(0f, o.y)) / q).roundToInt() % 2 == 0) 0f else q
                    while (x < min(this.size.width, o.x + sz.width)) { drawRect(Color(0xFF525C74), Offset(x, y), Size(min(q, o.x + sz.width - x), min(q, o.y + sz.height - y))); x += q * 2 }
                    y += q
                }
            }
            drawImage(img, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()), dstSize = IntSize(max(1, sz.width.roundToInt()), max(1, sz.height.roundToInt())), filterQuality = FilterQuality.Medium)
            if (vm.draw) {
                drawRect(Rose, o, sz, style = Outline(2.dp.toPx()))
                if (trail.size > 1) drawPath(Path().apply { moveTo(trail[0].x, trail[0].y); trail.drop(1).forEach { lineTo(it.x, it.y) } }, Rose, style = Outline(4.dp.toPx()))
            } else if (tool == Tool.CROP) {
                val a = v.toView(crop.left * d.w, crop.top * d.h); val b = v.toView(crop.right * d.w, crop.bottom * d.h)
                val shade = Shade
                drawRect(shade, Offset.Zero, Size(this.size.width, a.y)); drawRect(shade, Offset(0f, b.y), Size(this.size.width, this.size.height - b.y))
                drawRect(shade, Offset(0f, a.y), Size(a.x, b.y - a.y)); drawRect(shade, Offset(b.x, a.y), Size(this.size.width - b.x, b.y - a.y))
                for (i in 1..2) { val x = a.x + (b.x - a.x) * i / 3; val y = a.y + (b.y - a.y) * i / 3; drawLine(Color(0x80FFFFFF), Offset(x, a.y), Offset(x, b.y)); drawLine(Color(0x80FFFFFF), Offset(a.x, y), Offset(b.x, y)) }
                drawRect(Paper, a, Size(b.x - a.x, b.y - a.y), style = Outline(1.5.dp.toPx()))
                val g = 20.dp.toPx(); val th = 4.dp.toPx()
                for ((p, sx, sy) in listOf(Triple(a, 1, 1), Triple(Offset(b.x, a.y), -1, 1), Triple(Offset(a.x, b.y), 1, -1), Triple(b, -1, -1))) { drawLine(Rose, p, p + Offset(g * sx, 0f), th); drawLine(Rose, p, p + Offset(0f, g * sy), th) }
            } else if (tool == Tool.REGION) { if (!vm.compare) vm.current?.takeIf { it.region != null }?.let { area(it, v, showArea) }
            } else if (tool != Tool.BRUSH && tool != Tool.REMOVE && tool != Tool.FRAME && !vm.compare) {
                val l = vm.current
                if (l != null && !l.locked && l.visible) {
                    val n = vm.render.natural(l)
                    fun pt(x: Float, y: Float) = l.at.toDoc(x, y, n.x, n.y).let { v.toView(it.first, it.second) }
                    val c = listOf(pt(0f, 0f), pt(n.x, 0f), pt(n.x, n.y), pt(0f, n.y))
                    drawPath(Path().apply { moveTo(c[0].x, c[0].y); c.drop(1).forEach { lineTo(it.x, it.y) }; close() }, Rose, style = Outline(1.5.dp.toPx()))
                    if (tool != Tool.CUT) { drawCircle(Ink, 11.dp.toPx(), c[2]); drawCircle(Rose, 9.dp.toPx(), c[2]) }
                }
            }
            finger?.let { drawCircle(Color.White, size.dp.toPx() / 2, it, style = Outline(1.5.dp.toPx())) }
        }
    }
}

/** Tô hồng phần đang được chỉnh và vẽ đường viền của vùng. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.area(l: Layer, v: Look, tint: Boolean) {
    val r = l.region ?: return; val b = l.pix?.bmp ?: return; val w = b.width.toFloat(); val h = b.height.toFloat()
    fun pt(x: Float, y: Float) = l.at.toDoc(x, y, w, h).let { v.toView(it.first, it.second) }
    val m = l.mask?.bmp
    if (tint && m != null) { val o = pt(w / 2, h / 2); val k = l.at.scale * v.scale
        withTransform({ translate(o.x, o.y); rotate(l.at.rot, Offset.Zero); scale(if (l.at.flipX) -1f else 1f, if (l.at.flipY) -1f else 1f, Offset.Zero) }) {
            drawImage(m.asImageBitmap(), dstOffset = IntOffset((-w * k / 2).roundToInt(), (-h * k / 2).roundToInt()), dstSize = IntSize(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt())), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Rose.copy(alpha = .38f)))
        } }
    if (!r.kind.movable) return
    val s = r.size * min(w, h); val c = pt(r.x * w, r.y * h); val thin = Outline(1.5.dp.toPx()); val px = s * l.at.scale * v.scale
    if (r.kind == Region.Kind.ROUND) { drawCircle(Color.Black.copy(alpha = .5f), px, c, style = Outline(3.5.dp.toPx())); drawCircle(Color.White, px, c, style = thin) }
    else { val a = r.turn * PI.toFloat() / 180; val dx = kotlin.math.cos(a); val dy = kotlin.math.sin(a); val far = hypot(w, h)
        for (q in listOf(-.5f, 0f, .5f)) { val x = r.x * w - dy * s * q; val y = r.y * h + dx * s * q
            for ((col, t) in listOf(Color.Black.copy(alpha = .5f) to 3.5f, Color.White to 1.5f)) drawLine(col.copy(alpha = col.alpha * if (q == 0f) 1f else .6f), pt(x - dx * far, y - dy * far), pt(x + dx * far, y + dy * far), t.dp.toPx()) } }
    drawCircle(Ink, 7.dp.toPx(), c); drawCircle(Rose, 5.dp.toPx(), c)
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
