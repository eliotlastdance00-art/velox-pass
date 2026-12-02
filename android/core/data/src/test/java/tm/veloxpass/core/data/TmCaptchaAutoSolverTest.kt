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

    private fun loadBundledCnnModel(): TmCaptchaCnnModel {
        val candidates = listOf(
            File("src/main/assets/tm_captcha_cnn.bin"),
            File("android/core/data/src/main/assets/tm_captcha_cnn.bin"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("tm_captcha_cnn.bin not found from ${File(".").absolutePath}")
        return requireNotNull(TmCaptchaCnnModel.load(file.readBytes())) {
            "Failed to parse tm_captcha_cnn.bin"
        }
    }

    private fun loadArgbFixture(name: String): Triple<IntArray, Int, Int> {
        val candidates = listOf(
            File("src/test/resources/$name"),
            File("android/core/data/src/test/resources/$name"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("$name not found from ${File(".").absolutePath}")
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
        val (pixels, w, h) = loadArgbFixture("mews_sample_24297.argb")

        val solved = CaptchaPixelCore.solveWithModel(pixels, w, h, model)
        assertEquals("24297", solved)
    }

    @Test
    fun loadsQuantizedCnnEnsembleAndSolvesRealTmFixtures() {
        val cnn = loadBundledCnnModel()
        assertNotNull(cnn)
        val fixtures = listOf(
            "tm_sample_44694.argb" to "44694",
            "tm_sample_29477.argb" to "29477",
            "tm_sample_38008.argb" to "38008",
        )
        for ((name, expected) in fixtures) {
            val (pixels, w, h) = loadArgbFixture(name)
            val analysis = cnn.analyze(pixels, w, h)
            assertEquals("Failed on $name (${analysis.rejectReason})", expected, analysis.prediction)
        }
    }

    @Test
    fun returnsNullOnBlankOrAmbiguousImage() {
        val model = loadBundledModel()
        val w = 100
        val h = 40
        val blank = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        assertNull(CaptchaPixelCore.solveWithModel(blank, w, h, model))

        val cnn = loadBundledCnnModel()
        val blankTm = IntArray(120 * 36) { 0xFFFFFFFF.toInt() }
        assertNull(cnn.analyze(blankTm, 120, 36).prediction)
    }
}
