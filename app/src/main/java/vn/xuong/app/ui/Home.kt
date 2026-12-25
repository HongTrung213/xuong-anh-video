package vn.xuong.app.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import vn.xuong.app.core.Media
import vn.xuong.app.photo.Cell
import vn.xuong.app.photo.Collage
import kotlin.math.roundToInt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Draft
import vn.xuong.app.core.palette

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun Home(drafts: List<Draft>, onAuto: () -> Unit, onVideo: () -> Unit, onPhoto: () -> Unit, onCollage: () -> Unit, onBlank: (Int, Int, Int) -> Unit, onOpen: (Draft) -> Unit, onDelete: (Draft) -> Unit) {
    var blank by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Draft?>(null) }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().background(Ink).systemBarsPadding(), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Text("Xưởng", fontWeight = FontWeight.Black, fontSize = 32.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) }
        item { Entry("Dựng video", "Cắt ghép, nhạc, chữ", Icons.Outlined.Movie, Amber, onVideo) }
        item { Entry("Sửa ảnh", "Lớp, hiệu ứng, xóa nền", Icons.Outlined.Image, Jade, onPhoto) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(onAuto, shape = RoundedCornerShape(18.dp), color = Raised, contentColor = Paper) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AutoFixHigh, null, tint = Amber, modifier = Modifier.size(34.dp))
                    Column(Modifier.padding(start = 14.dp)) { Text("Tự làm video", fontWeight = FontWeight.Black, fontSize = 18.sp); Text("Chọn ảnh, video và nhạc, máy tự chọn cảnh và ghép", color = Dim, fontSize = 13.sp) }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(onCollage, shape = RoundedCornerShape(14.dp), color = Panel) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.GridView, null, tint = Dim); Text("Ghép nhiều ảnh vào một khung", Modifier.padding(start = 12.dp), fontSize = 15.sp) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface({ blank = true }, shape = RoundedCornerShape(14.dp), color = Panel) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.NoteAdd, null, tint = Dim); Text("Thiết kế từ trang trống", Modifier.padding(start = 12.dp), fontSize = 15.sp) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Text("Bản nháp", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 14.dp)) }
        if (drafts.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Những gì bạn đang làm dở sẽ tự lưu ở đây.", color = Dim, fontSize = 14.sp) }
        items(drafts, { it.dir.path }) { d ->
            val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, d.dir.path, d.updated) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(d.thumb.path)?.asImageBitmap() } }
            Column(Modifier.clip(RoundedCornerShape(14.dp)).background(Panel).combinedClickable(onLongClickLabel = "Xóa bản nháp", onLongClick = { ask = d }) { onOpen(d) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Raised)) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (d.video) Icons.Outlined.Movie else Icons.Outlined.Image, if (d.video) "Video" else "Ảnh", tint = if (d.video) Amber else Jade, modifier = Modifier.size(16.dp))
                    Text(ago(System.currentTimeMillis() - d.updated), fontSize = 12.sp, color = Dim, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    IconBtn(Icons.Outlined.Delete, "Xóa bản nháp", tint = Dim) { ask = d }
                }
            }
        }
    }
    ask?.let { d ->
        AlertDialog({ ask = null }, title = { Text("Xóa bản nháp này?") }, text = { Text("Ảnh và video đã lưu trong Thư viện vẫn còn. Bản nháp thì không lấy lại được.") },
            confirmButton = { TextButton({ onDelete(d); ask = null }) { Text("Xóa", color = Alarm) } }, dismissButton = { TextButton({ ask = null }) { Text("Giữ lại") } })
    }
    if (blank) ModalBottomSheet({ blank = false }, containerColor = Panel) {
        val sizes = listOf(Triple("Vuông 1:1", 1440, 1440), Triple("Bài đăng 4:5", 1440, 1800), Triple("Story 9:16", 1080, 1920), Triple("Ảnh bìa 16:9", 1920, 1080), Triple("A4 dọc", 1754, 2480))
        var s by remember { mutableStateOf(sizes[0]) }
        var c by remember { mutableStateOf<Int?>(palette[0]) }
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Trang trống", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Chips(sizes, { it.first }, { it == s }) { s = it }
            Swatches(c, true, "Trong suốt") { c = it }
            Button({ blank = false; onBlank(s.second, s.third, c ?: 0) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { Text("Bắt đầu", fontWeight = FontWeight.Bold) }
        }
    }
}

