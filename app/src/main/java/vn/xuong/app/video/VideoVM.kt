package vn.xuong.app.video

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Flow
import vn.xuong.app.core.Media
import vn.xuong.app.core.Projects
import vn.xuong.app.core.Route
import vn.xuong.app.core.Sketch
import vn.xuong.app.core.TextSpec
import vn.xuong.app.core.writeSafely
import vn.xuong.app.photo.newId
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object Probe {
    fun video(ctx: Context, uri: Uri): Clip = MediaMetadataRetriever().run {
        try {
            setDataSource(ctx, uri)
            fun n(k: Int) = extractMetadata(k)?.toLongOrNull() ?: 0
            val ms = n(MediaMetadataRetriever.METADATA_KEY_DURATION)
            var w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); var h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            if (n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L) { val t = w; w = h; h = t }
            require(ms > 0 && w > 0 && h > 0) { "File không có hình" }
            Clip(uri.toString(), false, ms, w, h, extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
        } finally { release() }
    }

    fun audioMs(ctx: Context, uri: Uri): Long = MediaMetadataRetriever().run {
        try { setDataSource(ctx, uri); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } finally { release() }
    }
}

class VideoVM(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val store = Projects.get(app)

    var id = newId(); private set
    var project by mutableStateOf<Project?>(null); private set
    var preview: Preview? = null; private set
    var clipId by mutableStateOf<String?>(null)
    var overlayId by mutableStateOf<String?>(null)
    var pipId by mutableStateOf<String?>(null)
    var soundId by mutableStateOf<String?>(null)
    val nothingPicked get() = clipId == null && overlayId == null && pipId == null && soundId == null

    /** Mỗi lúc chỉ chọn một thứ; gọi không tham số để bỏ chọn. */
    fun pick(clip: String? = null, overlay: String? = null, pip: String? = null, sound: String? = null) { draw = null; clipId = clip; overlayId = overlay; pipId = pip; soundId = sound }

    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    var exporting by mutableStateOf<Float?>(null); private set
    var saved by mutableStateOf<Uri?>(null)
    private var exportJob: Job? = null
    private var undo by mutableStateOf(listOf<Project>())
    private var redo by mutableStateOf(listOf<Project>())
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    private var lastKey = ""
    private var lastAt = 0L
    private val saving = Mutex()

    val thumbs = mutableStateMapOf<String, ImageBitmap>()
    private val asked = LruCache<String, Boolean>(400)
    private val thumbThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var reader: Pair<String, MediaMetadataRetriever>? = null

    private fun report(what: String, e: Throwable) {
        Log.e("Xuong", what, e)
        message = "$what. ${e.message ?: e.javaClass.simpleName}"
    }

    private fun work(label: String, f: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch { try { f() } catch (e: CancellationException) { throw e } catch (e: Throwable) { report("$label không thành công", e) } finally { busy = null } }
    }

    private fun begin(pid: String, p: Project) {
        id = pid; undo = emptyList(); redo = emptyList(); lastKey = ""
        preview = Preview(ctx) { message = it }
        project = p; pick()
        preview?.setProject(p)
    }

    private fun dir() = store.dir(true, id)

    private suspend fun read(uris: List<Uri>): List<Clip> = withContext(Dispatchers.IO) {
        val bad = ArrayList<String>()
        val ok = uris.mapNotNull { u ->
            try {
                if (ctx.contentResolver.getType(u)?.startsWith("image/") == true) {
                    val (f, b) = importImage(u)
                    Clip(Uri.fromFile(f).toString(), true, 3000, b.width, b.height)
                } else Probe.video(ctx, Media.keep(ctx, u, dir()))
            } catch (e: Exception) { Log.e("Xuong", "import $u", e); bad += Media.nameOf(ctx, u); null }
        }
        if (bad.isNotEmpty()) withContext(Dispatchers.Main) { message = "Không đọc được: ${bad.joinToString()}" }
        ok
    }

    private fun importImage(u: Uri): Pair<File, Bitmap> {
        val b = Media.load(ctx, u, 2160)
        val f = File(dir(), "img_${newId()}." + if (b.hasAlpha()) "png" else "jpg")
        f.writeSafely { b.compress(if (b.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 94, it) }
        return f to b
    }

    fun create(uris: List<Uri>) { close(); id = newId(); work("Mở video") { val c = read(uris); if (c.isNotEmpty()) begin(id, Project(clips = c)) } }

    fun openDraft(pid: String) { close(); id = pid; work("Mở bản nháp") {
        val p = withContext(Dispatchers.IO) { store.loadVideo(pid) }
        val ok = withContext(Dispatchers.IO) { (p.clips.map { it.uri } + p.pips.map { it.clip.uri } + p.sounds.map { it.uri }).toSet().filter { u -> runCatching { ctx.contentResolver.openFileDescriptor(Uri.parse(u), "r")?.use { true } }.getOrNull() == true } }
        val live = p.clips.filter { it.uri in ok }; val pips = p.pips.filter { it.clip.uri in ok }; val sounds = p.sounds.filter { it.uri in ok }
        val lost = p.clips.size - live.size + p.pips.size - pips.size + p.sounds.size - sounds.size
        if (live.isEmpty()) { message = "Các video gốc của bản nháp này đã bị xóa khỏi máy"; return@work }
        begin(pid, p.copy(clips = live, pips = pips, sounds = sounds).settled())
        if (lost > 0) message = "$lost video hoặc bài nhạc đã bị xóa khỏi máy nên được bỏ ra khỏi bản nháp"
    } }

    fun close() {
        stopVoice(false); draw = null
        preview?.release(); preview = null; project = null; undo = emptyList(); redo = emptyList(); saved = null
        thumbs.clear(); asked.evictAll(); waves.clear()
        viewModelScope.launch(thumbThread) { reader?.second?.release(); reader = null }
    }

    override fun onCleared() { preview?.release(); thumbThread.close() }

    suspend fun autosave() {
        val p = project ?: return
        val i = id
        try { saving.withLock { withContext(Dispatchers.IO) {
            store.saveVideo(i, p)
            p.clips.firstOrNull()?.let { frameOf(it, it.inMs, 360) }?.let { store.saveThumb(store.dir(true, i), it) }
        } } } catch (e: CancellationException) { throw e } catch (e: Throwable) { report("Không lưu được bản nháp", e) }
    }

    fun edit(key: String = "", f: (Project) -> Project) {
        val p = project ?: return
        val now = System.currentTimeMillis()
        val n = clean(f(p))
        if (n == p) return
        if (key.isEmpty() || key != lastKey || now - lastAt > 1200) { undo = (undo + p).takeLast(100); redo = emptyList() }
        lastKey = key; lastAt = now
        set(n)
    }

    /** Lớp phủ không được nằm ngoài video. */
    private fun clean(q: Project): Project {
        val p = q.settled(pipId ?: soundId)
        val d = p.durMs
        if (d <= 0 || p.overlays.none { it.endMs > d }) return p
        return p.copy(overlays = p.overlays.map { o -> if (o.endMs <= d) o else { val s = min(o.startMs, max(0, d - 500)); o.copy(startMs = s, endMs = d) } })
    }

    private fun set(p: Project) {
        project = p; preview?.setProject(p)
        if (p.clips.none { it.id == clipId }) clipId = null
        if (p.overlays.none { it.id == overlayId }) overlayId = null
        if (p.pips.none { it.id == pipId }) pipId = null
        if (p.sounds.none { it.id == soundId }) soundId = null
    }

    fun undo() { val p = project ?: return; val u = undo.lastOrNull() ?: return; undo = undo.dropLast(1); redo = redo + p; lastKey = ""; set(u) }
    fun redo() { val p = project ?: return; val u = redo.lastOrNull() ?: return; redo = redo.dropLast(1); undo = undo + p; lastKey = ""; set(u) }

    val clip get() = project?.clips?.find { it.id == clipId }
    val overlay get() = project?.overlays?.find { it.id == overlayId }
    val pip get() = project?.pips?.find { it.id == pipId }
    val sound get() = project?.sounds?.find { it.id == soundId }
    fun editPip(key: String = "", f: (Pip) -> Pip) { val o = pip ?: return; edit(if (key.isEmpty()) "" else "$key:${o.id}") { it.updatePip(o.id, f) } }
    fun editSound(key: String = "", f: (Sound) -> Sound) { val o = sound ?: return; edit(if (key.isEmpty()) "" else "$key:${o.id}") { it.updateSound(o.id, f) } }
    /** Clip đang chọn ở hàng chính hoặc hàng chồng, hoặc clip dưới vạch phát nếu chưa chọn gì. */
    fun target(): Clip? = clip ?: pip?.clip ?: project?.let { p -> p.clips.getOrNull(p.indexAt(preview?.positionMs ?: 0)) }
    fun editClip(key: String = "", f: (Clip) -> Clip) { val c = target() ?: return; edit(if (key.isEmpty()) "" else "$key:${c.id}") { it.update(c.id, f) } }
    fun editOverlay(key: String = "", f: (Overlay) -> Overlay) { val o = overlay ?: return; edit(if (key.isEmpty()) "" else "$key:${o.id}") { it.updateOverlay(o.id, f) } }

    fun addClips(uris: List<Uri>) = work("Thêm clip") {
        val c = read(uris)
        val p = project ?: return@work
        val at = if (p.clips.isEmpty()) 0 else p.indexAt(preview?.positionMs ?: 0) + 1
        if (c.isNotEmpty()) edit { it.copy(clips = it.clips.toMutableList().apply { addAll(at, c) }) }
    }

    fun split() {
        val t = preview?.positionMs ?: return
        val p = project ?: return
        val m = Project.MIN
        val q = pip; val s = sound
        val n = when {
            q != null -> { val d = t - q.startMs
                if (d < m || q.clip.durMs - d < m) null else { val cut = q.clip.inMs + (d * q.clip.speed).toLong()
                    p.copy(pips = p.pips.flatMap { if (it.id == q.id) listOf(q.copy(clip = q.clip.copy(outMs = cut)), q.copy(clip = q.clip.copy(inMs = cut, id = newId()), startMs = t)) else listOf(it) }) } }
            s != null && s.loop -> { message = "Đoạn này đang lặp lại. Tắt Lặp lại rồi hãy tách."; return }
            s != null -> { val d = t - s.startMs
                if (d < m || s.onceMs - d < m) null else { val cut = s.inMs + (d * s.speed).toLong()
                    p.copy(sounds = p.sounds.flatMap { if (it.id == s.id) listOf(s.copy(outMs = cut), s.copy(inMs = cut, startMs = t, id = newId())) else listOf(it) }) } }
            else -> p.split(t)
        }
        if (n == null) message = "Đưa vạch phát vào giữa đoạn cần cắt rồi bấm Tách" else { pick(); edit { n } }
    }

    fun deleteSelected() {
        overlayId?.let { o -> edit { p -> p.copy(overlays = p.overlays.filter { it.id != o }) }; return }
        pipId?.let { o -> edit { p -> p.copy(pips = p.pips.filter { it.id != o }) }; return }
        soundId?.let { o -> edit { p -> p.copy(sounds = p.sounds.filter { it.id != o }) }; return }
        val c = clip ?: return
        if (project!!.clips.size == 1) { message = "Video cần ít nhất một clip"; return }
        edit { p -> p.copy(clips = p.clips.filter { it.id != c.id }) }
    }

    fun duplicateSelected() {
        overlay?.let { o -> val c = o.copy(id = newId(), cy = min(.95f, o.cy + .08f)); edit { it.copy(overlays = it.overlays + c) }; overlayId = c.id; return }
        pip?.let { o -> if (!room(project!!.pips, o.startMs, o.clip.durMs, Project.MAX_PIPS, "video chồng")) return
            val c = o.copy(clip = o.clip.copy(id = newId()), cx = min(.9f, o.cx + .08f), cy = min(.9f, o.cy + .08f)); pick(pip = c.id); edit { it.copy(pips = it.pips + c) }; pipId = c.id; return }
        sound?.let { o -> if (!room(project!!.sounds, o.startMs, o.len(project!!.durMs), Project.MAX_SOUNDS, "âm thanh")) return
            val c = o.copy(id = newId()); pick(sound = c.id); edit { it.copy(sounds = it.sounds + c) }; soundId = c.id; return }
        val c = clip ?: return
        edit { p -> p.copy(clips = p.clips.toMutableList().apply { add(indexOfFirst { it.id == c.id } + 1, c.copy(id = newId(), trans = null)) }) }
    }

    /** Còn hàng nào trống ở khoảng này không; hết chỗ thì báo cho người dùng. */
    private fun room(list: List<Bar>, start: Long, len: Long, max: Int, what: String): Boolean {
        val total = project?.durMs ?: 0
        val busy = list.filter { start < it.startMs + it.len(total) && it.startMs < start + len }.map { it.lane }.toSet().size
        if (busy >= max) message = "Đoạn này đã có đủ $max hàng $what. Hãy dời hoặc xóa bớt một đoạn."
        return busy < max
    }

    /** Thời điểm đặt phần thêm mới: tại vạch phát, nhưng lùi lại nếu vạch đang ở sát cuối video. */
    private fun spot(): Long {
        val p = project ?: return 0
        val at = preview?.positionMs ?: 0
        val t = if (p.durMs - at < 1500) max(0, p.durMs - 3000) else at
        if (t != at) preview?.seek(t)
        return t
    }

    fun addPips(uris: List<Uri>) = work("Thêm video chồng") {
        for (c in read(uris)) {
            val t = spot(); val p = project ?: return@work
            if (!room(p.pips, t, c.durMs, Project.MAX_PIPS, "video chồng")) break
            // Hình thêm sau lệch dần sang phải và xuống dưới để không che hẳn hình trước
            val step = p.pips.count { t in it.startMs until it.endMs } * .12f
            val q = Pip(c, t, (p.pips.maxOfOrNull { it.lane } ?: -1) + 1, cx = .5f + step, cy = .5f + step)
            // Có sẵn chỗ ở hàng thấp hơn thì dùng luôn, chỉ mở hàng mới khi cần
            val low = (0 until q.lane).firstOrNull { l -> p.pips.none { it.lane == l && t < it.endMs && it.startMs < t + c.durMs } }
            pick(pip = q.id); edit { it.copy(pips = it.pips + if (low != null) q.copy(lane = low) else q) }; pipId = q.id
        }
    }

    /** Chuyển clip đang chọn từ hàng chính lên thành video chồng, giữ nguyên thời điểm. */
    fun liftClip() {
        val p = project ?: return; val c = clip ?: return
        if (p.clips.size == 1) { message = "Hàng chính cần ít nhất một clip. Hãy thêm clip khác trước."; return }
        val i = p.clips.indexOf(c); val left = p.durMs - c.durMs
        val t = min(p.startOf(i), max(0, left - 500))
        if (!room(p.pips, t, c.durMs, Project.MAX_PIPS, "video chồng")) return
        pick(pip = c.id)
        edit { it.copy(clips = it.clips - c, pips = it.pips + Pip(c.copy(trans = null), t, 0)) }
        pipId = c.id; preview?.seek(t)
    }

    private fun place(o: Overlay) {
        val p = project ?: return
        val t = spot()
        val n = o.copy(startMs = t, endMs = min(p.durMs, t + 3000))
        edit { it.copy(overlays = it.overlays + n) }
        pick(overlay = n.id)
    }

    // --- nét vẽ tay ---

    enum class Draw { TEXT, ROUTE }
    /** Đang chờ người dùng vẽ nét trên khung xem: nét cho chữ nằm theo hay nét cho cả khối di chuyển. */
    var draw by mutableStateOf<Draw?>(null)
    /** Mở bảng chữ ngay ở thẻ Theo nét. */
    var openPath = false

    /** Nhận nét vừa vẽ, tọa độ theo pixel của khung xem rộng [w] cao [h]. */
    fun finishDraw(raw: List<Float>, w: Float, h: Float) {
        val kind = draw ?: return
        val short = min(w, h)
        val p = Sketch.clean(raw, short * .12f)
        if (p == null) { message = "Nét hơi ngắn. Hãy kéo một nét dài hơn trên khung hình."; return }
        draw = null
        if (kind == Draw.TEXT) {
            val (cx, cy, _) = Sketch.center(p)
            editOverlay { o ->
                val s = o.spec ?: return@editOverlay o
                // Vẽ nét trong video là để chữ chạy, nên bật chạy luôn nếu chưa chọn kiểu nào
                val f = if (s.flow == Flow.STILL) s.copy(flow = Flow.RUN, lap = Flow.RUN.lap) else s
                o.copy(cx = cx / w, cy = cy / h, rot = 0f, spec = f.copy(path = Sketch.center(p, 1 / (o.size * short)).third))
            }
        }
        else {
            val pts = p.mapIndexed { i, v -> (v - p[i % 2]) / short }
            editOverlay { it.copy(cx = p[0] / w, cy = p[1] / h, route = (it.route ?: Route(pts)).copy(pts = pts)) }
            editPip { it.copy(cx = p[0] / w, cy = p[1] / h, route = (it.route ?: Route(pts)).copy(pts = pts)) }
        }
        replay()
    }

    /** Phát lại từ lúc đoạn đang chọn xuất hiện để thấy ngay chuyển động. */
    fun replay() { val t = overlay?.startMs ?: pip?.startMs ?: return; preview?.let { it.seek(t); it.play() } }

    // --- thu âm ---

    var voice by mutableStateOf<Voice?>(null); private set
    private var voiceAt = 0L

    fun startVoice() {
        val pv = preview ?: return
        if (voice != null) return
        voiceAt = if (pv.positionMs > (project?.durMs ?: 0) - 500) 0 else pv.positionMs
        try { voice = Voice(ctx, File(dir(), "voice_${newId()}.m4a")) } catch (e: Throwable) { report("Không mở được micro", e); return }
        // Tắt tiếng lúc thu để loa không lọt vào micro
        pv.muted = true; pv.seek(voiceAt); pv.play()
    }

    fun stopVoice(keep: Boolean = true) {
        val v = voice ?: return
        voice = null
        preview?.let { it.pause(); it.muted = false }
        val f = v.stop()
        if (!keep) { f?.delete(); return }
        val ms = f?.let { runCatching { Probe.audioMs(ctx, Uri.fromFile(it)) }.getOrDefault(0) } ?: 0
        if (f == null || ms < 200) { message = "Đoạn thu quá ngắn"; return }
        val n = (project?.sounds?.count { it.name.startsWith("Giọng đọc") } ?: 0) + 1
        put(Sound(Uri.fromFile(f).toString(), "Giọng đọc $n", ms, startMs = voiceAt))
        preview?.seek(voiceAt)
    }

    // --- dừng hình ---

    /** Chèn ảnh của khung hình dưới vạch phát thành một clip đứng yên 2 giây. */
    fun freeze() = work("Dừng hình") {
        val p = project ?: return@work; val at = preview?.positionMs ?: return@work
        preview?.pause()
        val i = p.indexAt(at.coerceAtMost(p.durMs - 1)); val c = p.clips[i]; val local = (at - p.startOf(i)).coerceIn(0, c.durMs - 1)
        val still = if (c.image) c.copy(id = newId(), trans = null) else withContext(Dispatchers.IO) {
            val b = MediaMetadataRetriever().run { try { setDataSource(ctx, Uri.parse(c.uri)); getFrameAtTime((c.inMs + (local * c.speed).toLong()) * 1000, MediaMetadataRetriever.OPTION_CLOSEST) } finally { release() } } ?: error("Không đọc được khung hình này")
            val f = File(dir(), "img_${newId()}.jpg"); f.writeSafely { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            c.copy(uri = Uri.fromFile(f).toString(), image = true, srcMs = 2000, w = b.width, h = b.height, audio = false, inMs = 0, outMs = 2000, speed = 1f, volume = 1f, trans = null, id = newId())
        }
        edit { q ->
            val s = q.split(at)
            val base = s ?: q
            val to = if (s != null) i + 1 else if (local < c.durMs / 2) i else i + 1
            base.copy(clips = base.clips.toMutableList().apply { add(to, still) })
        }
        pick(clip = still.id)
        project?.let { q -> preview?.seek(q.startOf(q.clips.indexOfFirst { it.id == still.id })) }
    }

    fun addText(s: TextSpec, size: Float = .1f, cy: Float = .5f) = place(Overlay(spec = s, size = size, cy = cy))

    fun addSound(uri: Uri) = work("Thêm âm thanh") {
        val (k, ms) = withContext(Dispatchers.IO) { val k = Media.keep(ctx, uri, dir()); k to Probe.audioMs(ctx, k) }
        if (ms <= 0) { message = "File này không có âm thanh"; return@work }
        val name = Media.nameOf(ctx, uri).substringBeforeLast('.')
        val p = project ?: return@work
        // Bài dài đầu tiên thường là nhạc nền: trải từ đầu tới hết video, nhỏ hơn tiếng clip
        val s = if (p.sounds.isEmpty() && ms > 20_000) Sound(k.toString(), name, ms, volume = .6f, fade = true, loop = true)
        else Sound(k.toString(), name, ms, startMs = spot())
        put(s)
    }

    private fun put(s: Sound) {
        val p = project ?: return
        if (!room(p.sounds, s.startMs, s.len(p.durMs), Project.MAX_SOUNDS, "âm thanh")) return
        pick(sound = s.id); edit { it.copy(sounds = it.sounds + s) }; soundId = s.id
    }

    /** Tách tiếng của clip đang chọn xuống một hàng âm thanh, clip gốc thành tắt tiếng. */
    fun detachAudio() {
        val p = project ?: return; val c = clip ?: pip?.clip ?: return
        val start = pip?.startMs ?: p.startOf(p.clips.indexOf(c))
        val s = Sound(c.uri, "Tiếng của clip", c.srcMs, c.inMs, c.outMs, start, speed = c.speed, volume = if (c.volume > 0) c.volume else 1f)
        if (!room(p.sounds, start, s.onceMs, Project.MAX_SOUNDS, "âm thanh")) return
        pick(sound = s.id); edit { it.update(c.id) { x -> x.copy(volume = 0f) }.copy(sounds = it.sounds + s) }; soundId = s.id
    }

    // --- dạng sóng ---

    val waves = mutableStateMapOf<String, FloatArray>()
    private val waveLock = Mutex()
    fun askWave(uri: String) {
        if (waves.containsKey(uri)) return
        waves[uri] = FloatArray(0)
        viewModelScope.launch(Dispatchers.IO) {
            // Nhường bộ giải mã cho phần xem trước mở xong đã, rồi đọc lần lượt từng file
            var w: FloatArray? = null
            for (n in 1..3) {
                delay(1500L * n)
                if (project == null) return@launch
                w = waveLock.withLock { runCatching { Wave.read(ctx, Uri.parse(uri)) }.onFailure { Log.w("Xuong", "wave", it) }.getOrNull() }
                if (w != null) break
            }
            w ?: return@launch
            withContext(Dispatchers.Main) { if (project != null) waves[uri] = w }
        }
    }

    // --- ảnh nhỏ trên dòng thời gian ---

    private fun frameOf(c: Clip, ms: Long, h: Int): Bitmap? {
        if (c.image) return Media.load(ctx, Uri.parse(c.uri), h * 2)
        return MediaMetadataRetriever().run { try { setDataSource(ctx, Uri.parse(c.uri)); scaled(this, c, ms, h) } finally { release() } }
    }

    private fun scaled(r: MediaMetadataRetriever, c: Clip, ms: Long, h: Int): Bitmap? {
        val k = h.toFloat() / min(c.w, c.h)
        return r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, max(2, (c.w * k).roundToInt()), max(2, (c.h * k).roundToInt()))
    }

    fun thumbKey(c: Clip, ms: Long) = if (c.image) c.uri else "${c.uri}@${ms / THUMB_STEP}"

    fun askThumb(c: Clip, ms: Long) {
        val key = thumbKey(c, ms)
        if (asked[key] != null) return
        asked.put(key, true)
        viewModelScope.launch(thumbThread) {
            val b = runCatching {
                if (c.image) Media.load(ctx, Uri.parse(c.uri), 200) else {
                    if (reader?.first != c.uri) { reader?.second?.release(); reader = c.uri to MediaMetadataRetriever().apply { setDataSource(ctx, Uri.parse(c.uri)) } }
                    scaled(reader!!.second, c, ms / THUMB_STEP * THUMB_STEP, 110)
                }
            }.getOrNull() ?: return@launch
            withContext(Dispatchers.Main) { if (project != null) { if (thumbs.size > 300) thumbs.clear(); thumbs[key] = b.asImageBitmap() } }
        }
    }

    // --- xuất ---

    fun export(o: Exporter.Options) {
        val p = project ?: return
        if (exporting != null) return
        preview?.pause()
        exporting = 0f
        exportJob = viewModelScope.launch {
            try { autosave(); saved = Exporter.export(ctx, p, o) { exporting = it } } catch (_: CancellationException) { message = "Đã hủy xuất video" } catch (e: Throwable) { report("Xuất video không thành công", e) } finally { exporting = null }
        }
    }
    fun cancelExport() { exportJob?.cancel() }

    companion object { const val THUMB_STEP = 2000L }
}
