package tm.veloxpass.core.data

import android.content.Context
import android.graphics.BitmapFactory

internal data class CaptchaSolveReport(
    val prediction: String?,
    val width: Int,
    val height: Int,
    val componentCount: Int,
    val minConfidence: Float?,
    val rejectReason: String,
)

object TmCaptchaAutoSolver {
    private const val MODEL_ASSET_NAME = "tm_captcha_mlp.bin"

    @Volatile
    private var cachedModel: CaptchaMlpModel? = null

    fun solve(context: Context, pngBytes: ByteArray): String? =
        analyze(context, pngBytes).prediction

    internal fun analyze(context: Context, imageBytes: ByteArray): CaptchaSolveReport {
        val model = getOrLoadModel(context)
            ?: return CaptchaSolveReport(null, 0, 0, 0, null, "model_load_failed")
        val bmp = runCatching {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        }.getOrNull() ?: return CaptchaSolveReport(null, 0, 0, 0, null, "bitmap_decode_failed")
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        val analysis = CaptchaPixelCore.analyzeWithModel(pixels, w, h, model)
        return CaptchaSolveReport(
            prediction = analysis.prediction,
            width = w,
            height = h,
            componentCount = analysis.splitComponents,
            minConfidence = analysis.minConfidence,
            rejectReason = analysis.rejectReason,
        )
    }

    private fun getOrLoadModel(context: Context): CaptchaMlpModel? {
        cachedModel?.let { return it }
        return synchronized(this) {
            cachedModel ?: runCatching {
                context.assets.open(MODEL_ASSET_NAME).use { stream ->
                    CaptchaMlpModel.load(stream.readBytes())
                }
            }.getOrNull()?.also { cachedModel = it }
        }
    }
}
