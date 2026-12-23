package vn.xuong.app.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

object Media {
    /** Đọc ảnh đã xoay đúng chiều, thu nhỏ nếu cạnh dài vượt [maxSide]. */
    fun load(ctx: Context, uri: Uri, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val m = max(info.size.width, info.size.height)
            if (m > maxSide) {
                val k = maxSide / m.toFloat()
                d.setTargetSize(max(1, (info.size.width * k).roundToInt()), max(1, (info.size.height * k).roundToInt()))
            }
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }

    fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /** Ghi một file mới vào Thư viện. File chỉ hiện ra khi đã ghi xong; lỗi giữa chừng thì xóa sạch. */
    fun publish(ctx: Context, video: Boolean, name: String, mime: String, write: (OutputStream) -> Unit): Uri {
        val cr = ctx.contentResolver
        val root = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = cr.insert(root, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Xuong")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("Không tạo được file trong Thư viện")
        try {
            (cr.openOutputStream(uri) ?: error("Không ghi được vào Thư viện")).use(write)
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            runCatching { cr.delete(uri, null, null) }
            throw e
        }
    }

    fun share(ctx: Context, uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun nameOf(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "Không tên"

    /** Giữ quyền đọc lâu dài; nếu hệ thống không cho thì chép file vào [dir]. */
    fun keep(ctx: Context, uri: Uri, dir: File): Uri {
        if (uri.scheme == "file") return uri
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            return uri
        } catch (_: SecurityException) { }
        dir.mkdirs()
        val f = File(dir, "src_${System.nanoTime()}")
        try {
            (ctx.contentResolver.openInputStream(uri) ?: error("Không đọc được file đã chọn")).use { i -> f.outputStream().use { i.copyTo(it) } }
        } catch (e: Throwable) { f.delete(); throw e }
        return Uri.fromFile(f)
    }
}

/** Ghi file kiểu an toàn: ghi ra bản tạm rồi mới đổi tên, mất điện giữa chừng không hỏng bản cũ. */
fun File.writeSafely(write: (OutputStream) -> Unit) {
    parentFile?.mkdirs()
    val t = File(parentFile, "$name.tmp")
    t.outputStream().use { write(it); it.fd.sync() }
    if (!t.renameTo(this)) { delete(); check(t.renameTo(this)) { "Không ghi được $name" } }
}
