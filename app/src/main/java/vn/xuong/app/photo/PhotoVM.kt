package vn.xuong.app.photo

import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xuong.app.ai.Brain
import vn.xuong.app.ai.Tone
import vn.xuong.app.ai.Vision
import vn.xuong.app.core.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class PhotoVM(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val store = Projects.get(app)
    val render = DocRender(app)
    val maxSide = if ((app.getSystemService(ActivityManager::class.java)).largeMemoryClass >= 384) 4096 else 3000

    var id = newId(); private set
    var doc by mutableStateOf<Doc?>(null); private set
    var selected by mutableStateOf<String?>(null)
    var live by mutableStateOf<Stroke?>(null)
    var compare by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    var saved by mutableStateOf<Uri?>(null)
    var savedMime = "image/jpeg"; private set
    var preview by mutableStateOf<ImageBitmap?>(null); private set
    /** Khung cắt đang chỉnh: chỉ xem thử, chưa ghi vào [doc]. */
    var draft by mutableStateOf<Doc?>(null)

    private var undo by mutableStateOf(listOf<Doc>())
    private var redo by mutableStateOf(listOf<Doc>())
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    private var lastKey = ""
    private var lastAt = 0L
    private val saving = Mutex()

    init {
        viewModelScope.launch {
            val ring = arrayOfNulls<Bitmap>(3)
            var n = 0
            snapshotFlow { Triple(draft ?: doc, live, compare) }.conflate().collect { (d0, l, cmp) ->
                if (d0 == null) { preview = null; return@collect }
                val d = if (cmp) d0.copy(layers = d0.layers.map { it.copy(grade = Grade(), fx = emptyList()) }.let { ls -> ls.filter { it.locked }.ifEmpty { ls.take(1) } }) else d0
                try {
                    val k = min(1f, VIEW / max(d.w, d.h).toFloat()).let { if (max(d.w, d.h) < VIEW) VIEW / max(d.w, d.h).toFloat() else it }
                    val w = max(1, (d.w * k).roundToInt()); val h = max(1, (d.h * k).roundToInt())
                    val i = n++ % 3
                    val b = ring[i]?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { ring[i] = it }
                    withContext(Dispatchers.Default) { render.draw(d, b, l) }
                    preview = b.asImageBitmap()
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { report("Không vẽ được ảnh", e) }
            }
        }
    }

    private fun report(what: String, e: Throwable) {
        Log.e("Xuong", what, e)
        message = if (e is OutOfMemoryError) "$what: máy hết bộ nhớ. Thử bớt lớp hoặc dùng ảnh nhỏ hơn." else "$what. ${e.message ?: e.javaClass.simpleName}"
    }

    private fun work(label: String, f: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch {
            try { f() } catch (e: CancellationException) { throw e } catch (e: Throwable) { report("$label không thành công", e) } finally { busy = null; progress = null; stop = false }
        }
    }
    var progress by mutableStateOf<Float?>(null); private set
    @Volatile private var stop = false
    fun cancelWork() { stop = true }

    // --- mở và lưu nháp ---

    private fun begin(newId: String, d: Doc) {
        id = newId; doc = d; undo = emptyList(); redo = emptyList(); draft = null; live = null; lastKey = ""
        selected = null; fixSelection()
    }

    fun openPhoto(uri: Uri) { close(); work("Mở ảnh") {
        val b = withContext(Dispatchers.IO) { Media.load(ctx, uri, maxSide) }
        begin(newId(), Doc(b.width, b.height, 0, listOf(Layer("Ảnh gốc", Place(b.width / 2f, b.height / 2f), Pix(b), locked = true))))
    } }

    /** Ghép nhiều ảnh thành một khung. Mỗi ảnh vẫn là một lớp riêng nên sửa tiếp được. */
    fun collage(uris: List<Uri>, eyes: List<Pair<Float, Float>>, cells: List<Cell>, w: Int, h: Int, gap: Float, color: Int) { close(); work("Ghép ảnh") {
        val d = withContext(Dispatchers.IO) { Collage.build(uris.map { Media.load(ctx, it, 1600) }, cells, w, h, gap, color, eyes) }
        begin(newId(), d); selected = null
    } }

    /** Đang chờ người dùng vẽ nét cho chữ nằm theo. */
    var draw by mutableStateOf(false)
    var openPath = false

    /** Nhận nét vừa vẽ, tọa độ theo pixel của khung ảnh. */
    fun finishDraw(raw: List<Float>) {
        val d = doc ?: return
        val p = Sketch.clean(raw, min(d.w, d.h) * .12f)
        if (p == null) { message = "Nét hơi ngắn. Hãy kéo một nét dài hơn trên ảnh."; return }
        draw = false
        val (cx, cy, _) = Sketch.center(p)
        editLayer { l -> l.copy(at = l.at.copy(cx = cx, cy = cy, rot = 0f, flipX = false, flipY = false), spec = l.spec?.copy(path = Sketch.center(p, 1 / (l.em * l.at.scale)).third)) }
    }

    fun blank(w: Int, h: Int, color: Int) { close(); begin(newId(), Doc(w, h, color)); selected = null }

    fun openDraft(draftId: String) { close(); work("Mở bản nháp") { val d = withContext(Dispatchers.IO) { store.loadPhoto(draftId) }; begin(draftId, d) } }

    fun close() { draw = false; skins.clear(); doc = null; preview = null; draft = null; live = null; undo = emptyList(); redo = emptyList(); selected = null; saved = null }

    /** Tự lưu khi rời màn hình. Các lần lưu nối đuôi nhau, không ghi chồng. */
    suspend fun autosave() {
        val d = doc ?: return
        val i = id
        try { saving.withLock { withContext(Dispatchers.IO) { store.savePhoto(i, d, render.small(d.copy(bg = if (d.bg == 0) Color.WHITE else d.bg), 360)) } } } catch (e: CancellationException) { throw e } catch (e: Throwable) { report("Không lưu được bản nháp", e) }
    }

    // --- sửa có hoàn tác ---

    /** Các thay đổi cùng [key] liền nhau (kéo thanh trượt, kéo layer) chỉ tính là một bước hoàn tác. */
    fun edit(key: String = "", f: (Doc) -> Doc) {
        val d = doc ?: return
        val now = System.currentTimeMillis()
        val n = f(d).synced()
        if (n == d) return
        if (key.isEmpty() || key != lastKey || now - lastAt > 1200) { undo = trim(undo + d); redo = emptyList() }
        lastKey = key; lastAt = now
        doc = n
    }

    /** Bỏ các bước cũ nhất khi lịch sử giữ quá nhiều ảnh lớn. */
    private fun trim(h: List<Doc>): List<Doc> {
        var l = h.takeLast(60)
        fun mb(x: List<Doc>) = x.flatMap { d -> d.layers.flatMap { listOfNotNull(it.pix, it.mask) } }.toSet().sumOf { it.bmp.byteCount.toLong() } / 1_048_576
        val limit = maxSide / 8
        while (l.size > 2 && mb(l) > limit) l = l.drop(1)
        return l
    }

    fun undo() { val d = doc ?: return; val p = undo.lastOrNull() ?: return; undo = undo.dropLast(1); redo = redo + d; doc = p; lastKey = ""; fixSelection() }
    fun redo() { val d = doc ?: return; val p = redo.lastOrNull() ?: return; redo = redo.dropLast(1); undo = undo + d; doc = p; lastKey = ""; fixSelection() }
    private fun fixSelection() { if (doc?.layer(selected) == null) selected = doc?.layers?.let { l -> (l.lastOrNull { it.frame == null && it.region == null } ?: l.lastOrNull())?.id } }

    val current get() = doc?.layer(selected)
    fun editLayer(key: String = "", f: (Layer) -> Layer) { val s = selected ?: return; edit(if (key.isEmpty()) "" else "$key:$s") { it.update(s, f) } }

    fun add(l: Layer) { edit { it.copy(layers = it.layers + l) }; selected = l.id }

    fun addImage(uri: Uri) = work("Thêm ảnh") {
        val d = doc ?: return@work
        val b = withContext(Dispatchers.IO) { Media.load(ctx, uri, maxSide * 3 / 4) }
        val k = min(d.w * .7f / b.width, d.h * .7f / b.height)
        add(Layer("Ảnh ${d.layers.size + 1}", Place(d.w / 2f, d.h / 2f, k), Pix(b)))
    }

    fun addSpec(s: TextSpec, name: String) { val d = doc ?: return; add(Layer(name, Place(d.w / 2f, d.h / 2f), spec = s, em = min(d.w, d.h) * .11f)) }

    fun deleteLayer(lid: String) { edit { d -> if (d.layer(lid)?.frame != null) Frames.clear(d) else d.copy(layers = d.layers.filter { it.id != lid }) }; fixSelection() }
    fun duplicate(lid: String) {
        val d = doc ?: return
        val i = d.layers.indexOfFirst { it.id == lid }; if (i < 0) return
        val c = d.layers[i].let { it.copy(id = newId(), name = it.name + " (bản sao)", locked = false, at = it.at.copy(cx = it.at.cx + d.w * .04f, cy = it.at.cy + d.h * .04f)) }
        edit { it.copy(layers = it.layers.toMutableList().apply { add(i + 1, c) }) }
        selected = c.id
    }
    fun moveLayer(lid: String, up: Boolean) = edit { d ->
        val i = d.layers.indexOfFirst { it.id == lid }; val j = if (up) i + 1 else i - 1
        if (i < 0 || j !in d.layers.indices) d else d.copy(layers = d.layers.toMutableList().apply { add(j, removeAt(i)) })
    }

    /** Layer nào nằm dưới điểm chạm, tính từ trên xuống. */
    fun hit(x: Float, y: Float): Layer? = doc?.layers?.lastOrNull { l ->
        if (!l.visible || l.paint || l.frame != null || l.region != null) return@lastOrNull false
        val n = render.natural(l); val (px, py) = l.at.toLayer(x, y, n.x, n.y)
        val m = if (l.spec != null) l.em * .15f else 0f
        px in -m..n.x + m && py in -m..n.y + m
    }

    // --- cọ, tẩy, xóa vật thể ---

    /** Layer sẽ nhận nét cọ. Vẽ luôn vào một layer vẽ riêng để không đụng ảnh gốc. */
    fun strokeTarget(kind: StrokeKind): Layer? {
        val d = doc ?: return null
        if (kind == StrokeKind.REMOVE) selectPhoto()
        val cur = current
        if (kind == StrokeKind.PAINT) {
            if (cur?.paint == true) return cur
            d.layers.lastOrNull()?.takeIf { it.paint }?.let { selected = it.id; return it }
            val k = min(1f, 2560f / max(d.w, d.h))
            val b = Bitmap.createBitmap(max(1, (d.w * k).roundToInt()), max(1, (d.h * k).roundToInt()), Bitmap.Config.ARGB_8888)
            val l = Layer("Nét vẽ", Place(d.w / 2f, d.h / 2f, 1f / k), Pix(b), paint = true)
            add(l); return l
        }
        val l = cur ?: d.layers.lastOrNull { it.photo }?.also { selected = it.id } ?: return null
        if (l.pix != null) return l
        val spec = l.spec ?: return null
        val b = SpecDraw.get(ctx).render(spec, l.em * l.at.scale)
        val n = render.natural(l)
        val r = l.copy(spec = null, pix = Pix(b), at = l.at.copy(scale = l.at.scale * n.x / b.width))
        edit { it.update(l.id) { r } }
        return r
    }

    private val strokes = Mutex()

    /** Ghi nét vừa vẽ. Các nét vẽ nhanh liên tiếp được xếp hàng, không mất nét nào. */
    fun commitStroke() {
        val s = live ?: return
        if (s.pts.isEmpty()) { live = null; return }
        if (s.kind == StrokeKind.REMOVE) { if (busy != null) { live = null; return }; busy = "Đang xóa vật thể" }
        viewModelScope.launch {
            try {
                strokes.withLock {
                    val l = doc?.layer(s.layerId) ?: return@withLock
                    val p = l.pix ?: return@withLock
                    val r = withContext(Dispatchers.Default) {
                        when (s.kind) {
                            StrokeKind.PAINT -> Ops.paint(p, s) to l.mask
                            StrokeKind.ERASE, StrokeKind.RESTORE -> p to Ops.maskStroke(p, l.mask, s)
                            StrokeKind.REMOVE -> Ops.remove(ctx, p, s) to l.mask
                        }
                    }
                    edit { d -> d.update(l.id) { it.copy(pix = r.first, mask = r.second) } }
                }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { report("Không ghi được nét cọ", e) } finally {
                if (live === s) live = null
                if (s.kind == StrokeKind.REMOVE) busy = null
            }
        }
    }

    private fun maskWork(label: String, none: String = "", f: (Layer, Pix) -> Pix?) {
        val l = current ?: return
        val p = l.pix ?: run { message = "Chọn một lớp ảnh trước đã"; return }
        work(label) {
            val m = withContext(Dispatchers.Default) { f(l, p) }
            if (m == null) message = none else editLayer { it.copy(mask = m) }
        }
    }

    fun cutPerson() = maskWork("Đang tách người", "Không tìm thấy người trong ảnh. Hãy thử Tự tách nền, Đũa thần hoặc Tẩy.") { _, p -> Ops.cutout(ctx, p, true) }
    fun cutSubject() = maskWork("Đang tách nền", "Không thấy vật nào nổi bật trong ảnh. Hãy dùng Đũa thần hoặc Tẩy.") { _, p -> Ops.cutout(ctx, p, false) }

    // --- tự động ---

    /** Chọn lớp ảnh sẽ nhận việc: ảnh đang chọn, ảnh gốc của vùng đang chọn, hoặc ảnh trên cùng. */
    fun selectPhoto(): Layer? { val d = doc ?: return null; val c = current; val l = (c?.region?.let { d.layer(it.from) } ?: c)?.takeIf { it.photo } ?: d.layers.lastOrNull { it.photo && !it.name.startsWith(EXPOSE) } ?: d.layers.lastOrNull { it.photo }; if (l != null) selected = l.id; return l }

    private fun picture(): Pair<Layer, Pix>? { val l = selectPhoto(); val p = l?.pix; if (l == null || p == null) { message = "Hãy mở hoặc thêm một ảnh trước"; return null }; return l to p }

    fun autoTone() { val (l, p) = picture() ?: return; work("Đang tự chỉnh") {
        val t = withContext(Dispatchers.Default) { Brain.use(ctx) { Vision.tone(ctx, it, p.bmp) } }
        edit { d -> d.update(l.id) { it.copy(grade = Tone.put(it.grade, t)) } }
        if (t.isEmpty()) message = "Màu đã ổn, không cần chỉnh gì thêm"
    } }

    /** Làm nét và phóng gấp đôi. Ảnh nền của khung thì cả khung lớn theo để không mất chi tiết vừa có. */
    fun sharpen() { val (l, p) = picture() ?: return
        val (w, h) = Vision.sharpSize(p.bmp.width, p.bmp.height, maxSide)
        work("Đang làm nét. Ảnh lớn có thể mất vài phút.") {
            progress = 0f
            val b = withContext(Dispatchers.Default) { Vision.sharpen(ctx, p.bmp, w, h) { progress = it; !stop } } ?: return@work
            val k = w / p.bmp.width.toFloat()
            edit { d ->
                val grow = if (l.locked && k > 1.01f) min(k, maxSide / max(d.w, d.h).toFloat()).coerceAtLeast(1f) else 1f
                val g = d.copy(w = (d.w * grow).roundToInt(), h = (d.h * grow).roundToInt(), layers = d.layers.map { it.copy(at = it.at.copy(cx = it.at.cx * grow, cy = it.at.cy * grow, scale = it.at.scale * grow)) })
                g.update(l.id) { it.copy(pix = Pix(b), at = it.at.copy(scale = it.at.scale / k)) }
            }
        }
    }

    /** Ảnh trước khi chỉnh mặt, để kéo thanh nhiều lần vẫn tính từ bản đầu. */
    private class Skin(val base: Pix, val last: Pix, val touch: List<Float>, val faces: List<vn.xuong.app.ai.Face>)
    private val skins = HashMap<String, Skin>()
    val touch: List<Float> get() { val l = current; return skins[l?.id]?.takeIf { it.last == l?.pix }?.touch ?: NO_TOUCH }

    fun touchUp(t: List<Float>) { val (l, p) = picture() ?: return; val old = skins[l.id]?.takeIf { it.last == p }; val base = old?.base ?: p
        if (t == (old?.touch ?: NO_TOUCH)) return
        work("Đang chỉnh mặt") {
            val f = old?.faces ?: withContext(Dispatchers.Default) { Brain.use(ctx) { Vision.faces(it, base.bmp) } }
            if (f.isEmpty()) { message = "Không thấy khuôn mặt nào trong ảnh"; return@work }
            val b = if (t == NO_TOUCH) base else withContext(Dispatchers.Default) { Pix(Beauty.apply(base.bmp, f, t)) }
            skins[l.id] = Skin(base, b, t, f); edit { d -> d.update(l.id) { it.copy(pix = b) } }
        }
    }

    // --- khung, chồng phơi, chỉnh theo vùng ---

    fun frame(f: FrameDef?) { if (doc == null) return; work("Đang lồng khung") {
        val d = doc ?: return@work
        val n = withContext(Dispatchers.Default) { if (f == null) Frames.clear(d) else Frames.put(d, f) }
        edit { n }; fixSelection()
    } }

    /** Xong phần chồng phơi thì trả việc về ảnh gốc, để bước chỉnh sau không rơi vào ảnh phơi. */
    fun leaveExposures() { if (exposures.any { it.id == selected }) { selected = null; selectPhoto() } }

    val exposures get() = doc?.layers?.filter { it.name.startsWith(EXPOSE) }.orEmpty()
    /** Còn chồng thêm được mấy ảnh. */
    val exposeLeft get() = MAX_EXPOSE - 1 - exposures.size

    /** Chồng thêm ảnh lên ảnh đang có, như chụp nhiều lần trên một kiểu phim. */
    fun expose(uris: List<Uri>) = work("Đang chồng ảnh") {
        val pics = withContext(Dispatchers.IO) { uris.take(exposeLeft).map { Pix(Media.load(ctx, it, maxSide * 3 / 4)) } }
        for (p in pics) {
            val d = doc ?: return@work; val n = (2..MAX_EXPOSE).first { i -> exposures.none { it.name == "$EXPOSE$i" } }
            val l = Layer("$EXPOSE$n", Place(d.w / 2f, d.h / 2f, max(d.w / p.bmp.width.toFloat(), d.h / p.bmp.height.toFloat())), p, blend = Blend.SCREEN, opacity = .75f)
            // Nằm trên các ảnh nhưng dưới chữ và khung
            val at = d.layers.lastOrNull { it.photo }?.let { d.above(it.id) } ?: 0
            edit { x -> x.copy(layers = x.layers.toMutableList().apply { add(at, l) }) }; selected = l.id
        }
    }

    fun spotsOf(l: Layer?): List<Layer> { val id = l?.region?.from ?: l?.id ?: return emptyList(); return doc?.layers?.filter { it.region?.from == id }.orEmpty() }

    /** Thêm một vùng chỉnh riêng lên ảnh đang chọn. */
    fun addSpot(kind: Region.Kind) { val (l, p) = picture() ?: return; val r = Region(kind, l.id)
        fun put(m: Pix) { val n = (1..99).first { i -> spotsOf(l).none { it.name.startsWith("Vùng $i ") } }
            val s = Layer("Vùng $n · ${kind.label}", l.at, p, mask = m, locked = true, region = r)
            edit { d -> d.copy(layers = d.layers.toMutableList().apply { add(d.above(l.id), s) }) }; selected = s.id }
        when (kind) {
            Region.Kind.ROUND, Region.Kind.BAND -> put(r.mask(p.bmp.width, p.bmp.height))
            Region.Kind.HAND -> put(Pix(Ops.freshMask(p, 0)))
            else -> work("Đang tìm chủ thể") {
                val m = withContext(Dispatchers.Default) { Ops.cutout(ctx, p, false)?.let { if (kind == Region.Kind.BACK) Ops.invert(p, it) else it } }
                if (m == null) message = "Không thấy vật nào nổi bật trong ảnh. Hãy dùng Hình tròn hoặc Tô tay." else put(m)
            }
        }
    }

    fun setRegion(f: (Region) -> Region) = editLayer("region") { l -> val r = l.region?.let(f); val p = l.pix
        if (r == null || p == null || r == l.region) l else l.copy(region = r, mask = if (r.kind.movable) r.mask(p.bmp.width, p.bmp.height) else l.mask) }

    /** Đổi phần trong thành phần ngoài của vùng đang chọn. */
    fun flipRegion() { val l = current ?: return; if (l.region?.kind?.movable == true) setRegion { it.copy(flip = !it.flip) } else invertMask() }

    fun wand(x: Float, y: Float, tol: Float) = maskWork("Đũa thần") { l, p ->
        val (px, py) = l.at.toLayer(x, y, p.bmp.width.toFloat(), p.bmp.height.toFloat())
        if (px < 0 || py < 0 || px >= p.bmp.width || py >= p.bmp.height) l.mask ?: Pix(Ops.freshMask(p)) else Ops.wand(p, l.mask, px, py, tol)
    }
    fun invertMask() = maskWork("Đảo vùng") { l, p -> Ops.invert(p, l.mask) }
    fun clearMask() = editLayer { it.copy(mask = null) }

    /** Giữ người rõ nét, làm mờ nền: tách ảnh thành hai layer. */
    fun portrait() {
        val l = current ?: return
        val p = l.pix ?: run { message = "Chọn một lớp ảnh trước đã"; return }
        work("Làm mờ nền") {
            val m = withContext(Dispatchers.Default) { Ops.cutout(ctx, p, true) }
            if (m == null) { message = "Không tìm thấy người trong ảnh"; return@work }
            edit { d ->
                val i = d.layers.indexOfFirst { it.id == l.id }; val j = d.above(l.id)
                d.copy(layers = d.layers.toMutableList().apply {
                    set(i, l.copy(name = "Nền mờ", fx = l.fx + FxUse("blur", .3f)))
                    add(j, l.copy(id = newId(), name = "Người", mask = m, locked = true))
                })
            }
        }
    }

    // --- lưu ảnh ---

    fun export(png: Boolean) = work("Lưu ảnh") {
        val d = doc ?: return@work
        val mime = if (png) "image/png" else "image/jpeg"
        val uri = withContext(Dispatchers.Default) {
            val b = render.full(if (!png && d.bg == 0) d.copy(bg = Color.WHITE) else d)
            withContext(Dispatchers.IO) {
                Media.publish(ctx, false, "Xuong_${Media.stamp()}.${if (png) "png" else "jpg"}", mime) {
                    check(b.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it)) { "Không nén được ảnh" }
                }
            }
        }
        savedMime = mime; saved = uri
        autosave()
    }

    companion object {
        const val VIEW = 1440
        const val MAX_EXPOSE = 3
        private const val EXPOSE = "Phơi "
        val NO_TOUCH = List(Touch.entries.size) { 0f }
    }
}
