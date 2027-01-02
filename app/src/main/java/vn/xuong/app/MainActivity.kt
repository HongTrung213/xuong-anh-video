package vn.xuong.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Draft
import vn.xuong.app.core.Projects
import vn.xuong.app.photo.Collage
import vn.xuong.app.photo.PhotoVM
import vn.xuong.app.ui.*
import vn.xuong.app.video.VideoVM

enum class Page { HOME, PHOTO, VIDEO }

class MainActivity : ComponentActivity() {
    private val photo: PhotoVM by viewModels()
    private val video: VideoVM by viewModels()
    private var page by mutableStateOf(Page.HOME)
    private var auto by mutableStateOf(emptyList<Uri>())

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        page = when { photo.doc != null -> Page.PHOTO; video.project != null -> Page.VIDEO; else -> Page.HOME }
        if (state == null) receive(intent)
        val store = Projects.get(this)
        setContent {
            XuongTheme {
                var drafts by remember { mutableStateOf(emptyList<Draft>()) }
                var round by remember { mutableIntStateOf(0) }
                LaunchedEffect(page, round) { if (page == Page.HOME) drafts = withContext(Dispatchers.IO) { store.list() } }
                val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { if (it.isNotEmpty()) { page = Page.VIDEO; video.create(it) } }
                val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) { page = Page.PHOTO; photo.openPhoto(it) } }
                val pickAuto = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { auto = it }
                if (auto.isNotEmpty()) AutoSheet(auto, { auto = emptyList() }) { music, mood, len, a -> val u = auto; auto = emptyList(); page = Page.VIDEO; video.autoMake(u, music, mood, len, a) }
                var pics by remember { mutableStateOf(emptyList<Uri>()) }
                val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Collage.MAX)) { if (it.size == 1) { page = Page.PHOTO; photo.openPhoto(it[0]) } else pics = it }
                if (pics.isNotEmpty()) CollageSheet(pics, { pics = emptyList() }) { u, eyes, cells, w, h, gap, c -> pics = emptyList(); page = Page.PHOTO; photo.collage(u, eyes, cells, w, h, gap, c) }
                when (page) {
                    Page.HOME -> Home(drafts,
                        { pickAuto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        { pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        { w, h, c -> page = Page.PHOTO; photo.blank(w, h, c) },
                        { d -> if (d.video) { page = Page.VIDEO; video.openDraft(d.id) } else { page = Page.PHOTO; photo.openDraft(d.id) } },
                        { d -> lifecycleScope.launch { withContext(Dispatchers.IO) { store.delete(d) }; round++ } })
                    Page.PHOTO -> PhotoScreen(photo) { page = Page.HOME }
                    Page.VIDEO -> VideoScreen(video) { page = Page.HOME }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    /** Nhận ảnh hoặc video được chia sẻ từ app khác. Nhiều file cùng lúc thì mở Tự làm video. */
    private fun receive(i: Intent?) {
        @Suppress("DEPRECATION") val all = when (i?.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().filterNotNull()
            else -> return
        }.filter { it.scheme == "content" }.take(60)
        lifecycleScope.launch {
            val got = withContext(Dispatchers.IO) { all.map { it to (runCatching { contentResolver.getType(it) }.getOrNull() ?: i.type ?: "") } }.filter { it.second.startsWith("image/") || it.second.startsWith("video/") }
            val (u, kind) = got.firstOrNull() ?: return@launch
            photo.autosave(); video.autosave(); photo.close(); video.close()
            when {
                got.size > 1 -> { page = Page.HOME; auto = got.map { it.first } }
                kind.startsWith("video/") -> { page = Page.VIDEO; video.create(listOf(u)) }
                else -> { page = Page.PHOTO; photo.openPhoto(u) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        video.stopVoice()
        if (video.exporting == null) video.preview?.pause()
        lifecycleScope.launch(NonCancellable) { photo.autosave(); video.autosave() }
    }
}
