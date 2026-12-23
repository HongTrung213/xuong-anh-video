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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Media
import vn.xuong.app.core.Projects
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
        project = p; clipId = null; overlayId = null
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
        val live = withContext(Dispatchers.IO) { p.clips.filter { c -> runCatching { ctx.contentResolver.openFileDescriptor(Uri.parse(c.uri), "r")?.use { true } }.getOrNull() == true } }
        val lost = p.clips.size - live.size
        if (live.isEmpty()) { message = "Các video gốc của bản nháp này đã bị xóa khỏi máy"; return@work }
        begin(pid, p.copy(clips = live))
        if (lost > 0) message = "$lost clip đã bị xóa khỏi máy nên được bỏ ra khỏi bản nháp"
    } }

    fun close() {
        preview?.release(); preview = null; project = null; undo = emptyList(); redo = emptyList(); saved = null
        thumbs.clear(); asked.evictAll()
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
    private fun clean(p: Project): Project {
        val d = p.durMs
        if (d <= 0 || p.overlays.none { it.endMs > d }) return p
        return p.copy(overlays = p.overlays.map { o -> if (o.endMs <= d) o else { val s = min(o.startMs, max(0, d - 500)); o.copy(startMs = s, endMs = d) } })
    }

    private fun set(p: Project) {
        project = p; preview?.setProject(p)
        if (p.clips.none { it.id == clipId }) clipId = null
        if (p.overlays.none { it.id == overlayId }) overlayId = null
    }

    fun undo() { val p = project ?: return; val u = undo.lastOrNull() ?: return; undo = undo.dropLast(1); redo = redo + p; lastKey = ""; set(u) }
    fun redo() { val p = project ?: return; val u = redo.lastOrNull() ?: return; redo = redo.dropLast(1); undo = undo + p; lastKey = ""; set(u) }

    val clip get() = project?.clips?.find { it.id == clipId }
    val overlay get() = project?.overlays?.find { it.id == overlayId }
    /** Clip đang chọn, hoặc clip dưới vạch phát nếu chưa chọn gì. */
    fun target(): Clip? = clip ?: project?.let { p -> p.clips.getOrNull(p.indexAt(preview?.positionMs ?: 0)) }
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
        val n = project?.split(t)
        if (n == null) message = "Đưa vạch phát vào giữa clip rồi bấm Tách" else { edit { n }; clipId = null }
    }

    fun deleteSelected() {
        overlayId?.let { o -> edit { p -> p.copy(overlays = p.overlays.filter { it.id != o }) }; return }
        val c = clip ?: return
        if (project!!.clips.size == 1) { message = "Video cần ít nhất một clip"; return }
        edit { p -> p.copy(clips = p.clips.filter { it.id != c.id }) }
    }

    fun duplicateSelected() {
        overlay?.let { o -> val c = o.copy(id = newId(), cy = min(.95f, o.cy + .08f)); edit { it.copy(overlays = it.overlays + c) }; overlayId = c.id; return }
        val c = clip ?: return
        edit { p -> p.copy(clips = p.clips.toMutableList().apply { add(indexOfFirst { it.id == c.id } + 1, c.copy(id = newId(), trans = null)) }) }
    }

    private fun place(o: Overlay) {
        val p = project ?: return
        // Kim đang ở sát cuối video thì lùi lại, để phần thêm vào đủ dài và thấy được ngay trên khung xem.
        val at = preview?.positionMs ?: 0
        val t = if (p.durMs - at < 1500) max(0, p.durMs - 3000) else at
        if (t != at) preview?.seek(t)
        val n = o.copy(startMs = t, endMs = min(p.durMs, t + 3000))
        edit { it.copy(overlays = it.overlays + n) }
        clipId = null; overlayId = n.id
    }

    fun addText(s: TextSpec, size: Float = .1f, cy: Float = .5f) = place(Overlay(spec = s, size = size, cy = cy))
    fun addImage(uri: Uri) = work("Thêm ảnh") { val f = withContext(Dispatchers.IO) { importImage(uri).first }; place(Overlay(image = Uri.fromFile(f).toString(), size = .14f)) }

    fun setMusic(uri: Uri) = work("Thêm nhạc") {
        val t = withContext(Dispatchers.IO) { val k = Media.keep(ctx, uri, dir()); Track(k.toString(), Media.nameOf(ctx, uri).substringBeforeLast('.'), Probe.audioMs(ctx, k)) }
        if (t.srcMs <= 0) message = "File này không có âm thanh" else edit { it.copy(music = t) }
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
