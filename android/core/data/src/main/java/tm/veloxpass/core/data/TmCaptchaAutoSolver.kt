package tm.veloxpass.core.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

object TmCaptchaAutoSolver {
    private val cachedTemplates: List<DigitTemplate> by lazy { buildTemplates() }

    fun solve(pngBytes: ByteArray): String? = runCatching {
        val bmp = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return null
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        CaptchaPixelCore.solveFromArgb(pixels, w, h, cachedTemplates)
    }.getOrNull()

    private fun buildTemplates(): List<DigitTemplate> {
        val out = ArrayList<DigitTemplate>(100)
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val typefaces = listOf(Typeface.SANS_SERIF, Typeface.DEFAULT_BOLD)
        val angles = listOf(-14f, -7f, 0f, 7f, 14f)
        val pixels = IntArray(size * size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            textAlign = Paint.Align.CENTER
        }
        for (d in '0'..'9') {
            for (tf in typefaces) {
                paint.typeface = tf
                for (ang in angles) {
                    renderTemplate(canvas, bmp, pixels, paint, d, ang)?.let(out::add)
                }
            }
        }
        bmp.recycle()
        return out
    }

    private fun renderTemplate(
        canvas: Canvas,
        bmp: Bitmap,
        pixels: IntArray,
        paint: Paint,
        digit: Char,
        angle: Float,
    ): DigitTemplate? {
        val size = bmp.width
        bmp.eraseColor(Color.BLACK)
        canvas.save()
        canvas.rotate(angle, size / 2f, size / 2f)
        canvas.drawText(digit.toString(), size / 2f, size * 0.72f, paint)
        canvas.restore()
        bmp.getPixels(pixels, 0, size, 0, 0, size, size)
        val pts = ArrayList<Int>(512)
        var x0 = size
        var y0 = size
        var x1 = 0
        var y1 = 0
        for (i in pixels.indices) {
            if ((pixels[i] and 0xFF) > 90) {
                pts += i
                val x = i % size
                val y = i / size
                x0 = min(x0, x)
                y0 = min(y0, y)
                x1 = max(x1, x)
                y1 = max(y1, y)
            }
        }
        if (pts.isEmpty()) return null
        return DigitTemplate(
            digit = digit,
            grid = CaptchaPixelCore.normalizeToGrid(pts, x0, y0, x1, y1, stride = size),
        )
    }
}
