package tm.veloxpass.core.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

internal class CrnnConvLayer(
    val cin: Int,
    val cout: Int,
    val kh: Int,
    val kw: Int,
    val biases: FloatArray,
    val weights: FloatArray,
)

internal class CrnnGruDir(
    val inDim: Int,
    val hid: Int,
    val bIh: FloatArray,
    val bHh: FloatArray,
    val wIh: FloatArray,
    val wHh: FloatArray,
)

internal class CrnnSingleModel(
    val convs: List<CrnnConvLayer>,
    val gruFwd: CrnnGruDir,
    val gruBwd: CrnnGruDir,
    val headIn: Int,
    val headOut: Int,
    val headBias: FloatArray,
    val headWeights: FloatArray,
)

internal class TmCaptchaCrnnModel(
    private val models: List<CrnnSingleModel>,
) {
    private data class DecodedSequence(
        val text: String,
        val slots: List<DigitSlotScore>,
    )

    fun analyze(
        pixels: IntArray,
        width: Int,
        height: Int,
        strictness: CaptchaSolveStrictness = CaptchaSolveStrictness.STANDARD,
    ): CaptchaPixelAnalysis {
        if (width != TARGET_W || height != TARGET_H || pixels.size < TARGET_W * TARGET_H) {
            return CaptchaPixelAnalysis(null, 0, 0, null, "crnn_bad_dim_${width}x$height")
        }
        if (!hasReadableInk(pixels)) {
            return CaptchaPixelAnalysis(null, 0, 0, null, "crnn_blank_or_solid")
        }

        val input = rgbFloatInput(pixels, shiftX = 0)
        val decoded = models.map { decodeCtc(forwardModel(input, it)) }
        val first = decoded.first()
        if (first.text.length != EXPECTED_DIGITS) {
            return CaptchaPixelAnalysis(
                null,
                TIME_STEPS,
                first.text.length,
                null,
                "crnn_len=${first.text.length}(${first.text})",
            )
        }

        val allAgree = decoded.all { it.text == first.text && it.slots.size == EXPECTED_DIGITS }
        val shiftOk = if (strictness == CaptchaSolveStrictness.STRICT && allAgree) {
            val shiftedInput = rgbFloatInput(pixels, shiftX = 1)
            decodeCtc(forwardModel(shiftedInput, models.first())).text == first.text
        } else {
            true
        }

        val combinedSlots = combineSlots(decoded, allAgree, shiftOk)
        val verdict = CaptchaConfidencePolicy.evaluate(first.text, combinedSlots, strictness)
        return CaptchaPixelAnalysis(
            prediction = if (verdict.accepted) first.text else null,
            rawComponents = TIME_STEPS,
            splitComponents = first.slots.size,
            minConfidence = verdict.minConfidence,
            rejectReason = verdict.rejectReason,
        )
    }

    private fun combineSlots(
        decoded: List<DecodedSequence>,
        allAgree: Boolean,
        shiftOk: Boolean,
    ): List<DigitSlotScore> {
        val slots = ArrayList<DigitSlotScore>(EXPECTED_DIGITS)
        if (!allAgree) {
            val base = decoded.first().slots
            for (s in base) {
                slots += s.copy(modelConsensus = false, shiftStable = shiftOk)
            }
            return slots
        }
        for (i in 0 until EXPECTED_DIGITS) {
            var minBest = 1f
            var maxSecond = 0f
            var maxBg = 0f
            for (seq in decoded) {
                val s = seq.slots[i]
                if (s.bestProb < minBest) minBest = s.bestProb
                if (s.secondProb > maxSecond) maxSecond = s.secondProb
                if (s.bgProb > maxBg) maxBg = s.bgProb
            }
            slots += DigitSlotScore(
                bestDigit = decoded.first().slots[i].bestDigit,
                bestProb = minBest,
                secondProb = maxSecond,
                bgProb = maxBg,
                modelConsensus = true,
                shiftStable = shiftOk,
            )
        }
        return slots
    }

    private fun hasReadableInk(pixels: IntArray): Boolean {
        var minLum = 255
        var maxLum = 0
        var darkOrChroma = 0
        val total = TARGET_W * TARGET_H
        for (i in 0 until total) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val lum = (r * 3 + g * 6 + b) / 10
            val sat = max(r, max(g, b)) - min(r, min(g, b))
            if (lum < minLum) minLum = lum
            if (lum > maxLum) maxLum = lum
            if (lum < 195 || sat > 38) darkOrChroma++
        }
        val ratio = darkOrChroma.toFloat() / total.toFloat()
        return (maxLum - minLum) >= MIN_CONTRAST_RANGE && ratio in MIN_INK_RATIO..MAX_INK_RATIO
    }

    private fun rgbFloatInput(pixels: IntArray, shiftX: Int): FloatArray {
        val out = FloatArray(TARGET_H * TARGET_W * 3)
        for (y in 0 until TARGET_H) {
            val rowOff = y * TARGET_W
            for (x in 0 until TARGET_W) {
                val sx = (x - shiftX).coerceIn(0, TARGET_W - 1)
                val c = pixels[rowOff + sx]
                val base = (rowOff + x) * 3
                out[base] = ((c ushr 16) and 0xFF) / 127.5f - 1.0f
                out[base + 1] = ((c ushr 8) and 0xFF) / 127.5f - 1.0f
                out[base + 2] = (c and 0xFF) / 127.5f - 1.0f
            }
        }
        return out
    }

    private fun forwardModel(input: FloatArray, m: CrnnSingleModel): Array<FloatArray> {
        var cur = maxPoolHwc(conv2dReluHwc(input, TARGET_H, TARGET_W, m.convs[0], 1, 1), TARGET_H, TARGET_W, 16, 2, 2)
        cur = maxPoolHwc(conv2dReluHwc(cur, 18, 60, m.convs[1], 1, 1), 18, 60, 32, 2, 2)
        cur = maxPoolHwc(conv2dReluHwc(cur, 9, 30, m.convs[2], 1, 1), 9, 30, 48, 3, 1)
        val seq = conv2dReluHwc(cur, 3, 30, m.convs[3], 0, 0) // (1, 30, 64)

        val fwd = runGru(seq, m.gruFwd, reverse = false)
        val bwd = runGru(seq, m.gruBwd, reverse = true)
        val hid = m.gruFwd.hid
        val probs = Array(TIME_STEPS) { FloatArray(NUM_CLASSES) }
        val feat = FloatArray(m.headIn)
        for (t in 0 until TIME_STEPS) {
            System.arraycopy(fwd[t], 0, feat, 0, hid)
            System.arraycopy(bwd[t], 0, feat, hid, hid)
            probs[t] = softmaxHead(feat, m)
        }
        return probs
    }

    private fun conv2dReluHwc(
        input: FloatArray,
        h: Int,
        w: Int,
        layer: CrnnConvLayer,
        padH: Int,
        padW: Int,
    ): FloatArray {
        val outH = h + 2 * padH - layer.kh + 1
        val outW = w + 2 * padW - layer.kw + 1
        val cout = layer.cout
        val out = FloatArray(outH * outW * cout)
        for (oy in 0 until outH) {
            for (ox in 0 until outW) {
                convPixelHwc(input, h, w, oy, ox, padH, padW, layer, out, (oy * outW + ox) * cout)
            }
        }
        return out
    }

    @Suppress("LongParameterList")
    private fun convPixelHwc(
        input: FloatArray,
        h: Int,
        w: Int,
        oy: Int,
        ox: Int,
        padH: Int,
        padW: Int,
        layer: CrnnConvLayer,
        out: FloatArray,
        outBase: Int,
    ) {
        val cout = layer.cout
        for (co in 0 until cout) out[outBase + co] = layer.biases[co]
        val kTotal = layer.kh * layer.kw
        for (kIdx in 0 until kTotal) {
            val ky = kIdx / layer.kw
            val kx = kIdx % layer.kw
            val iy = oy - padH + ky
            val ix = ox - padW + kx
            if (iy in 0 until h && ix in 0 until w) {
                accumulateKernel(input, (iy * w + ix) * layer.cin, ky, kx, layer, out, outBase)
            }
        }
        for (co in 0 until cout) {
            if (out[outBase + co] < 0f) out[outBase + co] = 0f
        }
    }

    @Suppress("LongParameterList")
    private fun accumulateKernel(
        input: FloatArray,
        inBase: Int,
        ky: Int,
        kx: Int,
        layer: CrnnConvLayer,
        out: FloatArray,
        outBase: Int,
    ) {
        val cout = layer.cout
        for (ci in 0 until layer.cin) {
            val v = input[inBase + ci]
            val wBase = ((ci * layer.kh + ky) * layer.kw + kx) * cout
            for (co in 0 until cout) {
                out[outBase + co] += v * layer.weights[wBase + co]
            }
        }
    }

    @Suppress("LongParameterList")
    private fun maxPoolHwc(
        input: FloatArray,
        h: Int,
        w: Int,
        channels: Int,
        ph: Int,
        pw: Int,
    ): FloatArray {
        val oh = h / ph
        val ow = w / pw
        val out = FloatArray(oh * ow * channels)
        val pTotal = ph * pw
        for (oy in 0 until oh) {
            for (ox in 0 until ow) {
                val outBase = (oy * ow + ox) * channels
                for (c in 0 until channels) out[outBase + c] = Float.NEGATIVE_INFINITY
                poolWindow(input, w, channels, oy * ph, ox * pw, pw, pTotal, out, outBase)
            }
        }
        return out
    }

    @Suppress("LongParameterList")
    private fun poolWindow(
        input: FloatArray,
        w: Int,
        channels: Int,
        y0: Int,
        x0: Int,
        pw: Int,
        pTotal: Int,
        out: FloatArray,
        outBase: Int,
    ) {
        for (pIdx in 0 until pTotal) {
            val inBase = ((y0 + pIdx / pw) * w + x0 + pIdx % pw) * channels
            for (c in 0 until channels) {
                out[outBase + c] = max(out[outBase + c], input[inBase + c])
            }
        }
    }

    private fun runGru(seq: FloatArray, dir: CrnnGruDir, reverse: Boolean): Array<FloatArray> {
        val hid = dir.hid
        val inDim = dir.inDim
        val hState = FloatArray(hid)
        val out = Array(TIME_STEPS) { FloatArray(hid) }
        val gi = FloatArray(3 * hid)
        val gh = FloatArray(3 * hid)

        for (step in 0 until TIME_STEPS) {
            val t = if (reverse) TIME_STEPS - 1 - step else step
            matVec(seq, t * inDim, inDim, dir.wIh, dir.bIh, gi, 3 * hid)
            matVec(hState, 0, hid, dir.wHh, dir.bHh, gh, 3 * hid)
            for (j in 0 until hid) {
                val xr = (gi[j] + gh[j]).coerceIn(-30f, 30f)
                val xz = (gi[hid + j] + gh[hid + j]).coerceIn(-30f, 30f)
                val r = (1.0 / (1.0 + exp((-xr).toDouble()))).toFloat()
                val z = (1.0 / (1.0 + exp((-xz).toDouble()))).toFloat()
                val n = tanh((gi[2 * hid + j] + r * gh[2 * hid + j]).toDouble()).toFloat()
                val nextH = (1.0f - z) * n + z * hState[j]
                hState[j] = nextH
                out[t][j] = nextH
            }
        }
        return out
    }

    private fun softmaxHead(feat: FloatArray, m: CrnnSingleModel): FloatArray {
        val logits = FloatArray(m.headOut)
        matVec(feat, 0, m.headIn, m.headWeights, m.headBias, logits, m.headOut)
        var maxL = Float.NEGATIVE_INFINITY
        for (v in logits) if (v > maxL) maxL = v
        var sum = 0f
        for (i in logits.indices) {
            val e = exp((logits[i] - maxL).toDouble()).toFloat()
            logits[i] = e
            sum += e
        }
        for (i in logits.indices) logits[i] /= sum
        return logits
    }

    @Suppress("LongParameterList")
    private fun matVec(
        x: FloatArray,
        xOff: Int,
        inDim: Int,
        w: FloatArray,
        bias: FloatArray,
        out: FloatArray,
        outDim: Int,
    ) {
        for (o in 0 until outDim) {
            var acc = bias[o]
            val wRow = o * inDim
            for (i in 0 until inDim) {
                acc += x[xOff + i] * w[wRow + i]
            }
            out[o] = acc
        }
    }

    private fun decodeCtc(probs: Array<FloatArray>): DecodedSequence {
        val sb = StringBuilder(EXPECTED_DIGITS)
        val slots = ArrayList<DigitSlotScore>(EXPECTED_DIGITS)
        var prev = -1
        var curDigit = 0
        var curP1 = 0f
        var curP2 = 0f
        var curBg = 0f

        for (pr in probs) {
            var c = 0
            for (i in 1 until pr.size) if (pr[i] > pr[c]) c = i
            if (c == BLANK_CLASS) {
                if (prev != -1 && prev != BLANK_CLASS) {
                    slots += DigitSlotScore(curDigit, curP1, curP2, curBg, true, true)
                }
                prev = c
                continue
            }
            val p1 = pr[c]
            var p2 = 0f
            for (d in 0 until DIGIT_CLASSES) if (d != c && pr[d] > p2) p2 = pr[d]
            if (c != prev) {
                if (prev != -1 && prev != BLANK_CLASS) {
                    slots += DigitSlotScore(curDigit, curP1, curP2, curBg, true, true)
                }
                sb.append(('0'.code + c).toChar())
                curDigit = c
                curP1 = p1
                curP2 = p2
                curBg = pr[BLANK_CLASS]
            } else if (p1 > curP1) {
                curP1 = p1
                curP2 = p2
                curBg = pr[BLANK_CLASS]
            }
            prev = c
        }
        if (prev != -1 && prev != BLANK_CLASS) {
            slots += DigitSlotScore(curDigit, curP1, curP2, curBg, true, true)
        }
        return DecodedSequence(sb.toString(), slots)
    }

    companion object {
        const val TARGET_W = 120
        const val TARGET_H = 36
        private const val TIME_STEPS = 30
        private const val EXPECTED_DIGITS = 5
        private const val DIGIT_CLASSES = 10
        private const val BLANK_CLASS = 10
        private const val NUM_CLASSES = 11
        private const val CONV_COUNT = 4
        private const val HEADER_SIZE = 8
        private const val MIN_CONTRAST_RANGE = 16
        private const val MIN_INK_RATIO = 0.01f
        private const val MAX_INK_RATIO = 0.85f

        fun load(bytes: ByteArray): TmCaptchaCrnnModel? {
            if (bytes.size < HEADER_SIZE ||
                bytes[0] != 'T'.code.toByte() ||
                bytes[1] != 'M'.code.toByte() ||
                bytes[2] != 'C'.code.toByte() ||
                bytes[3] != 'R'.code.toByte()
            ) {
                return null
            }
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(4)
            val version = buf.short.toInt() and 0xFFFF
            val numModels = buf.short.toInt() and 0xFFFF
            if (version != 1 || numModels == 0) return null

            val models = ArrayList<CrnnSingleModel>(numModels)
            for (m in 0 until numModels) {
                models += readSingleModel(buf) ?: return null
            }
            return TmCaptchaCrnnModel(models)
        }

        private fun readSingleModel(buf: ByteBuffer): CrnnSingleModel? {
            val convs = (0 until CONV_COUNT).mapNotNull { readConvLayer(buf) }
            val convDimsOk = convs.size == CONV_COUNT &&
                convs[0].cin == 3 && convs[0].cout == 16 && convs[0].kh == 3 && convs[0].kw == 3 &&
                convs[1].cin == 16 && convs[1].cout == 32 && convs[1].kh == 3 && convs[1].kw == 3 &&
                convs[2].cin == 32 && convs[2].cout == 48 && convs[2].kh == 3 && convs[2].kw == 3 &&
                convs[3].cin == 48 && convs[3].cout == 64 && convs[3].kh == 3 && convs[3].kw == 1
            if (!convDimsOk || buf.remaining() < 4) return null
            val inDim = buf.short.toInt() and 0xFFFF
            val hid = buf.short.toInt() and 0xFFFF
            val gruFwd = if (inDim == 64 && hid == 48) readGruDir(buf, inDim, hid) else null
            val gruBwd = if (gruFwd != null) readGruDir(buf, inDim, hid) else null
            val hasHead = gruBwd != null && buf.remaining() >= 8
            val headIn = if (hasHead) buf.short.toInt() and 0xFFFF else 0
            val headOut = if (hasHead) buf.short.toInt() and 0xFFFF else 0
            val headScale = if (hasHead) buf.float else 0f
            val headBytes = headOut * 4 + headOut * headIn
            val headValid = hasHead && headIn == hid * 2 && headOut == NUM_CLASSES && buf.remaining() >= headBytes
            return if (!headValid || gruFwd == null || gruBwd == null) {
                null
            } else {
                val headBias = FloatArray(headOut) { buf.float }
                val headWeights = readScaledI8(buf, headOut * headIn, headScale)
                CrnnSingleModel(convs, gruFwd, gruBwd, headIn, headOut, headBias, headWeights)
            }
        }

        private fun readConvLayer(buf: ByteBuffer): CrnnConvLayer? {
            if (buf.remaining() < 12) return null
            val cin = buf.short.toInt() and 0xFFFF
            val cout = buf.short.toInt() and 0xFFFF
            val kh = buf.short.toInt() and 0xFFFF
            val kw = buf.short.toInt() and 0xFFFF
            val scale = buf.float
            val wLen = cin * kh * kw * cout
            if (buf.remaining() < cout * 4 + wLen) return null
            val biases = FloatArray(cout) { buf.float }
            val weights = readScaledI8(buf, wLen, scale)
            return CrnnConvLayer(cin, cout, kh, kw, biases, weights)
        }

        private fun readGruDir(buf: ByteBuffer, inDim: Int, hid: Int): CrnnGruDir? {
            if (buf.remaining() < 8) return null
            val sIh = buf.float
            val sHh = buf.float
            val gateLen = 3 * hid
            val needBytes = gateLen * 8 + gateLen * inDim + gateLen * hid
            if (buf.remaining() < needBytes) return null
            val bIh = FloatArray(gateLen) { buf.float }
            val bHh = FloatArray(gateLen) { buf.float }
            val wIh = readScaledI8(buf, gateLen * inDim, sIh)
            val wHh = readScaledI8(buf, gateLen * hid, sHh)
            return CrnnGruDir(inDim, hid, bIh, bHh, wIh, wHh)
        }

        private fun readScaledI8(buf: ByteBuffer, count: Int, scale: Float): FloatArray {
            val q = ByteArray(count)
            buf.get(q)
            return FloatArray(count) { i -> q[i].toInt() * scale }
        }
    }
}
