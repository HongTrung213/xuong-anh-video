package vn.xuong.app.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.xuong.app.photo.Blend
import vn.xuong.app.photo.Doc
import vn.xuong.app.photo.FrameUse
import vn.xuong.app.photo.Layer
import vn.xuong.app.photo.Pix
import vn.xuong.app.photo.Place
import vn.xuong.app.photo.Region
import vn.xuong.app.video.Project
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; allowStructuredMapKeys = true }

class Draft(val id: String, val video: Boolean, val updated: Long, val thumb: File, val dir: File)

@Serializable
private data class LayerDto(
    val name: String, val at: Place, val pix: String? = null, val spec: TextSpec? = null, val em: Float = 100f, val mask: String? = null,
    val opacity: Float = 1f, val blend: Blend = Blend.NORMAL, val visible: Boolean = true, val locked: Boolean = false, val paint: Boolean = false,
    val grade: Grade = Grade(), val fx: List<FxUse> = emptyList(), val id: String,
    val frame: FrameUse? = null, val region: Region? = null,
)

@Serializable
private data class DocDto(val w: Int, val h: Int, val bg: Int, val layers: List<LayerDto>)

/** Bản nháp nằm trong bộ nhớ riêng của app: photo/<mã>/ và video/<mã>/. */
class Projects(ctx: Context) {
    private val root = ctx.filesDir

    fun dir(video: Boolean, id: String) = File(root, (if (video) "video/" else "photo/") + id)

    fun list(): List<Draft> = listOf(false, true).flatMap { v ->
        File(root, if (v) "video" else "photo").listFiles().orEmpty().mapNotNull { d ->
            val f = File(d, "project.json")
            if (f.exists()) Draft(d.name, v, f.lastModified(), File(d, "thumb.jpg"), d) else null
        }
    }.sortedByDescending { it.updated }

    fun delete(d: Draft) { d.dir.deleteRecursively() }

    fun saveThumb(dir: File, b: Bitmap) = File(dir, "thumb.jpg").writeSafely { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }

    fun savePhoto(id: String, doc: Doc, thumb: Bitmap?) {
        val dir = dir(false, id)
        dir.mkdirs()
        val used = HashSet<String>()
        fun put(p: Pix?): String? {
            p ?: return null
            val b = p.bmp
            val name = p.id + if (b.config == Bitmap.Config.ALPHA_8) ".msk" else if (b.hasAlpha()) ".png" else ".jpg"
            used += name
            val f = File(dir, name)
            if (!f.exists()) f.writeSafely { o ->
                when {
                    name.endsWith("msk") -> GZIPOutputStream(o, 1 shl 16).run {
                        val buf = ByteBuffer.allocate(b.rowBytes * b.height)
                        b.copyPixelsToBuffer(buf)
                        write(ByteBuffer.allocate(8).putInt(b.width).putInt(b.height).array())
                        for (y in 0 until b.height) write(buf.array(), y * b.rowBytes, b.width)
                        finish()
                    }
                    name.endsWith("png") -> b.compress(Bitmap.CompressFormat.PNG, 100, o)
                    else -> b.compress(Bitmap.CompressFormat.JPEG, 97, o)
                }
            }
            return name
        }
        val dto = DocDto(doc.w, doc.h, doc.bg, doc.layers.map {
            LayerDto(it.name, it.at, put(it.pix), it.spec, it.em, put(it.mask), it.opacity, it.blend, it.visible, it.locked, it.paint, it.grade, it.fx, it.id, it.frame, it.region)
        })
        File(dir, "project.json").writeSafely { it.write(json.encodeToString(DocDto.serializer(), dto).toByteArray()) }
        if (thumb != null) saveThumb(dir, thumb)
        dir.listFiles().orEmpty().forEach { if (it.extension in setOf("msk", "png", "jpg", "tmp") && it.name != "thumb.jpg" && it.name !in used) it.delete() }
    }

    fun loadPhoto(id: String): Doc {
        val dir = dir(false, id)
        val dto = json.decodeFromString(DocDto.serializer(), File(dir, "project.json").readText())
        // Vùng chỉnh dùng chung ảnh với lớp gốc, nên mỗi file chỉ đọc một lần
        val got = HashMap<String, Pix>()
        fun get(n: String?): Pix? {
            n ?: return null
            got[n]?.let { return it }
            val f = File(dir, n)
            val b = if (n.endsWith("msk")) GZIPInputStream(f.inputStream().buffered()).use { i ->
                val head = ByteBuffer.wrap(i.readNBytesCompat(8)); val w = head.getInt(); val h = head.getInt()
                val m = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
                val buf = ByteArray(m.rowBytes * h)
                for (y in 0 until h) i.readNBytesCompat(w).copyInto(buf, y * m.rowBytes)
                m.copyPixelsFromBuffer(ByteBuffer.wrap(buf)); m
            } else BitmapFactory.decodeFile(f.path) ?: error("Thiếu ảnh $n")
            return Pix(b, n.substringBeforeLast('.')).also { got[n] = it }
        }
        return Doc(dto.w, dto.h, dto.bg, dto.layers.map {
            Layer(it.name, it.at, get(it.pix), it.spec, it.em, get(it.mask), it.opacity, it.blend, it.visible, it.locked, it.paint, it.grade, it.fx, it.id, it.frame, it.region)
        })
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val b = ByteArray(n); var o = 0
        while (o < n) { val r = read(b, o, n - o); if (r < 0) error("File mặt nạ bị cụt"); o += r }
        return b
    }

    fun saveVideo(id: String, p: Project) = File(dir(true, id), "project.json").writeSafely { it.write(json.encodeToString(Project.serializer(), p).toByteArray()) }
    fun loadVideo(id: String): Project = json.decodeFromString(Project.serializer(), File(dir(true, id), "project.json").readText()).upgraded()

    companion object {
        @Volatile private var inst: Projects? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: Projects(ctx.applicationContext).also { inst = it } }
    }
}