/** Chọn cách xếp trước khi ghép [uris]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollageSheet(uris: List<Uri>, close: () -> Unit, go: (List<Cell>, Int, Int, Float, Int) -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel) {
    val sizes = listOf(Triple("Vuông 1:1", 1800, 1800), Triple("4:5", 1600, 2000), Triple("9:16", 1080, 1920), Triple("3:4", 1500, 2000), Triple("16:9", 1920, 1080))
    val all = remember(uris) { Collage.layouts(uris.size) }
    var cells by remember(uris) { mutableStateOf(all[0]) }
    var s by remember { mutableStateOf(sizes[1]) }
    var gap by remember { mutableFloatStateOf(.015f) }
    var c by remember { mutableIntStateOf(palette[0]) }
    val ctx = LocalContext.current
    val small by produceState(emptyList<ImageBitmap>(), uris) { value = withContext(Dispatchers.IO) { uris.mapNotNull { u -> runCatching { Media.load(ctx, u, 240).asImageBitmap() }.getOrNull() } } }
    @Composable fun Mini(l: List<Cell>, m: Modifier) = Canvas(m.background(Color(c))) {
        val g = size.minDimension * gap
        l.forEachIndexed { i, q ->
            val x = g + q.x * (size.width - g); val y = g + q.y * (size.height - g); val w = q.w * (size.width - g) - g; val h = q.h * (size.height - g) - g
            val b = small.getOrNull(i)
            if (b == null) drawRect(Line, Offset(x, y), Size(w, h)) else {
                val k = maxOf(w / b.width, h / b.height); val sw = (w / k).toInt().coerceIn(1, b.width); val sh = (h / k).toInt().coerceIn(1, b.height)
                drawImage(b, IntOffset((b.width - sw) / 2, (b.height - sh) / 2), IntSize(sw, sh), IntOffset(x.toInt(), y.toInt()), IntSize(w.toInt() + 1, h.toInt() + 1))
            }
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Ghép ${uris.size} ảnh", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        Mini(cells, Modifier.height(230.dp).aspectRatio(s.second / s.third.toFloat()))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            itemsIndexed(all) { i, l -> Mini(l, Modifier.height(64.dp).aspectRatio(s.second / s.third.toFloat()).border(if (l === cells) 3.dp else 1.dp, if (l === cells) Amber else Line).semantics { contentDescription = "Kiểu xếp ${i + 1}" }.clickable { cells = l }) }
        }
        Chips(sizes, { it.first }, { it == s }) { s = it }
        Slide("Khe hở", gap, 0f.. .06f, .015f, { "${(it * 1000).roundToInt()}" }) { gap = it }
        Swatches(c) { c = it ?: c }
        Button({ go(cells, s.second, s.third, gap, c) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { Text("Ghép", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun Entry(title: String, sub: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Surface(onClick, shape = RoundedCornerShape(18.dp), color = color) {
        Column(Modifier.fillMaxWidth().height(148.dp).padding(16.dp)) {
            Icon(icon, null, tint = Ink, modifier = Modifier.size(34.dp))
            Spacer(Modifier.weight(1f))
            Text(title, color = Ink, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Text(sub, color = Ink.copy(alpha = .75f), fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** Khoảng thời gian đã qua, luôn bằng tiếng Việt dù máy đang đặt ngôn ngữ khác. */
fun ago(ms: Long): String {
    val m = ms / 60_000
    return when { m < 1 -> "Vừa xong"; m < 60 -> "$m phút trước"; m < 1440 -> "${m / 60} giờ trước"; else -> "${m / 1440} ngày trước" }
}
