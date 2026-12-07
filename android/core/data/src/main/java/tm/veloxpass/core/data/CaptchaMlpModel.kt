package tm.veloxpass.core.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

internal class CaptchaMlpLayer(
    val inDim: Int,
    val outDim: Int,
    val scale: Float,
    val biases: FloatArray,
    val weights: ByteArray,
)

internal data class DigitPrediction(
    val digit: Int,
    val confidence: Float,
    val margin: Float,
)

internal class CaptchaMlpModel(
    private val layers: List<CaptchaMlpLayer>,
) {
    fun predictDigit(features: FloatArray): Pair<Int, Float>? =
        predictDigitWithMargin(features)?.let { it.digit to it.confidence }

    fun predictDigitWithMargin(features: FloatArray): DigitPrediction? {
        if (layers.isEmpty() || features.size != layers[0].inDim) return null
        var act = features
        for (idx in layers.indices) {
            val layer = layers[idx]
            val next = FloatArray(layer.outDim)
            val isLast = idx == layers.lastIndex
            forwardLayer(act, layer, next, applyRelu = !isLast)
            act = next
        }
        return softmaxWithMargin(act)
    }

    private fun forwardLayer(
        input: FloatArray,
        layer: CaptchaMlpLayer,
        output: FloatArray,
        applyRelu: Boolean,
    ) {
        val outDim = layer.outDim
        val scale = layer.scale
        val biases = layer.biases
        val weights = layer.weights
        for (j in 0 until outDim) {
            var acc = biases[j]
            var wOff = j
            for (i in input.indices) {
                val xi = input[i]
                if (xi != 0f) {
                    acc += xi * (weights[wOff].toInt() * scale)
                }
                wOff += outDim
            }
            output[j] = if (applyRelu && acc < 0f) 0f else acc
        }
    }

    private fun softmaxWithMargin(logits: FloatArray): DigitPrediction {
        var maxLogit = Float.NEGATIVE_INFINITY
        for (v in logits) {
            if (v > maxLogit) maxLogit = v
        }
        var sumExp = 0f
        val exps = FloatArray(logits.size)
        for (i in logits.indices) {
            val e = exp((logits[i] - maxLogit).toDouble()).toFloat()
            exps[i] = e
            sumExp += e
        }
        var bestIdx = 0
        var bestProb = 0f
        var secondProb = 0f
        for (i in exps.indices) {
            val p = exps[i] / sumExp
            if (p > bestProb) {
                secondProb = bestProb
                bestProb = p
                bestIdx = i
            } else if (p > secondProb) {
                secondProb = p
            }
        }
        return DigitPrediction(bestIdx, bestProb, bestProb - secondProb)
    }

    companion object {
        fun load(bytes: ByteArray): CaptchaMlpModel? {
            if (bytes.size < 16) return null
            if (bytes[0] != 'T'.code.toByte() ||
                bytes[1] != 'M'.code.toByte() ||
                bytes[2] != 'C'.code.toByte() ||
                bytes[3] != 'P'.code.toByte()
            ) {
                return null
            }
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(4)
            val numLayers = buf.short.toInt() and 0xFFFF
            val layers = ArrayList<CaptchaMlpLayer>(numLayers)
            for (l in 0 until numLayers) {
                if (buf.remaining() < 8) return null
                val inDim = buf.short.toInt() and 0xFFFF
                val outDim = buf.short.toInt() and 0xFFFF
                val scale = buf.float
                val biases = FloatArray(outDim) { buf.float }
                val wCount = inDim * outDim
                if (buf.remaining() < wCount) return null
                val weights = ByteArray(wCount)
                buf.get(weights)
                layers += CaptchaMlpLayer(inDim, outDim, scale, biases, weights)
            }
            return CaptchaMlpModel(layers)
        }
    }
}
