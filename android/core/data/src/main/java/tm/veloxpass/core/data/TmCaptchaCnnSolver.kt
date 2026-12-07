package tm.veloxpass.core.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

internal class CnnLayer(
    val kind: Int,
    val d1: Int,
    val d2: Int,
    val d3: Int,
    val d4: Int,
    val biases: FloatArray,
    val weights: FloatArray,
)

internal class TmCaptchaCnnModel(
    private val models: List<List<CnnLayer>>,
) {
    private class EnsembleOutput(
        val avgLogits: FloatArray,
        val modelsAgree: Boolean,
    )

    fun analyze(
        pixels: IntArray,
        width: Int,
        height: Int,
        strictness: CaptchaSolveStrictness = CaptchaSolveStrictness.STANDARD,
    ): CaptchaPixelAnalysis {
        if (width != TARGET_W || height != TARGET_H || pixels.size < TARGET_W * TARGET_H) {
            return CaptchaPixelAnalysis(null, 0, 0, null, "cnn_bad_dim_${width}x$height")
        }
        if (!hasReadableInk(pixels)) {
            return CaptchaPixelAnalysis(null, 0, 0, null, "cnn_blank_or_solid")
        }
        val xs = IntArray(SCAN_COUNT) { SCAN_START + it * SCAN_STEP }
        val logProbs = Array(SCAN_COUNT) { FloatArray(NUM_CLASSES) }
        val slotScore = FloatArray(SCAN_COUNT)
        val patch = FloatArray(3 * TARGET_H * WIN_W)

        for (t in xs.indices) {
            fillPatchRgb(pixels, xs[t], patch)
            val probs = softmax(forwardEnsemble(patch).avgLogits)
            var bestD = 0
            for (d in 1 until DIGIT_CLASSES) {
                if (probs[d] > probs[bestD]) bestD = d
            }
            for (c in 0 until NUM_CLASSES) {
                logProbs[t][c] = ln((probs[c] + 1e-9f).toDouble()).toFloat()
            }
            slotScore[t] = logProbs[t][bestD] - BG_PENALTY * logProbs[t][BG_CLASS]
        }

        val chosen = runViterbiDp(xs, slotScore)
            ?: return CaptchaPixelAnalysis(null, SCAN_COUNT, 0, null, "cnn_dp_failed")
        return refineAndScore(pixels, xs, chosen, patch, strictness)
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
            val sat = max(r, max(g, b)) - kotlin.math.min(r, kotlin.math.min(g, b))
            if (lum < minLum) minLum = lum
            if (lum > maxLum) maxLum = lum
            if (lum < 195 || sat > 38) darkOrChroma++
        }
        val contrastOk = (maxLum - minLum) >= MIN_CONTRAST_RANGE
        val ratio = darkOrChroma.toFloat() / total.toFloat()
        return contrastOk && ratio in MIN_INK_RATIO..MAX_INK_RATIO
    }

    private fun runViterbiDp(xs: IntArray, slotScore: FloatArray): IntArray? {
        val tCount = xs.size
        val dp = Array(SLOTS) { FloatArray(tCount) { NEG_INF } }
        val prv = Array(SLOTS) { IntArray(tCount) { -1 } }

        for (t in 0 until tCount) {
            if (xs[t] <= MAX_FIRST_X) dp[0][t] = slotScore[t]
        }
        for (k in 1 until SLOTS) {
            for (t in 0 until tCount) {
                val (bestV, bestS) = bestPrevSlot(k, t, xs, dp, slotScore)
                dp[k][t] = bestV
                prv[k][t] = bestS
            }
        }

        var lastT = 0
        for (t in 1 until tCount) {
            if (dp[SLOTS - 1][t] > dp[SLOTS - 1][lastT]) lastT = t
        }
        if (dp[SLOTS - 1][lastT] <= NEG_INF * 0.5f) return null

        val out = IntArray(SLOTS)
        var cur = lastT
        for (k in SLOTS - 1 downTo 0) {
            out[k] = cur
            cur = prv[k][cur]
            if (k > 0 && cur < 0) return null
        }
        return out
    }

    private fun bestPrevSlot(
        k: Int,
        t: Int,
        xs: IntArray,
        dp: Array<FloatArray>,
        slotScore: FloatArray,
    ): Pair<Float, Int> {
        var bestV = NEG_INF
        var bestS = -1
        for (s in 0 until t) {
            val gap = xs[t] - xs[s]
            if (gap !in MIN_GAP..MAX_GAP || dp[k - 1][s] <= NEG_INF * 0.5f) continue
            val v = dp[k - 1][s] + slotScore[t] - GAP_PENALTY * abs(gap - IDEAL_GAP)
            if (v > bestV) {
                bestV = v
                bestS = s
            }
        }
        return bestV to bestS
    }

    private fun refineAndScore(
        pixels: IntArray,
        xs: IntArray,
        chosen: IntArray,
        patch: FloatArray,
        strictness: CaptchaSolveStrictness,
    ): CaptchaPixelAnalysis {
        val sb = StringBuilder(SLOTS)
        val slots = ArrayList<DigitSlotScore>(SLOTS)
        for (k in 0 until SLOTS) {
            val slot = scoreSingleSlot(pixels, xs[chosen[k]], patch)
            slots += slot
            sb.append(('0'.code + slot.bestDigit).toChar())
        }
        val digits = sb.toString()
        val verdict = CaptchaConfidencePolicy.evaluate(digits, slots, strictness)
        return CaptchaPixelAnalysis(
            prediction = if (verdict.accepted) digits else null,
            rawComponents = SCAN_COUNT,
            splitComponents = SLOTS,
            minConfidence = verdict.minConfidence,
            rejectReason = verdict.rejectReason,
        )
    }

    private fun scoreSingleSlot(
        pixels: IntArray,
        cx: Int,
        patch: FloatArray,
    ): DigitSlotScore {
        val avgP = FloatArray(NUM_CLASSES)
        var centerBest = 0
        var centerAgree = true
        for (dx in -1..1) {
            val rx = (cx + dx).coerceIn(4, TARGET_W - 5)
            fillPatchRgb(pixels, rx, patch)
            val ens = forwardEnsemble(patch)
            val probs = softmax(ens.avgLogits)
            for (c in 0 until NUM_CLASSES) {
                avgP[c] += probs[c] / 3f
            }
            if (dx == 0) {
                centerBest = bestDigitIndex(probs)
                centerAgree = ens.modelsAgree
            }
        }
        val bestD = bestDigitIndex(avgP)
        val secondP = secondDigitProb(avgP, bestD)
        return DigitSlotScore(
            bestDigit = bestD,
            bestProb = avgP[bestD],
            secondProb = secondP,
            bgProb = avgP[BG_CLASS],
            modelConsensus = centerAgree,
            shiftStable = centerBest == bestD,
        )
    }

    private fun bestDigitIndex(probs: FloatArray): Int {
        var bestD = 0
        for (d in 1 until DIGIT_CLASSES) {
            if (probs[d] > probs[bestD]) bestD = d
        }
        return bestD
    }

    private fun secondDigitProb(probs: FloatArray, bestD: Int): Float {
        var second = 0f
        for (d in 0 until DIGIT_CLASSES) {
            if (d != bestD && probs[d] > second) second = probs[d]
        }
        return second
    }

    private fun forwardEnsemble(patch: FloatArray): EnsembleOutput {
        val sum = FloatArray(NUM_CLASSES)
        val invM = 1f / models.size.toFloat()
        var firstBest = -1
        var agree = true
        for (layers in models) {
            val logits = forwardSingleModel(patch, layers)
            var modelBest = 0
            for (d in 1 until DIGIT_CLASSES) {
                if (logits[d] > logits[modelBest]) modelBest = d
            }
            if (firstBest < 0) {
                firstBest = modelBest
            } else if (modelBest != firstBest) {
                agree = false
            }
            for (c in 0 until NUM_CLASSES) {
                sum[c] += logits[c] * invM
            }
        }
        return EnsembleOutput(sum, agree)
    }

    private fun forwardSingleModel(patch: FloatArray, layers: List<CnnLayer>): FloatArray {
        var cur = patch
        var curH = TARGET_H
        var curW = WIN_W
        for (idx in layers.indices) {
            val layer = layers[idx]
            if (layer.kind == KIND_CONV2D) {
                val convOut = conv2dRelu(cur, curH, curW, layer)
                cur = maxPool2x2(convOut, layer.d2, curH, curW)
                curH /= 2
                curW /= 2
            } else {
                val applyRelu = idx < layers.lastIndex
                cur = linearForward(cur, layer, applyRelu)
            }
        }
        return cur
    }

    private class Tensor2d(
        val data: FloatArray,
        val h: Int,
        val w: Int,
    ) {
        val hw: Int get() = h * w
    }

    private fun conv2dRelu(input: FloatArray, h: Int, w: Int, layer: CnnLayer): FloatArray {
        val src = Tensor2d(input, h, w)
        val out = FloatArray(layer.d2 * h * w)
        for (oy in 0 until h) {
            for (ox in 0 until w) {
                convPixel(src, oy, ox, layer, out)
            }
        }
        return out
    }

    private fun convPixel(
        src: Tensor2d,
        oy: Int,
        ox: Int,
        layer: CnnLayer,
        out: FloatArray,
    ) {
        val cin = layer.d1
        val cout = layer.d2
        val hw = src.hw
        val outBase = oy * src.w + ox
        val biases = layer.biases
        for (co in 0 until cout) {
            var acc = biases[co]
            for (c in 0 until cin) {
                acc += convChannelSum(src, oy, ox, c, co, layer)
            }
            out[co * hw + outBase] = if (acc > 0f) acc else 0f
        }
    }

    private fun convChannelSum(
        src: Tensor2d,
        oy: Int,
        ox: Int,
        c: Int,
        co: Int,
        layer: CnnLayer,
    ): Float {
        val h = src.h
        val w = src.w
        val cout = layer.d2
        val cOffset = c * src.hw
        val data = src.data
        val weights = layer.weights
        var acc = 0f
        for (kIdx in 0 until 9) {
            val dy = kIdx / 3
            val dx = kIdx % 3
            val iy = oy + dy - 1
            val ix = ox + dx - 1
            if (iy in 0 until h && ix in 0 until w) {
                val wRow = c * 9 + kIdx
                acc += data[cOffset + iy * w + ix] * weights[wRow * cout + co]
            }
        }
        return acc
    }

    private fun maxPool2x2(input: FloatArray, channels: Int, h: Int, w: Int): FloatArray {
        val oh = h / 2
        val ow = w / 2
        val hw = h * w
        val ohw = oh * ow
        val out = FloatArray(channels * ohw)
        for (c in 0 until channels) {
            val inBase = c * hw
            val outBase = c * ohw
            for (oy in 0 until oh) {
                val iy = oy * 2
                for (ox in 0 until ow) {
                    val ix = ox * 2
                    val p0 = input[inBase + iy * w + ix]
                    val p1 = input[inBase + iy * w + ix + 1]
                    val p2 = input[inBase + (iy + 1) * w + ix]
                    val p3 = input[inBase + (iy + 1) * w + ix + 1]
                    out[outBase + oy * ow + ox] = max(max(p0, p1), max(p2, p3))
                }
            }
        }
        return out
    }

    private fun linearForward(input: FloatArray, layer: CnnLayer, applyRelu: Boolean): FloatArray {
        val inDim = layer.d1
        val outDim = layer.d2
        val out = FloatArray(outDim)
        val weights = layer.weights
        val biases = layer.biases
        for (j in 0 until outDim) {
            var acc = biases[j]
            var wOff = j
            for (i in 0 until inDim) {
                acc += input[i] * weights[wOff]
                wOff += outDim
            }
            out[j] = if (applyRelu && acc < 0f) 0f else acc
        }
        return out
    }

    private fun fillPatchRgb(pixels: IntArray, cx: Int, dst: FloatArray) {
        val x0 = cx - HALF_W
        val plane = TARGET_H * WIN_W
        for (y in 0 until TARGET_H) {
            val rowOff = y * TARGET_W
            val outRow = y * WIN_W
            for (dx in 0 until WIN_W) {
                val sx = (x0 + dx).coerceIn(0, TARGET_W - 1)
                val c = pixels[rowOff + sx]
                val r = ((c ushr 16) and 0xFF) / 127.5f - 1.0f
                val g = ((c ushr 8) and 0xFF) / 127.5f - 1.0f
                val b = (c and 0xFF) / 127.5f - 1.0f
                dst[outRow + dx] = r
                dst[plane + outRow + dx] = g
                dst[2 * plane + outRow + dx] = b
            }
        }
    }

    private fun softmax(logits: FloatArray): FloatArray {
        var maxL = Float.NEGATIVE_INFINITY
        for (v in logits) {
            if (v > maxL) maxL = v
        }
        var sum = 0f
        val out = FloatArray(logits.size)
        for (i in logits.indices) {
            val e = exp((logits[i] - maxL).toDouble()).toFloat()
            out[i] = e
            sum += e
        }
        for (i in out.indices) {
            out[i] /= sum
        }
        return out
    }

    companion object {
        const val TARGET_W = 120
        const val TARGET_H = 36
        private const val WIN_W = 22
        private const val HALF_W = 11
        private const val SCAN_START = 6
        private const val SCAN_STEP = 2
        private const val SCAN_COUNT = 55
        private const val SLOTS = 5
        private const val DIGIT_CLASSES = 10
        private const val BG_CLASS = 10
        private const val NUM_CLASSES = 11
        private const val MAX_FIRST_X = 28
        private const val MIN_GAP = 12
        private const val MAX_GAP = 32
        private const val IDEAL_GAP = 21
        private const val GAP_PENALTY = 0.01f
        private const val BG_PENALTY = 0.5f
        private const val NEG_INF = -1e9f
        private const val MIN_CONTRAST_RANGE = 16
        private const val MIN_INK_RATIO = 0.01f
        private const val MAX_INK_RATIO = 0.85f
        private const val KIND_CONV2D = 1
        private const val HEADER_SIZE = 8

        fun load(bytes: ByteArray): TmCaptchaCnnModel? {
            if (bytes.size < HEADER_SIZE ||
                bytes[0] != 'T'.code.toByte() ||
                bytes[1] != 'M'.code.toByte() ||
                bytes[2] != 'C'.code.toByte() ||
                bytes[3] != 'N'.code.toByte()
            ) {
                return null
            }
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(4)
            val version = buf.short.toInt() and 0xFFFF
            val numModels = buf.short.toInt() and 0xFFFF
            if (version != 1 || numModels == 0) return null

            val models = ArrayList<List<CnnLayer>>(numModels)
            for (m in 0 until numModels) {
                val layers = readModelLayers(buf) ?: return null
                models += layers
            }
            return TmCaptchaCnnModel(models)
        }

        private fun readModelLayers(buf: ByteBuffer): List<CnnLayer>? {
            if (buf.remaining() < 2) return null
            val nLayers = buf.short.toInt() and 0xFFFF
            val layers = ArrayList<CnnLayer>(nLayers)
            for (l in 0 until nLayers) {
                if (buf.remaining() < 13) return null
                val kind = buf.get().toInt() and 0xFF
                val d1 = buf.short.toInt() and 0xFFFF
                val d2 = buf.short.toInt() and 0xFFFF
                val d3 = buf.short.toInt() and 0xFFFF
                val d4 = buf.short.toInt() and 0xFFFF
                val scale = buf.float
                if (buf.remaining() < d2 * 4) return null
                val biases = FloatArray(d2) { buf.float }
                val wCount = if (kind == KIND_CONV2D) d1 * d3 * d4 * d2 else d1 * d2
                if (buf.remaining() < wCount) return null
                val q = ByteArray(wCount)
                buf.get(q)
                val weights = FloatArray(wCount) { i -> q[i].toInt() * scale }
                layers += CnnLayer(kind, d1, d2, d3, d4, biases, weights)
            }
            return layers
        }
    }
}
