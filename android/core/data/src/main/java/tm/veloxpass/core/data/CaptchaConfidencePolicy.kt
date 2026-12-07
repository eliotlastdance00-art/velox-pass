package tm.veloxpass.core.data

import kotlin.math.min

enum class CaptchaSolveStrictness {
    STANDARD,
    STRICT,
}

internal data class DigitSlotScore(
    val bestDigit: Int,
    val bestProb: Float,
    val secondProb: Float,
    val bgProb: Float,
    val modelConsensus: Boolean,
    val shiftStable: Boolean,
) {
    val margin: Float get() = bestProb - secondProb
}

internal data class ConfidenceVerdict(
    val accepted: Boolean,
    val minConfidence: Float,
    val minMargin: Float,
    val jointConfidence: Float,
    val maxBgProb: Float,
    val rejectReason: String,
)

internal object CaptchaConfidencePolicy {
    private const val STANDARD_MIN_DIGIT_CONF = 0.65f
    private const val STANDARD_MIN_MARGIN = 0.25f
    private const val STANDARD_MIN_JOINT_CONF = 0.30f
    private const val STANDARD_MAX_BG_PROB = 0.18f

    private const val STRICT_MIN_DIGIT_CONF = 0.72f
    private const val STRICT_MIN_MARGIN = 0.35f
    private const val STRICT_MIN_JOINT_CONF = 0.45f
    private const val STRICT_MAX_BG_PROB = 0.12f

    private data class AggregatedMetrics(
        val digits: String,
        val minConf: Float,
        val minMargin: Float,
        val jointConf: Float,
        val maxBg: Float,
        val allConsensus: Boolean,
        val allShiftStable: Boolean,
    )

    fun evaluate(
        digits: String,
        slots: List<DigitSlotScore>,
        strictness: CaptchaSolveStrictness,
    ): ConfidenceVerdict {
        if (slots.isEmpty()) {
            return ConfidenceVerdict(false, 0f, 0f, 0f, 1f, "cnn_empty_slots")
        }
        var minConf = 1f
        var minMargin = 1f
        var jointConf = 1f
        var maxBg = 0f
        var allConsensus = true
        var allShiftStable = true

        for (slot in slots) {
            minConf = min(minConf, slot.bestProb)
            minMargin = min(minMargin, slot.margin)
            jointConf *= slot.bestProb
            if (slot.bgProb > maxBg) maxBg = slot.bgProb
            if (!slot.modelConsensus) allConsensus = false
            if (!slot.shiftStable) allShiftStable = false
        }

        val metrics = AggregatedMetrics(
            digits = digits,
            minConf = minConf,
            minMargin = minMargin,
            jointConf = jointConf,
            maxBg = maxBg,
            allConsensus = allConsensus,
            allShiftStable = allShiftStable,
        )
        val reason = rejectionReason(metrics, strictness)
        return ConfidenceVerdict(
            accepted = reason == "ok",
            minConfidence = minConf,
            minMargin = minMargin,
            jointConfidence = jointConf,
            maxBgProb = maxBg,
            rejectReason = reason,
        )
    }

    private fun rejectionReason(
        metrics: AggregatedMetrics,
        strictness: CaptchaSolveStrictness,
    ): String {
        val isStrict = strictness == CaptchaSolveStrictness.STRICT
        val confThreshold = if (isStrict) STRICT_MIN_DIGIT_CONF else STANDARD_MIN_DIGIT_CONF
        val marginThreshold = if (isStrict) STRICT_MIN_MARGIN else STANDARD_MIN_MARGIN
        val jointThreshold = if (isStrict) STRICT_MIN_JOINT_CONF else STANDARD_MIN_JOINT_CONF
        val bgThreshold = if (isStrict) STRICT_MAX_BG_PROB else STANDARD_MAX_BG_PROB
        val digits = metrics.digits

        return when {
            !metrics.allConsensus -> "cnn_disagree($digits)"
            isStrict && !metrics.allShiftStable -> "cnn_shift_unstable($digits)"
            metrics.maxBg > bgThreshold -> "cnn_high_bg=${"%.2f".format(metrics.maxBg)}($digits)"
            metrics.minMargin < marginThreshold -> {
                "cnn_low_margin=${"%.2f".format(metrics.minMargin)}($digits)"
            }
            metrics.minConf < confThreshold -> {
                "cnn_low_conf=${"%.2f".format(metrics.minConf)}($digits)"
            }
            metrics.jointConf < jointThreshold -> {
                "cnn_low_joint=${"%.2f".format(metrics.jointConf)}($digits)"
            }
            else -> "ok"
        }
    }
}
