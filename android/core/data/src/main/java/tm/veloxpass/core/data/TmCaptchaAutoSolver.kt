package tm.veloxpass.core.data

import android.content.Context
import android.graphics.BitmapFactory

object TmCaptchaAutoSolver {
    private const val MODEL_ASSET_NAME = "tm_captcha_mlp.bin"

    @Volatile
    private var cachedModel: CaptchaMlpModel? = null

    fun solve(context: Context, pngBytes: ByteArray): String? = runCatching {
        val model = getOrLoadModel(context) ?: return null
        val bmp = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return null
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        CaptchaPixelCore.solveWithModel(pixels, w, h, model)
    }.getOrNull()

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
