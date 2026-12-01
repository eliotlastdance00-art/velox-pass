package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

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

    private fun loadSampleImagePixels(): Triple<IntArray, Int, Int> {
        val candidates = listOf(
            File("src/test/resources/mews_sample_24297.argb"),
            File("android/core/data/src/test/resources/mews_sample_24297.argb"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("mews_sample_24297.argb not found from ${File(".").absolutePath}")
        val buf = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val w = buf.short.toInt() and 0xFFFF
        val h = buf.short.toInt() and 0xFFFF
        val pixels = IntArray(w * h) { buf.int }
        return Triple(pixels, w, h)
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
    fun loadsQuantizedMlpModelAndSolvesMewsCaptchaFixture() {
        val model = loadBundledModel()
        assertNotNull(model)
        val (pixels, w, h) = loadSampleImagePixels()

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
}
