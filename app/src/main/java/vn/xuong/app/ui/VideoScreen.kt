package vn.xuong.app.ui

import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.xuong.app.core.Flow
import vn.xuong.app.core.TextSpec
import vn.xuong.app.core.textPresets
import vn.xuong.app.gl.Catalog
import vn.xuong.app.photo.Doc
import vn.xuong.app.video.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class VTool { NONE, LOOK, FX, ADJUST, SPEED, VOLUME, FRAME, TEXT, STICKER, PLACE, KEY, SOUND, TRANS, LENGTH, MOVE, VOICE, AI, GLIDE, MATTE }

fun clock(ms: Long) = "%d:%02d.%d".format(ms / 60000, ms / 1000 % 60, ms / 100 % 10)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoScreen(vm: VideoVM, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var tool by remember { mutableStateOf(VTool.NONE) }
    var transAt by remember { mutableStateOf<String?>(null) }
    var exportAsk by remember { mutableStateOf(false) }
    val p = vm.project
    val pv = vm.preview

    val addClips = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { if (it.isNotEmpty()) vm.addClips(it) }
    val pickPips = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Project.MAX_PIPS)) { if (it.isNotEmpty()) vm.addPips(it) }
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.addSound(it) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) tool = VTool.VOICE else vm.message = "Cần quyền dùng micro để thu âm. Bạn có thể bật lại trong Cài đặt của máy, mục Quyền của Xưởng." }
    val addPips = { pickPips.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    val addSound = {
        try { pickSound.launch(arrayOf("audio/*", "application/ogg", "video/*")) } catch (_: android.content.ActivityNotFoundException) { vm.message = "Máy này không có ứng dụng chọn file" }
    }

    // Ngừng tay vài giây là lưu nháp, để app có bị tắt ngang cũng không mất việc đang làm.
    LaunchedEffect(vm.project) { delay(3000); vm.autosave() }
    fun exit() { pv?.pause(); scope.launch { vm.autosave(); vm.close(); onExit() } }
    BackHandler {
        when {
            vm.exporting != null || vm.busy != null -> if (vm.progress != null) vm.cancelWork()
            vm.voice != null -> vm.stopVoice()
            vm.draw != null -> vm.draw = null
            tool != VTool.NONE -> tool = VTool.NONE
            !vm.nothingPicked -> vm.pick()
            else -> exit()
        }
    }
    val act = LocalActivity.current
    val awake = vm.exporting != null || pv?.playing == true
    DisposableEffect(awake) {
        if (awake) act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(vm.overlayId, vm.clipId, vm.pipId, vm.soundId) {
        if (tool == VTool.TEXT && vm.overlay?.spec == null) tool = VTool.NONE
        if (tool in setOf(VTool.SPEED, VTool.LENGTH, VTool.VOLUME, VTool.GLIDE, VTool.MATTE) && vm.clip == null && vm.pip == null) tool = VTool.NONE
        if (tool in setOf(VTool.PLACE, VTool.KEY, VTool.MOVE) && vm.pip == null || tool == VTool.SOUND && vm.sound == null) tool = VTool.NONE
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Outlined.ArrowBack, "Quay lại") { exit() }
                IconBtn(Icons.AutoMirrored.Outlined.Undo, "Hoàn tác", vm.canUndo) { vm.undo() }
                IconBtn(Icons.AutoMirrored.Outlined.Redo, "Làm lại", vm.canRedo) { vm.redo() }
                Spacer(Modifier.weight(1f))
                Button({ pv?.pause(); exportAsk = true }, enabled = p != null, contentPadding = PaddingValues(horizontal = 18.dp)) { Text("Xuất", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(8.dp))
            }
            if (p == null || pv == null) { Spacer(Modifier.weight(1f)); return@Column }

            Viewer(vm, p, pv, Modifier.weight(1f)) { vm.openPath = false; tool = VTool.TEXT }

            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${clock(pv.positionMs)} / ${clock(p.durMs)}", color = Dim, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                IconBtn(if (pv.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (pv.playing) "Dừng" else "Phát", tint = Amber) { if (pv.playing) pv.pause() else pv.play() }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { TextButton({ vm.split() }) { Icon(Icons.Outlined.ContentCut, null, Modifier.size(18.dp)); Text(" Tách") } }
            }

            val target = vm.target()
            val editing = tool != VTool.NONE
            Timeline(vm, p, pv, compact = editing, onAdd = { addClips.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, onPip = addPips, onSound = addSound) { transAt = it; tool = VTool.TRANS }

            val srcKey = target?.let { vm.thumbKey(it, it.inMs) } ?: ""
            if (target != null) LaunchedEffect(srcKey) { vm.askThumb(target, target.inMs) }
            val src = vm.thumbs[srcKey]?.asAndroidBitmap()
            val pip = vm.pip
            val nth = if (pip != null) "hàng chồng ${pip.lane + 1}" else "clip ${p.clips.indexOf(target) + 1}"
            @Composable fun all(f: (Clip) -> Clip) { if (p.clips.size > 1 && pip == null) TextButton({ vm.edit { x -> x.copy(clips = x.clips.map(f)) } }) { Text("Áp cho mọi clip") } }

            when (tool) {
                VTool.NONE -> Tools(vm, { tool = it }, { addClips.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    addPips, addSound) { if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) tool = VTool.VOICE else askMic.launch(android.Manifest.permission.RECORD_AUDIO) }
                VTool.AI -> PanelBox(if (vm.clip != null || pip != null) "Tự động · $nth" else "Tự động", { tool = VTool.NONE }) {
                    val one = vm.clip != null || pip != null
                    fun run(f: () -> Unit) { tool = VTool.NONE; f() }
                    JobList(buildList {
                        if (vm.canRemake) add(Job(Icons.Outlined.Refresh, "Làm bản khác", "Dựng lại từ các file đã chọn với cảnh, chuyển cảnh và màu khác") { run(vm::remake) })
                        add(Job(Icons.Outlined.AutoFixHigh, "Tự chỉnh", "Cân sáng và màu cho $nth, sửa lại được trong Chỉnh màu") { run { vm.autoTone(false) } })
                        if (p.clips.size > 1 && !one) add(Job(Icons.Outlined.AutoFixHigh, "Tự chỉnh mọi clip", "Cân sáng và màu cho cả ${p.clips.size} clip") { run { vm.autoTone(true) } })
                        if (pip == null) {
                            add(Job(Icons.Outlined.Subtitles, "Phụ đề tự động", "Nghe tiếng Việt trong cả video rồi chép thành từng dòng chữ sửa được") { run(vm::captions) })
                            if (vm.hasCaptions) add(Job(Icons.Outlined.Delete, "Xóa phụ đề tự động", "Bỏ hết các dòng chữ máy đã chép") { run(vm::dropCaptions) })
                            add(Job(Icons.Outlined.ContentCut, "Cắt khoảng lặng", "Bỏ những chỗ không ai nói" + if (one) " trong $nth" else "") { run(vm::cutSilence) })
                            add(Job(Icons.Outlined.VideoLibrary, "Tách cảnh", "Tìm chỗ đổi cảnh và tách thành từng clip") { run(vm::cutScenes) })
                            add(Job(Icons.Outlined.MusicNote, "Cắt theo nhịp nhạc", "Dời các chỗ nối về đúng nhịp của bài nhạc") { run(vm::cutToBeat) })
                            add(Job(Icons.Outlined.CenterFocusStrong, "Tự căn khung theo mặt", "Khung hình tự đi theo người, hợp để đổi video ngang thành dọc") { run(vm::followFace) })
                        }
                        if (one) add(Job(Icons.Outlined.Portrait, "Xóa nền người, làm mờ nền", "Tách người ra khỏi nền trong $nth") { tool = VTool.MATTE })
                    })
                }
                VTool.GLIDE -> PanelBox("Chuyển động · $nth", { tool = VTool.NONE }, { if (target != null) all { it.copy(move = target.move) } }) { if (target != null) Chips(Move.entries, { it.label }, { it == target.move }) { m -> vm.editClip { it.copy(move = m) }; val i = p.clips.indexOf(target); if (i >= 0) { pv.seek(p.startOf(i)); pv.play() } } }
                VTool.MATTE -> PanelBox("Nền sau người · $nth", { tool = VTool.NONE }) { if (target != null) {
                    Chips(Cut.entries, { it.label }, { it == target.cut }) { k -> vm.editClip { it.copy(cut = k) } }
                    Text(if (pip != null) "Xóa nền thì thấy video ở hàng chính phía sau người." else "Muốn thay nền khác: bấm Chồng lên cho clip này, rồi đặt ảnh hoặc video làm nền ở hàng chính.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                } }
                VTool.LOOK -> PanelBox("Bộ lọc · $nth", { tool = VTool.NONE }, { if (target?.grade?.look != null) all { it.copy(grade = it.grade.copy(look = target.grade.look, lookAmt = target.grade.lookAmt)) } }) {
                    if (target != null) LookPanel(ctx, target.grade, src, srcKey) { k, g -> vm.editClip(k) { it.copy(grade = g) } } }
                VTool.FX -> PanelBox("Hiệu ứng · $nth", { tool = VTool.NONE }, { if (target?.fx?.isNotEmpty() == true) all { it.copy(fx = target.fx) } }) {
                    if (target != null) FxPanel(ctx, target.fx, src, srcKey) { k, f -> vm.editClip(k) { it.copy(fx = f) } } }
                VTool.ADJUST -> PanelBox("Chỉnh màu · $nth", { tool = VTool.NONE }, { if (target?.grade?.adj?.isNotEmpty() == true) all { it.copy(grade = it.grade.copy(adj = target.grade.adj)) } }) {
                    if (target != null) AdjustPanel(target.grade) { k, g -> vm.editClip(k) { it.copy(grade = g) } } }
                VTool.SPEED -> PanelBox("Tốc độ · $nth", { tool = VTool.NONE }) {
                    var v by remember(target?.id, target?.speed) { mutableFloatStateOf(target?.speed ?: 1f) }
                    fun put(s: Float) = vm.editClip { it.copy(speed = s) }
                    Slide("Tốc độ", kotlin.math.log2(v), -2f..2f, 0f, { "%.2f×".format(2f.pow(it)) }, onEnd = { put(v) }) { v = (2f.pow(it) * 20).roundToInt() / 20f }
                    Chips(listOf(.25f, .5f, .75f, 1f, 1.5f, 2f, 3f, 4f), { "${if (it % 1 == 0f) it.toInt() else it}×" }, { it == target?.speed }) { put(it) }
                }
                VTool.LENGTH -> PanelBox("Thời lượng ảnh · $nth", { tool = VTool.NONE }) {
                    var v by remember(target?.id, target?.durMs) { mutableFloatStateOf((target?.durMs ?: 3000) / 1000f) }
                    Slide("Số giây", v, .5f..15f, 3f, { "%.1f".format(it) }, onEnd = { val ms = (v * 1000).toLong(); vm.editClip { it.copy(srcMs = maxOf(it.srcMs, ms), inMs = 0, outMs = ms) } }) { v = (it * 10).roundToInt() / 10f }
                }
                VTool.VOLUME -> PanelBox("Âm lượng · $nth", { tool = VTool.NONE }, { if (target != null) all { it.copy(volume = target.volume) } }) {
                    if (target != null) Slide("Tiếng của clip", target.volume, 0f..1f, 1f) { v -> vm.editClip("vol") { it.copy(volume = v) } } }
                VTool.FRAME -> PanelBox("Khung hình", { tool = VTool.NONE }) {
                    Label("Tỉ lệ video"); Chips(Aspect.entries, { it.label }, { it == p.aspect }, Modifier.padding(vertical = 8.dp)) { a -> vm.edit { it.copy(aspect = a) } }
                    Label("Phần trống của $nth"); Chips(Fit.entries, { it.label }, { it == target?.fit }, Modifier.padding(vertical = 8.dp)) { f -> vm.edit { x -> x.copy(clips = x.clips.map { it.copy(fit = f) }) } }
                    if (target != null) Slide("Phóng $nth", target.zoom, .3f..4f, 1f, { "%.2f×".format(it) }) { z -> vm.editClip("zoom") { it.copy(zoom = z) } }
                }
                VTool.STICKER -> PanelBox("Nhãn dán", { tool = VTool.NONE }) { StickerPanel { s, _ -> vm.addText(s, if (s.shape != null) .1f else .2f) } }
                VTool.TEXT -> { val o = vm.overlay; val s = o?.spec; if (s != null) PanelBox(if (s.shape != null) "Hình khối" else "Chữ", { tool = VTool.NONE }) { TextPanel(s, kit(vm, p, o), motion(vm, o), if (vm.openPath) "Theo nét" else null) { k, n -> vm.editOverlay(k) { it.copy(spec = n) } } }
                    else if (o != null) PanelBox("Ảnh dán", { tool = VTool.NONE }) { motion(vm, o).forEach { it.second() } } }
                VTool.PLACE -> PanelBox("Vị trí · $nth", { tool = VTool.NONE }) { if (pip != null) {
                    val (w, h) = p.outSize(640)
                    val set = listOf<Pair<String, (Pip) -> Pip>>("Phủ kín" to { it.fill(w, h, true) }, "Vừa khung" to { it.fill(w, h, false) }, "Góc nhỏ" to { q -> val (a, b) = q.box; val s = min(w, h).toFloat(); q.copy(size = .5f, rot = 0f, cx = 1 - a * .25f * s / w - .03f * s / w, cy = 1 - b * .25f * s / h - .03f * s / h) },
                        "Nửa trên" to { q -> q.fill(w, h, false).let { it.copy(cy = min(.5f, it.box.second * it.size * min(w, h) / h / 2)) } }, "Nửa dưới" to { q -> q.fill(w, h, false).let { it.copy(cy = maxOf(.5f, 1 - it.box.second * it.size * min(w, h) / h / 2)) } })
                    Chips(set, { it.first }, { false }) { f -> vm.editPip { f.second(it) } }
                    Slide("Cỡ", pip.size, .1f..4f, .7f, modifier = Modifier.padding(top = 8.dp)) { v -> vm.editPip("ps") { it.copy(size = v) } }
                    Slide("Xoay", pip.rot, -180f..180f, 0f, { "${it.roundToInt()}°" }) { v -> vm.editPip("pr") { it.copy(rot = v) } }
                    Slide("Bo góc", pip.round, reset = 0f) { v -> vm.editPip("pc") { it.copy(round = v) } }
                    Slide("Độ trong", pip.opacity, reset = 1f) { v -> vm.editPip("po") { it.copy(opacity = v) } }
                    Chips(Anim.entries, { it.label }, { it == pip.anim }, Modifier.padding(vertical = 8.dp)) { a -> vm.editPip { it.copy(anim = a) }; pv.seek(pip.startMs); pv.play() }
                } }
                VTool.MOVE -> PanelBox("Di chuyển · $nth", { tool = VTool.NONE; vm.draw = null }) { if (pip != null) RouteTab(pip.route, vm.draw != null, { vm.draw = VideoVM.Draw.ROUTE }, { vm.replay() }) { k, r -> vm.editPip(k) { it.copy(route = r) } } }
                VTool.VOICE -> PanelBox("Thu âm giọng đọc", { vm.stopVoice(); tool = VTool.NONE }) { VoicePanel(vm, p, pv) { tool = VTool.NONE } }
                VTool.KEY -> PanelBox("Xóa phông màu · $nth", { tool = VTool.NONE }) { if (pip != null) {
                    Chips(listOf(null to "Giữ phông", 0xFF00C040.toInt() to "Phông xanh lá", 0xFF1040E0.toInt() to "Phông xanh dương"), { it.second }, { it.first == pip.key }) { k -> vm.editPip { it.copy(key = k.first) } }
                    if (pip.key != null) Slide("Mức xóa", pip.keyAmt, reset = .4f, modifier = Modifier.padding(top = 8.dp)) { v -> vm.editPip("pk") { it.copy(keyAmt = v) } }
                    Text("Dùng cho video quay trước phông một màu.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                } }
                VTool.SOUND -> { val m = vm.sound; if (m != null) PanelBox(m.name, { tool = VTool.NONE }) {
                    Slide("Âm lượng", m.volume, 0f..1f, 1f) { v -> vm.editSound("sv") { it.copy(volume = v) } }
                    var v by remember(m.id, m.speed) { mutableFloatStateOf(m.speed) }
                    Slide("Tốc độ", kotlin.math.log2(v), -1f..1f, 0f, { "%.2f×".format(2f.pow(it)) }, onEnd = { vm.editSound { it.copy(speed = v) } }) { v = (2f.pow(it) * 20).roundToInt() / 20f }
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Lặp tới hết video", m.loop) { vm.editSound { it.copy(loop = !it.loop) } }
                        Chip("Nhỏ dần đầu cuối", m.fade) { vm.editSound { it.copy(fade = !it.fade) } }
                    }
                } }
                VTool.TRANS -> { val c = p.clips.find { it.id == transAt }; val i = p.clips.indexOf(c); if (c == null || i < 1) LaunchedEffect(Unit) { tool = VTool.NONE } else PanelBox("Chuyển cảnh · clip $i sang ${i + 1}", { tool = VTool.NONE },
                    { if (p.clips.size > 2) TextButton({ vm.edit { x -> x.copy(clips = x.clips.mapIndexed { n, k -> if (n == 0) k else k.copy(trans = c.trans, transMs = c.transMs) }) } }) { Text("Áp cho tất cả") } }) {
                    val list = remember { listOf<Pair<String?, String>>(null to "Cắt thẳng") + Catalog.get(ctx).transitions.map { it.id to it.name } }
                    Chips(list, { it.second }, { it.first == c.trans }) { t -> vm.edit { x -> x.update(c.id) { it.copy(trans = t.first) } }; if (t.first != null) { pv.seek(maxOf(0, p.startOf(i) - 700)); pv.play() } }
                    if (c.trans != null) Slide("Thời gian", c.transMs / 1000f, .2f..2f, .6f, { "%.1f giây".format(it) }, Modifier.padding(top = 10.dp)) { v -> vm.edit("tms") { x -> x.update(c.id) { it.copy(transMs = (v * 1000).toLong()) } } }
                } }
            }
        }
        vm.busy?.let { b -> Busy(b, vm.progress, if (vm.progress != null) ({ vm.cancelWork() }) else null) }
        vm.exporting?.let { Busy("Đang xuất video. Hãy giữ app mở cho tới khi xong.", it) { vm.cancelExport() } }
    }

    if (exportAsk && p != null) ModalBottomSheet({ exportAsk = false }, containerColor = Panel) {
        var res by remember { mutableIntStateOf(1080) }
        var fps by remember { mutableIntStateOf(30) }
        val o = Exporter.Options(res, fps)
        val (w, h) = p.outSize(res)
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Xuất video MP4", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Label("Độ phân giải"); Chips(listOf(720, 1080, 1440, 2160), { if (it == 2160) "4K" else if (it == 1440) "2K" else "${it}p" }, { it == res }) { res = it }
            Label("Số khung hình mỗi giây"); Chips(listOf(24, 30, 60), { "$it" }, { it == fps }) { fps = it }
            Text("$w × $h, dài ${clock(p.durMs)}, khoảng ${Exporter.estimateMb(p, o)} MB", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Button({ exportAsk = false; vm.export(o) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { Text("Bắt đầu xuất", fontWeight = FontWeight.Bold) }
        }
    }
    vm.saved?.let { SavedDialog("Đã xuất xong", "Video nằm trong Thư viện, thư mục Movies/Xuong.", it, "video/mp4") { vm.saved = null } }
    vm.message?.let { Notice(it) { vm.message = null; if (vm.project == null && vm.busy == null) onExit() } }
}

private fun kit(vm: VideoVM, p: Project, o: Overlay): PathKit {
    val (w, h) = p.outSize(640)
    return PathKit(vm.draw == VideoVM.Draw.TEXT, w / min(w, h).toFloat() / o.size, o.size, { vm.preview?.pause(); vm.draw = VideoVM.Draw.TEXT }, { v ->
        vm.editOverlay("tsize") { x -> x.copy(size = v, spec = x.spec?.copy(path = x.spec.path?.map { it * x.size / v })) }
    }) { vm.replay() }
}

@Composable
private fun VoicePanel(vm: VideoVM, p: Project, pv: Preview, close: () -> Unit) {
    val v = vm.voice
    var level by remember { mutableFloatStateOf(0f) }
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(v) { while (v != null) { level = maxOf(v.level(), level * .8f); ms = v.ms; if (ms > 1500 && !pv.playing && pv.positionMs >= p.durMs - 60) { vm.stopVoice(); close() }; delay(60) } }
    DisposableEffect(Unit) { onDispose { vm.stopVoice() } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (v == null) "Thu từ vạch phát hiện tại. Video chạy cùng nhưng tắt tiếng để không lọt vào micro." else clock(ms), color = if (v == null) Dim else Paper, fontSize = if (v == null) 13.sp else 22.sp)
        LinearProgressIndicator({ level.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Jade, trackColor = Raised)
        Button({ if (v == null) vm.startVoice() else { vm.stopVoice(); close() } }, colors = ButtonDefaults.buttonColors(containerColor = if (v == null) Amber else Alarm)) {
            Icon(if (v == null) Icons.Outlined.Mic else Icons.Outlined.Stop, null, Modifier.size(20.dp)); Text(if (v == null) "  Bắt đầu thu" else "  Dừng và giữ lại", fontWeight = FontWeight.Bold)
        }
    }
}

private fun motion(vm: VideoVM, o: Overlay): List<Pair<String, @Composable () -> Unit>> = listOf(
    "Động" to { Chips(Anim.entries, { it.label }, { it == o.anim }) { a -> vm.editOverlay { it.copy(anim = a) }; vm.preview?.let { it.seek(o.startMs); it.play() } } },
    "Di chuyển" to { RouteTab(o.route, vm.draw == VideoVM.Draw.ROUTE, { vm.draw = VideoVM.Draw.ROUTE }, { vm.replay() }) { k, r -> vm.editOverlay(k) { it.copy(route = r) } } },
    "Độ trong" to { Slide("Độ trong", o.opacity, reset = 1f) { v -> vm.editOverlay("oa") { it.copy(opacity = v) } } },
)

@Composable
private fun Tools(vm: VideoVM, open: (VTool) -> Unit, addClip: () -> Unit, addPip: () -> Unit, addSound: () -> Unit, voice: () -> Unit) {
    val clip = vm.clip ?: vm.pip?.clip
    val pip = vm.pip
    LazyRow(Modifier.fillMaxWidth().background(Panel).padding(vertical = 4.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        if (vm.overlay != null) {
            item { ToolButton(Icons.Outlined.Edit, "Sửa") { vm.openPath = false; open(VTool.TEXT) } }
            if (vm.captionPicked) item { ToolButton(Icons.Outlined.Subtitles, "Áp cả loạt") { vm.captionStyle() } }
            item { ToolButton(Icons.Outlined.ContentCopy, "Nhân đôi") { vm.duplicateSelected() } }
            item { ToolButton(Icons.Outlined.Delete, "Xóa") { vm.deleteSelected() } }
        } else if (vm.sound != null) {
            item { ToolButton(Icons.Outlined.ContentCut, "Tách") { vm.split() } }
            item { ToolButton(Icons.AutoMirrored.Outlined.VolumeUp, "Âm lượng") { open(VTool.SOUND) } }
            item { ToolButton(Icons.Outlined.ContentCopy, "Nhân đôi") { vm.duplicateSelected() } }
            item { ToolButton(Icons.Outlined.Delete, "Xóa") { vm.deleteSelected() } }
        } else if (clip != null) {
            item { ToolButton(Icons.Outlined.AutoFixHigh, "Tự động") { open(VTool.AI) } }
            item { ToolButton(Icons.Outlined.ContentCut, "Tách") { vm.split() } }
            if (pip != null) item { ToolButton(Icons.Outlined.OpenWith, "Vị trí") { open(VTool.PLACE) } }
            if (pip != null) item { ToolButton(Icons.Outlined.Gesture, "Di chuyển") { open(VTool.MOVE) } }
            item { if (clip.image) ToolButton(Icons.Outlined.Timer, "Thời lượng") { open(VTool.LENGTH) } else ToolButton(Icons.Outlined.Speed, "Tốc độ") { open(VTool.SPEED) } }
            item { ToolButton(Icons.Outlined.PhotoFilter, "Bộ lọc") { open(VTool.LOOK) } }
            item { ToolButton(Icons.Outlined.AutoAwesome, "Hiệu ứng") { open(VTool.FX) } }
            item { ToolButton(Icons.Outlined.Tune, "Chỉnh màu") { open(VTool.ADJUST) } }
            if (pip == null) item { ToolButton(Icons.Outlined.ZoomIn, "Chuyển động") { open(VTool.GLIDE) } }
            item { ToolButton(Icons.Outlined.Portrait, "Nền sau người") { open(VTool.MATTE) } }
            if (clip.audio) item { ToolButton(Icons.AutoMirrored.Outlined.VolumeUp, "Âm lượng") { open(VTool.VOLUME) } }
            if (clip.audio) item { ToolButton(Icons.Outlined.MusicNote, "Tách tiếng") { vm.detachAudio() } }
            if (pip == null) item { ToolButton(Icons.Outlined.PauseCircle, "Dừng hình") { vm.freeze() } }
            if (pip == null) item { ToolButton(Icons.Outlined.AspectRatio, "Khung hình") { open(VTool.FRAME) } }
            item { ToolButton(Icons.Outlined.Rotate90DegreesCw, "Quay 90°") { vm.editClip { it.copy(turns = (it.turns + 1) % 4) } } }
            item { ToolButton(Icons.Outlined.Flip, "Lật") { vm.editClip { it.copy(flip = !it.flip) } } }
            if (pip != null) {
                item { ToolButton(Icons.Outlined.Wallpaper, "Xóa phông") { open(VTool.KEY) } }
                item { ToolButton(Icons.Outlined.ArrowUpward, "Lên hàng") { vm.edit { it.swapPips(pip.lane, 1) } } }
                item { ToolButton(Icons.Outlined.ArrowDownward, "Xuống hàng") { vm.edit { it.swapPips(pip.lane, -1) } } }
            } else {
                item { ToolButton(Icons.Outlined.PictureInPicture, "Chồng lên") { vm.liftClip() } }
                item { ToolButton(Icons.AutoMirrored.Outlined.ArrowBack, "Lên trước") { vm.edit { it.move(clip.id, -1) } } }
                item { ToolButton(Icons.AutoMirrored.Outlined.ArrowForward, "Ra sau") { vm.edit { it.move(clip.id, 1) } } }
            }
            item { ToolButton(Icons.Outlined.ContentCopy, "Nhân đôi") { vm.duplicateSelected() } }
            item { ToolButton(Icons.Outlined.Delete, "Xóa") { vm.deleteSelected() } }
        } else {
            item { ToolButton(Icons.Outlined.AutoFixHigh, "Tự động") { open(VTool.AI) } }
            item { ToolButton(Icons.Outlined.VideoLibrary, "Thêm clip", onClick = addClip) }
            item { ToolButton(Icons.Outlined.PictureInPicture, "Chồng video", onClick = addPip) }
            item { ToolButton(Icons.Outlined.MusicNote, "Âm thanh", onClick = addSound) }
            item { ToolButton(Icons.Outlined.Mic, "Thu âm", onClick = voice) }
            item { ToolButton(Icons.Outlined.Title, "Chữ") { vm.openPath = false; vm.addText(TextSpec("Chữ của bạn")); open(VTool.TEXT) } }
            item { ToolButton(Icons.Outlined.Gesture, "Chữ theo nét") { vm.addText(TextSpec("Chữ chạy theo nét bạn vẽ", flow = Flow.RUN, lap = Flow.RUN.lap), .08f); vm.openPath = true; open(VTool.TEXT); vm.draw = VideoVM.Draw.TEXT } }
            item { ToolButton(Icons.Outlined.Subtitles, "Phụ đề") { vm.addText(textPresets[2].spec.copy(text = "Phụ đề"), .06f, .86f); vm.openPath = false; open(VTool.TEXT) } }
            item { ToolButton(Icons.Outlined.PhotoFilter, "Bộ lọc") { open(VTool.LOOK) } }
            item { ToolButton(Icons.Outlined.AutoAwesome, "Hiệu ứng") { open(VTool.FX) } }
            item { ToolButton(Icons.Outlined.EmojiEmotions, "Nhãn dán") { open(VTool.STICKER) } }
            item { ToolButton(Icons.Outlined.Tune, "Chỉnh màu") { open(VTool.ADJUST) } }
            item { ToolButton(Icons.Outlined.AspectRatio, "Khung hình") { open(VTool.FRAME) } }
        }
    }
}

@Composable
private fun Viewer(vm: VideoVM, p: Project, pv: Preview, modifier: Modifier, editText: () -> Unit) {
    val ctx = LocalContext.current
    val (ow, oh) = p.outSize(640)
    // Đứng ở cuối video thì vẫn tính theo khung cuối, để chữ đang chọn không biến mất
    fun now() = min(pv.positionMs, (vm.project?.durMs ?: 1) - 1)
    val boxes = remember { HashMap<Any?, Pair<Float, Float>>() }
    fun natural(o: Overlay) = boxes.getOrPut(o.spec ?: o.image) { FrameRenderer.overlayBox(ctx, o) }
    var trail by remember { mutableStateOf(emptyList<Offset>()) }
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds().padding(8.dp), contentAlignment = Alignment.Center) {
        val r = ow.toFloat() / oh
        val w = min(maxWidth.value, maxHeight.value * r)
        Box(Modifier.size(w.dp, (w / r).dp)) {
            key(pv) { AndroidView({ TextureView(it).apply { isOpaque = true; surfaceTextureListener = pv.listener } }, Modifier.fillMaxSize()) }
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Khung xem video" }.pointerInput(pv) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val d = awaitFirstDown()
                    val fw = size.width.toFloat(); val fh = size.height.toFloat(); val short = min(fw, fh)
                    fun hit(): Overlay? = vm.project?.overlays?.lastOrNull { o ->
                        if (now() !in o.startMs until o.endMs) return@lastOrNull false
                        val (mx, my, mr) = o.route.shift(now(), o.startMs, o.endMs)
                        val (bw, bh) = natural(o); val a = -(o.rot + mr) * PI.toFloat() / 180
                        val x = d.position.x - o.cx * fw - mx * short; val y = d.position.y - o.cy * fh - my * short
                        abs(x * cos(a) - y * sin(a)) < bw * o.size * short / 2 + 12 && abs(x * sin(a) + y * cos(a)) < bh * o.size * short / 2 + 12
                    }
                    fun hitPip(): Pip? = vm.project?.pips?.sortedByDescending { it.lane }?.firstOrNull { q ->
                        if (now() !in q.startMs until q.endMs) return@firstOrNull false
                        val (mx, my, mr) = q.route.shift(now(), q.startMs, q.endMs)
                        val (bw, bh) = q.box; val a = -(q.rot + mr) * PI.toFloat() / 180
                        val x = d.position.x - q.cx * fw - mx * short; val y = d.position.y - q.cy * fh - my * short
                        abs(x * cos(a) - y * sin(a)) < bw * q.size * short / 2 + 8 && abs(x * sin(a) + y * cos(a)) < bh * q.size * short / 2 + 8
                    }
                    var moved = false
                    while (true) {
                        val e = awaitPointerEvent()
                        val many = e.changes.count { it.pressed } >= 2
                        if (!moved && (many || (e.changes.first().position - d.position).getDistance() > slop)) { moved = true; if (vm.nothingPicked || vm.soundId != null) { val o = hit(); if (o != null) vm.pick(overlay = o.id) else hitPip()?.let { vm.pick(pip = it.id) } } }
                        if (moved && e.changes.any { it.positionChanged() }) {
                            val pan = e.calculatePan(); val z = if (many) e.calculateZoom() else 1f; val rot = if (many) e.calculateRotation() else 0f
                            if (vm.overlayId != null) vm.editOverlay("mv") { it.copy(cx = (it.cx + pan.x / fw).coerceIn(-.2f, 1.2f), cy = (it.cy + pan.y / fh).coerceIn(-.2f, 1.2f), size = (it.size * z).coerceIn(.01f, 2f), rot = Doc.norm(it.rot + rot)) }
                            else if (vm.pipId != null) vm.editPip("mv") { it.copy(cx = (it.cx + pan.x / fw).coerceIn(-.3f, 1.3f), cy = (it.cy + pan.y / fh).coerceIn(-.3f, 1.3f), size = (it.size * z).coerceIn(.1f, 4f), rot = Doc.norm(it.rot + rot)) }
                            else if (vm.clipId != null) vm.editClip("mv") { it.copy(panX = (it.panX + pan.x / fw).coerceIn(-1f, 1f), panY = (it.panY + pan.y / fh).coerceIn(-1f, 1f), zoom = (it.zoom * z).coerceIn(.3f, 4f)) }
                            e.changes.forEach { it.consume() }
                        }
                        if (e.changes.none { it.pressed }) break
                    }
                    if (!moved) {
                        val h = hit()
                        if (h != null && h.id == vm.overlayId && h.spec != null) editText() else if (h != null) vm.pick(overlay = h.id) else vm.pick(pip = hitPip()?.id)
                    }
                }
            }) {
                val o = vm.overlay; val q = vm.pip
                val short = min(size.width, size.height)
                if (vm.draw != null) {
                    drawRect(Amber, style = Stroke(2.dp.toPx()))
                    if (trail.size > 1) drawPath(Path().apply { moveTo(trail[0].x, trail[0].y); trail.drop(1).forEach { lineTo(it.x, it.y) } }, Amber, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    return@Canvas
                }
                if (o == null && q == null) return@Canvas
                val start = o?.startMs ?: q!!.startMs; val end = o?.endMs ?: q!!.endMs
                val route = if (o != null) o.route else q!!.route
                val (mx, my, mr) = route.shift(now(), start, end)
                val x0 = (o?.cx ?: q!!.cx) * size.width; val y0 = (o?.cy ?: q!!.cy) * size.height
                val dash = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())))
                fun trace(pts: List<Float>, k: Float, a: Float) = drawPath(Path().apply { pts.chunked(2).forEachIndexed { i, (x, y) -> val px = x0 + (x * cos(a) - y * sin(a)) * k; val py = y0 + (x * sin(a) + y * cos(a)) * k; if (i == 0) moveTo(px, py) else lineTo(px, py) } }, Amber.copy(alpha = .8f), style = dash)
                if (route != null) trace(route.pts, short, 0f)
                if (now() !in start until end) return@Canvas
                if (o?.spec?.path != null && !pv.playing && route == null) trace(o.spec.path, o.size * short, o.rot * PI.toFloat() / 180)
                val cx = x0 + mx * short; val cy = y0 + my * short; val rot = (o?.rot ?: q!!.rot) + mr
                val (bw, bh) = if (o != null) natural(o) else q!!.box
                val k = (o?.size ?: q!!.size) * short / 2
                val hw = bw * k; val hh = bh * k; val a = rot * PI.toFloat() / 180
                fun pt(x: Float, y: Float) = Offset(cx + x * cos(a) - y * sin(a), cy + x * sin(a) + y * cos(a))
                drawPath(Path().apply { val c = listOf(pt(-hw, -hh), pt(hw, -hh), pt(hw, hh), pt(-hw, hh)); moveTo(c[0].x, c[0].y); c.drop(1).forEach { lineTo(it.x, it.y) }; close() }, Amber, style = Stroke(1.5.dp.toPx()))
            }
        }
        // Lúc vẽ nét thì nhận tay trên cả vùng xem, vì nhiều người bắt đầu từ ngoài mép khung hình
        if (vm.draw != null) Box(Modifier.fillMaxSize().pointerInput(w) {
            awaitEachGesture {
                val d = awaitFirstDown()
                val fw = w.dp.toPx(); val fh = fw / r
                val o = Offset((size.width - fw) / 2, (size.height - fh) / 2)
                trail = listOf(d.position - o)
                drag(d.id) { c -> trail = trail + c.historical.map { it.position - o } + (c.position - o); c.consume() }
                val pts = trail; trail = emptyList()
                vm.finishDraw(pts.flatMap { listOf(it.x, it.y) }, fw, fh)
            }
        })
    }
}
