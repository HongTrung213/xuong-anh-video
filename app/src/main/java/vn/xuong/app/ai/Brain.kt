package vn.xuong.app.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxTensorLike
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/** Các mô hình nằm trong assets/ai. Tất cả chạy ngay trên máy, không gửi gì ra ngoài. */
enum class Model(val file: String) {
    FACE("mat.onnx"), PERSON("nguoi.onnx"), SUBJECT("vat-chinh.onnx"), ERASE("xoa-vat.onnx"), SHARPEN("lam-net.onnx"), COLOR("mau.onnx")
}

/** Mở mô hình khi cần. Mỗi thể hiện chỉ dùng ở một luồng tại một thời điểm và phải [close] khi xong. */
class Brain(ctx: Context) : AutoCloseable {
    private val app = ctx.applicationContext
    private val env = OrtEnvironment.getEnvironment()
    private val open = HashMap<Model, OrtSession>()

    private fun session(m: Model) = open.getOrPut(m) {
        OrtSession.SessionOptions().use { o ->
            o.setIntraOpNumThreads(threads)
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Vùng nhớ đệm chỉ lớn dần theo ảnh; tắt đi để ảnh lớn không giữ bộ nhớ sau khi xong
            o.setCPUArenaAllocator(m == Model.PERSON)
            env.createSession(asset(app, m.file), o)
        }
    }

    fun run(m: Model, input: Map<String, OnnxTensorLike>): OrtSession.Result = try { session(m).run(input) } finally { input.values.forEach { it.close() } }

    fun floats(v: FloatArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(v), shape)
    fun bytes(v: ByteBuffer, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, v, shape, ai.onnxruntime.OnnxJavaType.UINT8)

    override fun close() { open.values.forEach { it.close() }; open.clear() }

    companion object {
        /** Chừa lại nhân cho giao diện; chip điện thoại thường chỉ có 4 nhân mạnh. */
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)

        /** Ánh xạ thẳng file trong APK, không chép vào bộ nhớ. */
        fun asset(ctx: Context, name: String): ByteBuffer = ctx.assets.openFd("ai/$name").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
        }.order(ByteOrder.LITTLE_ENDIAN)

        inline fun <T> use(ctx: Context, f: (Brain) -> T): T = Brain(ctx).use(f)
    }
}

fun OnnxValue.floatArray(): FloatArray = (this as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
