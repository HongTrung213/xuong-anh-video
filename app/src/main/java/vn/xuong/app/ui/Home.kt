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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.xuong.app.core.Draft
import vn.xuong.app.core.palette

private enum class Show(val label: String) { ALL("Tất cả"), VIDEO("Video"), PHOTO("Ảnh") }

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun Home(drafts: List<Draft>, onAuto: () -> Unit, onVideo: () -> Unit, onPhoto: () -> Unit, onCollage: () -> Unit, onBlank: (Int, Int, Int) -> Unit, onOpen: (Draft) -> Unit, onDelete: (Draft) -> Unit) {
    var blank by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Draft?>(null) }
    var show by rememberSaveable { mutableStateOf(Show.ALL) }
    val mixed = drafts.any { it.video } && drafts.any { !it.video }
    val seen = if (!mixed || show == Show.ALL) drafts else drafts.filter { it.video == (show == Show.VIDEO) }
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(GridCells.Adaptive(136.dp), Modifier.fillMaxSize().background(Ink), contentPadding = PaddingValues(16.dp) + WindowInsets.systemBars.asPaddingValues(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = full) { Text("Xưởng", style = Txt.headlineLarge, modifier = Modifier.padding(vertical = 4.dp).semantics { heading() }) }
        item(span = full) { Hero(onAuto) }
        item { Entry("Dựng video", "Cắt ghép, nhạc, chữ", Icons.Outlined.Movie, Sky, onVideo) }
        item { Entry("Sửa ảnh", "Màu, lớp, tách nền", Icons.Outlined.Image, Violet, onPhoto) }
        item { Entry("Ghép ảnh", "Nhiều ảnh một khung", Icons.Outlined.GridView, Cyan, onCollage) }
        item { Entry("Trang trống", "Tự thiết kế từ đầu", Icons.Outlined.NoteAdd, Dim) { blank = true } }
        item(span = full) { Text("Bản nháp", style = Txt.titleLarge, modifier = Modifier.padding(top = 20.dp).semantics { heading() }) }
        if (mixed) item(span = full) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Show.entries.forEach { Chip(it.label, it == show) { show = it } } } }
        if (drafts.isEmpty()) item(span = full) {
            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, null, tint = Dim); Text("Chưa có bản nháp. Mở một ảnh hoặc video, việc làm dở sẽ tự lưu ở đây.", color = Dim, style = Txt.bodyMedium, modifier = Modifier.padding(start = 16.dp))
            }
        }
        items(seen, { it.dir.path }) { d ->
            val img by produceState<ImageBitmap?>(null, d.dir.path, d.updated) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(d.thumb.path)?.asImageBitmap() } }
            val kind = if (d.video) "Video" else "Ảnh"
            Column(Modifier.animateItem().clip(RoundedCornerShape(16.dp)).background(Panel).combinedClickable(onClickLabel = "Mở bản nháp", onLongClickLabel = "Xóa bản nháp", onLongClick = { ask = d }) { onOpen(d) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Raised)) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (d.video) Icons.Outlined.Movie else Icons.Outlined.Image, null, tint = if (d.video) Sky else Violet, modifier = Modifier.size(16.dp)); Text(kind, style = Txt.labelLarge, modifier = Modifier.padding(start = 6.dp)) }
                        Text(ago(System.currentTimeMillis() - d.updated), style = Txt.labelMedium, color = Dim, maxLines = 1)
                    }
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
            SheetTitle("Trang trống", "Chọn khổ và màu nền. Khổ vẫn đổi được sau bằng Cắt xoay.")
            Chips(sizes, { it.first }, { it == s }) { s = it }
            Swatches(c, true, "Trong suốt") { c = it }
            MainButton("Bắt đầu") { blank = false; onBlank(s.second, s.third, c ?: 0) }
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
        SheetTitle("Ghép ${uris.size} ảnh")
        Mini(cells, Modifier.height(230.dp).aspectRatio(s.second / s.third.toFloat()))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            itemsIndexed(all) { i, l -> Mini(l, Modifier.height(64.dp).aspectRatio(s.second / s.third.toFloat()).border(if (l === cells) 3.dp else 1.dp, if (l === cells) Rose else Line).semantics { contentDescription = "Kiểu xếp ${i + 1}" }.clickable { cells = l }) }
        }
        Chips(sizes, { it.first }, { it == s }) { s = it }
        Slide("Khe hở", gap, 0f.. .06f, .015f, { "${(it * 1000).roundToInt()}" }) { gap = it }
        Swatches(c) { c = it ?: c }
        MainButton("Ghép") { go(cells, s.second, s.third, gap, c) }
    }
}

/** Việc chính của trang đầu. Hình bên dưới là một dòng thời gian thu nhỏ, đúng thứ máy sẽ dựng ra. */
@Composable
private fun Hero(onClick: () -> Unit) {
    Surface(onClick, shape = RoundedCornerShape(24.dp), color = Rose, contentColor = Ink) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.AutoFixHigh, null, Modifier.size(24.dp)); Text("Tự làm video", style = Txt.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(24.dp)) }
                Text("Chọn ảnh, video và nhạc. Máy tự chọn cảnh, cắt theo nhịp rồi ghép.", style = Txt.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            Canvas(Modifier.fillMaxWidth().height(84.dp).padding(top = 16.dp)) {
                val g = 4.dp.toPx(); val r = CornerRadius(6.dp.toPx())
                fun row(y: Float, h: Float, c: Color, parts: List<Float>) {
                    var x = -12.dp.toPx(); val w = size.width + 24.dp.toPx(); val all = parts.sum()
                    parts.forEachIndexed { i, p -> val n = w * p / all; drawRoundRect(c.copy(alpha = if (i % 2 == 0) 1f else .72f), Offset(x, y), Size(n - g, h), r); x += n }
                }
                row(0f, 32.dp.toPx(), Ink, listOf(3f, 2f, 4f, 2.5f, 3f))
                val top = 38.dp.toPx(); val h = 20.dp.toPx()
                var x = 0f; var k = 0
                while (x < size.width) { val v = (.25f + .75f * kotlin.math.abs(kotlin.math.sin(k * .55f) * kotlin.math.cos(k * .17f))) * h; drawLine(Ink, Offset(x, top + (h - v) / 2), Offset(x, top + (h + v) / 2), 2.dp.toPx()); x += 5.dp.toPx(); k++ }
                val at = size.width * .38f; drawLine(Paper, Offset(at, -6.dp.toPx()), Offset(at, top + h), 3.dp.toPx())
            }
        }
    }
}

@Composable
private fun Entry(title: String, sub: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Surface(onClick, shape = RoundedCornerShape(16.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Box(Modifier.size(44.dp).background(color.copy(alpha = .16f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = color, modifier = Modifier.size(24.dp)) }
            Text(title, style = Txt.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(sub, color = Dim, style = Txt.labelMedium)
        }
    }
}

/** Khoảng thời gian đã qua, luôn bằng tiếng Việt dù máy đang đặt ngôn ngữ khác. */
fun ago(ms: Long): String {
    val m = ms / 60_000
    return when { m < 1 -> "Vừa xong"; m < 60 -> "$m phút trước"; m < 1440 -> "${m / 60} giờ trước"; else -> "${m / 1440} ngày trước" }
}
