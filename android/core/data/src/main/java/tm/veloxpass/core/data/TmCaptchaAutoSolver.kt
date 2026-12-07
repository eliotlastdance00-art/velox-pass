package tm.veloxpass.core.data

import android.content.Context
import android.graphics.Bitmap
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
    private const val MLP_ASSET_NAME = "tm_captcha_mlp.bin"
    private const val CNN_ASSET_NAME = "tm_captcha_cnn.bin"
    private const val CRNN_ASSET_NAME = "tm_captcha_crnn.bin"

    @Volatile
    private var cachedMlpModel: CaptchaMlpModel? = null

    @Volatile
    private var cachedCnnModel: TmCaptchaCnnModel? = null

    @Volatile
    private var cachedCrnnModel: TmCaptchaCrnnModel? = null

    fun isCrnnReady(context: Context): Boolean = getOrLoadCrnnModel(context) != null

    fun solve(
        context: Context,
        pngBytes: ByteArray,
        strictness: CaptchaSolveStrictness = CaptchaSolveStrictness.STANDARD,
    ): String? = analyze(context, pngBytes, strictness).prediction

    internal fun analyze(
        context: Context,
        imageBytes: ByteArray,
        strictness: CaptchaSolveStrictness = CaptchaSolveStrictness.STANDARD,
    ): CaptchaSolveReport {
        if (imageBytes.isEmpty()) {
            return CaptchaSolveReport(null, 0, 0, 0, null, "empty_bytes")
        }
        val rawBmp = runCatching {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        }.getOrNull() ?: return CaptchaSolveReport(null, 0, 0, 0, null, "bitmap_decode_failed")

        val w = rawBmp.width
        val h = rawBmp.height
        val isTmShape = w in 100..145 && h in 28..44
        val analysis = if (isTmShape) {
            analyzeTmShape(context, rawBmp, w, h, strictness)
        } else {
            analyzeWithMlp(context, rawBmp, w, h, strictness)
        }
        return CaptchaSolveReport(
            prediction = analysis.prediction,
            width = w,
            height = h,
            componentCount = analysis.splitComponents,
            minConfidence = analysis.minConfidence,
            rejectReason = analysis.rejectReason,
        )
    }

    private fun analyzeTmShape(
        context: Context,
        rawBmp: Bitmap,
        w: Int,
        h: Int,
        strictness: CaptchaSolveStrictness,
    ): CaptchaPixelAnalysis {
        val crnnModel = getOrLoadCrnnModel(context)
        if (crnnModel != null) {
            val pixels = extractScaledTmPixels(rawBmp, w, h)
            return crnnModel.analyze(pixels, TmCaptchaCrnnModel.TARGET_W, TmCaptchaCrnnModel.TARGET_H, strictness)
        }
        val cnnModel = getOrLoadCnnModel(context)
            ?: return analyzeWithMlp(context, rawBmp, w, h, strictness)
        val pixels = extractScaledTmPixels(rawBmp, w, h)
        return cnnModel.analyze(pixels, TmCaptchaCnnModel.TARGET_W, TmCaptchaCnnModel.TARGET_H, strictness)
    }

    private fun extractScaledTmPixels(rawBmp: Bitmap, w: Int, h: Int): IntArray {
        val bmp = if (w == TmCaptchaCrnnModel.TARGET_W && h == TmCaptchaCrnnModel.TARGET_H) {
            rawBmp
        } else {
            Bitmap.createScaledBitmap(
                rawBmp,
                TmCaptchaCrnnModel.TARGET_W,
                TmCaptchaCrnnModel.TARGET_H,
                true,
            ).also {
                rawBmp.recycle()
            }
        }
        val pixels = IntArray(TmCaptchaCrnnModel.TARGET_W * TmCaptchaCrnnModel.TARGET_H)
        bmp.getPixels(
            pixels,
            0,
            TmCaptchaCrnnModel.TARGET_W,
            0,
            0,
            TmCaptchaCrnnModel.TARGET_W,
            TmCaptchaCrnnModel.TARGET_H,
        )
        bmp.recycle()
        return pixels
    }

    private fun analyzeWithMlp(
        context: Context,
        bmp: Bitmap,
        w: Int,
        h: Int,
        strictness: CaptchaSolveStrictness,
    ): CaptchaPixelAnalysis {
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        val model = getOrLoadMlpModel(context)
            ?: return CaptchaPixelAnalysis(null, 0, 0, null, "model_load_failed")
        return CaptchaPixelCore.analyzeWithModel(pixels, w, h, model, strictness)
    }

    private fun getOrLoadMlpModel(context: Context): CaptchaMlpModel? {
        cachedMlpModel?.let { return it }
        return synchronized(this) {
            cachedMlpModel ?: runCatching {
                context.assets.open(MLP_ASSET_NAME).use { stream ->
                    CaptchaMlpModel.load(stream.readBytes())
                }
            }.getOrNull()?.also { cachedMlpModel = it }
        }
    }

    private fun getOrLoadCnnModel(context: Context): TmCaptchaCnnModel? {
        cachedCnnModel?.let { return it }
        return synchronized(this) {
            cachedCnnModel ?: runCatching {
                context.assets.open(CNN_ASSET_NAME).use { stream ->
                    TmCaptchaCnnModel.load(stream.readBytes())
                }
            }.getOrNull()?.also { cachedCnnModel = it }
        }
    }

    private fun getOrLoadCrnnModel(context: Context): TmCaptchaCrnnModel? {
        cachedCrnnModel?.let { return it }
        return synchronized(this) {
            cachedCrnnModel ?: runCatching {
                context.assets.open(CRNN_ASSET_NAME).use { stream ->
                    TmCaptchaCrnnModel.load(stream.readBytes())
                }
            }.getOrNull()?.also { cachedCrnnModel = it }
        }
    }
}
