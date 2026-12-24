package vn.xuong.app.video

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Thu âm từ micro ra file m4a. */
class Voice(ctx: Context, private val file: File) {
    @Suppress("DEPRECATION")
    private val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
    private val began: Long

    init {
        try {
            file.parentFile?.mkdirs()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(file.path)
            r.prepare(); r.start()
        } catch (e: Throwable) { r.release(); file.delete(); throw e }
        began = System.currentTimeMillis()
    }

    val ms get() = System.currentTimeMillis() - began

    /** Độ lớn tiếng vừa thu, từ 0 tới 1. */
    fun level() = runCatching { r.maxAmplitude / 32767f }.getOrDefault(0f)

    /** Trả về file đã thu, null nếu quá ngắn nên máy không ghi được gì. */
    fun stop(): File? = try { r.stop(); file } catch (_: RuntimeException) { file.delete(); null } finally { r.release() }
}
