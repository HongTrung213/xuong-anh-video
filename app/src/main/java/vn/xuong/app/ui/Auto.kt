package vn.xuong.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Media
import vn.xuong.app.video.Aspect
import vn.xuong.app.video.Mood

class Job(val icon: ImageVector, val title: String, val note: String, val go: () -> Unit)

/** Danh sách việc máy làm giúp: mỗi dòng nói rõ sẽ xảy ra gì khi bấm. */
@Composable
fun JobList(jobs: List<Job>) = LazyColumn(Modifier.heightIn(max = 336.dp)) {
    items(jobs) { j ->
        Row(Modifier.fillMaxWidth().clickable { j.go() }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Raised, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(j.icon, null, tint = Blush, modifier = Modifier.size(24.dp)) }
            Column(Modifier.padding(start = 16.dp)) { Text(j.title, style = Txt.titleMedium); Text(j.note, color = Dim, style = Txt.bodyMedium) }
        }
    }
}

/** Chọn kiểu, độ dài, khung và nhạc trước khi máy tự dựng [uris]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoSheet(uris: List<Uri>, close: () -> Unit, go: (Uri?, Mood, Long, Aspect) -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel) {
    val ctx = LocalContext.current
    var mood by remember { mutableStateOf(Mood.FUN) }
    var len by remember { mutableLongStateOf(30_000L) }
    var aspect by remember { mutableStateOf(Aspect.TALL) }
    var music by remember { mutableStateOf<Uri?>(null) }
    var none by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) music = it }
    val name = remember(music) { music?.let { Media.nameOf(ctx, it).substringBeforeLast('.') } }
    val small by produceState(emptyList<ImageBitmap>(), uris) { withContext(Dispatchers.IO) { for (u in uris.take(12)) (runCatching {
        if (ctx.contentResolver.getType(u)?.startsWith("image/") == true) Media.load(ctx, u, 160) else android.media.MediaMetadataRetriever().run { try { setDataSource(ctx, u); getScaledFrameAtTime(0, 2, 160, 160) } finally { release() } }
    }.getOrNull())?.let { value = value + it.asImageBitmap() } } }
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetTitle("Tự làm video", "Từ ${uris.size} ảnh và video đã chọn. Máy tự chọn cảnh và ghép, sau đó bạn sửa tiếp được.")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) { items(small) { Image(it, null, Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) } }
        Label("Kiểu"); Chips(Mood.entries, { it.label }, { it == mood }) { mood = it }
        Text(mood.note, color = Dim, style = Txt.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
        Label("Nhạc")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton({ try { pick.launch(arrayOf("audio/*", "application/ogg")); none = false } catch (_: android.content.ActivityNotFoundException) { none = true } }) { Icon(Icons.Outlined.MusicNote, null, Modifier.size(18.dp)); Text(if (music == null) "Chọn bài nhạc" else "Đổi bài", Modifier.padding(start = 8.dp)) }
            if (name != null) { Text(name, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = Txt.bodyMedium); IconBtn(Icons.Outlined.Close, "Bỏ nhạc", tint = Dim) { music = null; if (len == 0L) len = 30_000 } }
        }
        Text(if (none) "Máy này không có ứng dụng chọn file" else if (music == null) "Không chọn nhạc thì giữ tiếng gốc của video." else "Cảnh sẽ được cắt theo nhịp của bài.", color = Dim, style = Txt.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
        Label("Độ dài"); Chips(listOf(15_000L, 30_000L, 60_000L) + if (music != null) listOf(0L) else emptyList(), { if (it == 0L) "Hết bài nhạc" else "${it / 1000} giây" }, { it == len }) { len = it }
        Label("Khung"); Chips(listOf(Aspect.TALL, Aspect.WIDE, Aspect.SQUARE), { it.label }, { it == aspect }) { aspect = it }
        MainButton("Làm video", Modifier.padding(top = 8.dp)) { go(music, mood, len, aspect) }
    }
}
