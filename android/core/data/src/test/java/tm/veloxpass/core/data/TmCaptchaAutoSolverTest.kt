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

    private fun loadBundledCrnnModel(): TmCaptchaCrnnModel {
        val candidates = listOf(
            File("src/main/assets/tm_captcha_crnn.bin"),
            File("android/core/data/src/main/assets/tm_captcha_crnn.bin"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("tm_captcha_crnn.bin not found from ${File(".").absolutePath}")
        return requireNotNull(TmCaptchaCrnnModel.load(file.readBytes())) {
            "Failed to parse tm_captcha_crnn.bin"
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

    private fun slot(
        digit: Int = 4,
        bestProb: Float = 0.95f,
        secondProb: Float = 0.02f,
        bgProb: Float = 0.01f,
        consensus: Boolean = true,
        shiftStable: Boolean = true,
    ): DigitSlotScore = DigitSlotScore(
        bestDigit = digit,
        bestProb = bestProb,
        secondProb = secondProb,
        bgProb = bgProb,
        modelConsensus = consensus,
        shiftStable = shiftStable,
    )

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

        val solved = CaptchaPixelCore.solveWithModel(pixels, w, h, model, CaptchaSolveStrictness.STANDARD)
        assertEquals("24297", solved)
    }

    @Test
    fun loadsQuantizedCnnEnsembleAndSolvesRealTmFixturesInBothStrictnessModes() {
        val cnn = loadBundledCnnModel()
        assertNotNull(cnn)
        val fixtures = listOf(
            "tm_sample_44694.argb" to "44694",
            "tm_sample_29477.argb" to "29477",
            "tm_sample_38008.argb" to "38008",
        )
        for ((name, expected) in fixtures) {
            val (pixels, w, h) = loadArgbFixture(name)
            for (strictness in CaptchaSolveStrictness.entries) {
                val analysis = cnn.analyze(pixels, w, h, strictness)
                assertEquals(
                    "Failed on $name under $strictness (${analysis.rejectReason})",
                    expected,
                    analysis.prediction,
                )
            }
        }
    }

    @Test
    fun returnsNullOnBlankSolidDarkAndNoisyFrames() {
        val model = loadBundledModel()
        val blank = IntArray(100 * 40) { 0xFFFFFFFF.toInt() }
        assertNull(CaptchaPixelCore.solveWithModel(blank, 100, 40, model))

        val cnn = loadBundledCnnModel()
        val solidColors = listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF808080.toInt())
        for (color in solidColors) {
            val frame = IntArray(120 * 36) { color }
            val res = cnn.analyze(frame, 120, 36, CaptchaSolveStrictness.STANDARD)
            assertNull(res.prediction)
            assertEquals("cnn_blank_or_solid", res.rejectReason)
        }

        // Pseudo-random static noise must never pass strict booking confidence gates.
        val noise = IntArray(120 * 36)
        var seed = 1337
        for (i in noise.indices) {
            seed = seed * 1103515245 + 12345
            val v = (seed ushr 16) and 0xFF
            noise[i] = (0xFF shl 24) or (v shl 16) or (((v * 3) and 0xFF) shl 8) or ((v * 7) and 0xFF)
        }
        assertNull(cnn.analyze(noise, 120, 36, CaptchaSolveStrictness.STRICT).prediction)
        assertNull(cnn.analyze(IntArray(60 * 18), 60, 18, CaptchaSolveStrictness.STANDARD).prediction)
    }

    @Test
    fun confidencePolicyRejectsAmbiguousCoinFlipsModelDisagreementAndLowJointStrings() {
        val clear = List(5) { slot() }
        assertTrue(CaptchaConfidencePolicy.evaluate("44444", clear, CaptchaSolveStrictness.STRICT).accepted)

        // 1) Two models disagree -> rejected in both STANDARD and STRICT even with high avg prob.
        val disagree = listOf(slot(), slot(), slot(consensus = false), slot(), slot())
        val disagreeVerdict = CaptchaConfidencePolicy.evaluate("44444", disagree, CaptchaSolveStrictness.STANDARD)
        assertFalse(disagreeVerdict.accepted)
        assertTrue(disagreeVerdict.rejectReason.startsWith("cnn_disagree"))

        // 2) Coin-flip margin (p1=0.66, p2=0.45 -> margin=0.21 < 0.25) -> rejected.
        val coinFlip = listOf(slot(), slot(bestProb = 0.66f, secondProb = 0.45f), slot(), slot(), slot())
        assertFalse(CaptchaConfidencePolicy.evaluate("44444", coinFlip, CaptchaSolveStrictness.STANDARD).accepted)

        // 3) 5 mediocre digits pass per-digit 0.72, but joint prob 0.75^5 = 0.237 < 0.45 -> rejected in STRICT.
        val mediocre = List(5) { slot(bestProb = 0.75f, secondProb = 0.05f) }
        val jointVerdict = CaptchaConfidencePolicy.evaluate("44444", mediocre, CaptchaSolveStrictness.STRICT)
        assertFalse(jointVerdict.accepted)
        assertTrue(jointVerdict.rejectReason.startsWith("cnn_low_joint"))

        // 4) High background probability -> rejected.
        val bgHit = listOf(slot(), slot(bgProb = 0.24f), slot(), slot(), slot())
        assertFalse(CaptchaConfidencePolicy.evaluate("44444", bgHit, CaptchaSolveStrictness.STANDARD).accepted)

        // 5) Shift-unstable digit rejected in STRICT, tolerated in STANDARD when other gates are clean.
        val shift = listOf(slot(), slot(shiftStable = false), slot(), slot(), slot())
        assertFalse(CaptchaConfidencePolicy.evaluate("44444", shift, CaptchaSolveStrictness.STRICT).accepted)
        assertTrue(CaptchaConfidencePolicy.evaluate("44444", shift, CaptchaSolveStrictness.STANDARD).accepted)
    }

    @Test
    fun rejectsHeavilyObscuredTmSampleInStrictModeInsteadOfGuessing() {
        val cnn = loadBundledCnnModel()
        val (pixels, w, h) = loadArgbFixture("tm_sample_44694.argb")
        val obscured = pixels.copyOf()
        // Paint heavy black block over middle digit (x=48..72, y=6..30).
        for (y in 6 until 30) {
            for (x in 48 until 72) {
                obscured[y * w + x] = 0xFF000000.toInt()
            }
        }
        val res = cnn.analyze(obscured, w, h, CaptchaSolveStrictness.STRICT)
        assertNull("Heavily obscured CAPTCHA must be rejected locally, not guessed: ${res.prediction}", res.prediction)
    }

    @Test
    fun loadsQuantizedCrnnCtcEnsembleAndSolvesRealTmFixturesWithHighConfidence() {
        val crnn = loadBundledCrnnModel()
        assertNotNull(crnn)
        val fixtures = listOf(
            "tm_sample_44694.argb" to "44694",
            "tm_sample_29477.argb" to "29477",
            "tm_sample_38008.argb" to "38008",
        )
        for ((name, expected) in fixtures) {
            val (pixels, w, h) = loadArgbFixture(name)
            for (strictness in CaptchaSolveStrictness.entries) {
                val analysis = crnn.analyze(pixels, w, h, strictness)
                assertEquals(
                    "CRNN failed on $name under $strictness (${analysis.rejectReason})",
                    expected,
                    analysis.prediction,
                )
                assertTrue(
                    "Expected >=0.99 minConfidence on $name, got ${analysis.minConfidence}",
                    (analysis.minConfidence ?: 0f) >= 0.99f,
                )
            }
        }
    }

    @Test
    fun crnnRejectsBlankNoiseObscuredAndInvalidAssetPayloads() {
        val crnn = loadBundledCrnnModel()
        for (color in listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF808080.toInt())) {
            val res = crnn.analyze(IntArray(120 * 36) { color }, 120, 36, CaptchaSolveStrictness.STANDARD)
            assertNull(res.prediction)
            assertEquals("crnn_blank_or_solid", res.rejectReason)
        }

        val noise = IntArray(120 * 36)
        var seed = 1337
        for (i in noise.indices) {
            seed = seed * 1103515245 + 12345
            val v = (seed ushr 16) and 0xFF
            noise[i] = (0xFF shl 24) or (v shl 16) or (((v * 3) and 0xFF) shl 8) or ((v * 7) and 0xFF)
        }
        assertNull(crnn.analyze(noise, 120, 36, CaptchaSolveStrictness.STANDARD).prediction)
        assertNull(crnn.analyze(noise, 120, 36, CaptchaSolveStrictness.STRICT).prediction)
        assertNull(crnn.analyze(IntArray(60 * 18), 60, 18, CaptchaSolveStrictness.STANDARD).prediction)

        val (pixels, w, h) = loadArgbFixture("tm_sample_44694.argb")
        val obscured = pixels.copyOf()
        for (y in 6 until 30) {
            for (x in 48 until 72) {
                obscured[y * w + x] = 0xFF000000.toInt()
            }
        }
        assertNull(crnn.analyze(obscured, w, h, CaptchaSolveStrictness.STANDARD).prediction)
        assertNull(crnn.analyze(obscured, w, h, CaptchaSolveStrictness.STRICT).prediction)

        assertNull(TmCaptchaCrnnModel.load(byteArrayOf(0, 1, 2, 3)))
        assertNull(TmCaptchaCrnnModel.load("BAD_MAGIC".encodeToByteArray()))

        // Valid TMCR header + conv0 with mismatched cin=99 must be rejected at load time.
        val badDims = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("TMCR".encodeToByteArray())
            putShort(1.toShort())
            putShort(1.toShort())
            putShort(99.toShort())
            putShort(16.toShort())
            putShort(3.toShort())
            putShort(3.toShort())
            putFloat(1.0f)
        }.array()
        assertNull(TmCaptchaCrnnModel.load(badDims))
    }
}
