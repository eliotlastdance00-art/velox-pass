package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TmCaptchaAutoSolverTest {

    private fun loadBundledModel(): CaptchaMlpModel {
        val candidates = listOf(
            File("src/main/assets/tm_captcha_mlp.bin"),
            File("android/core/data/src/main/assets/tm_captcha_mlp.bin"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("tm_captcha_mlp.bin not found from ${File(".").absolutePath}")
        return requireNotNull(CaptchaMlpModel.load(file.readBytes())) {
            "Failed to parse tm_captcha_mlp.bin"
        }
    }

    @Test
    fun removesThinDiagonalCrossingLineWhilePreservingThickDigitStrokes() {
        val w = 80
        val h = 40
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for (y in 8 until 32) {
            for (x in 20 until 26) {
                pixels[y * w + x] = 0xFF1A2B5C.toInt()
            }
        }
        for (x in 35 until 75) {
            val y = 10 + (x - 35) / 3
            pixels[y * w + x] = 0xFF2E8B57.toInt()
        }

        val mask = CaptchaPixelCore.buildForegroundMask(pixels, w, h)
        val clean = CaptchaPixelCore.removeThinLines(mask, w, h)

        assertTrue(clean[16 * w + 22])
        assertFalse(clean[12 * w + 41])
    }

    @Test
    fun loadsQuantizedMlpModelAndSolvesSyntheticFiveDigitCaptcha() {
        val model = loadBundledModel()
        assertNotNull(model)

        val patterns = mapOf(
            '2' to listOf("1111", "0001", "1111", "1000", "1000", "1111"),
            '4' to listOf("1001", "1001", "1111", "0001", "0001", "0001"),
            '7' to listOf("1111", "0001", "0010", "0100", "0100", "0100"),
            '9' to listOf("1111", "1001", "1111", "0001", "0001", "1111"),
        )

        val w = 220
        val h = 72
        val pixels = IntArray(w * h) { 0xFFF4F6F8.toInt() }
        val code = "24297"
        code.forEachIndexed { idx, ch ->
            drawPattern(
                pixels = pixels,
                stride = w,
                xOffset = 14 + idx * 40,
                yOffset = 14,
                scaleX = 6,
                scaleY = 7,
                rows = patterns.getValue(ch),
            )
        }
        for (x in 6 until w - 6) {
            val y = 20 + (x * 22) / w
            pixels[y * w + x] = 0xFF1F7A3E.toInt()
        }

        val solved = CaptchaPixelCore.solveWithModel(pixels, w, h, model)
        assertEquals("24297", solved)
    }

    @Test
    fun returnsNullOnBlankOrAmbiguousImage() {
        val model = loadBundledModel()
        val w = 100
        val h = 40
        val blank = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        assertNull(CaptchaPixelCore.solveWithModel(blank, w, h, model))
    }

    private fun drawPattern(
        pixels: IntArray,
        stride: Int,
        xOffset: Int,
        yOffset: Int,
        scaleX: Int,
        scaleY: Int,
        rows: List<String>,
    ) {
        rows.forEachIndexed { r, line ->
            line.forEachIndexed { c, ch ->
                if (ch == '1') {
                    for (dy in 0 until scaleY) {
                        for (dx in 0 until scaleX) {
                            pixels[(yOffset + r * scaleY + dy) * stride + (xOffset + c * scaleX + dx)] =
                                0xFF1C355E.toInt()
                        }
                    }
                }
            }
        }
    }
}
