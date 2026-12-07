package tm.veloxpass.core.data

import java.util.ArrayDeque
import kotlin.math.max
import kotlin.math.min

internal data class CaptchaPixelAnalysis(
    val prediction: String?,
    val rawComponents: Int,
    val splitComponents: Int,
    val minConfidence: Float?,
    val rejectReason: String,
)

internal object CaptchaPixelCore {
    const val GRID_W = 16
    const val GRID_H = 24
    private const val MIN_MODEL_CONFIDENCE_STANDARD = 0.68f
    private const val MIN_MODEL_CONFIDENCE_STRICT = 0.75f
    private const val MIN_MODEL_MARGIN_STANDARD = 0.22f
    private const val MIN_MODEL_MARGIN_STRICT = 0.30f

    fun solveWithModel(
        pixels: IntArray,
        width: Int,
        height: Int,
        model: CaptchaMlpModel,
        strictness: CaptchaSolveStrictness = CaptchaSolveStrictness.STANDARD,
    ): String? = analyzeWithModel(pixels, width, height, model, strictness).prediction

    fun analyzeWithModel(
        pixels: IntArray,
        width: Int,
        height: Int,
        model: CaptchaMlpModel,
        strictness: CaptchaSolveStrictness = CaptchaSolveStrictness.STANDARD,
    ): CaptchaPixelAnalysis {
        if (width < 24 || height < 16) {
            return CaptchaPixelAnalysis(null, 0, 0, null, "too_small_${width}x$height")
        }
        val mask = buildForegroundMask(pixels, width, height)
        val clean = removeThinLines(mask, width, height)
        val rawComps = extractComponents(clean, width, height)
        if (rawComps.isEmpty()) {
            return CaptchaPixelAnalysis(null, 0, 0, null, "no_components")
        }

        val splitComps = splitWideComponents(filterDominantComponents(rawComps), clean, width)
        if (splitComps.size !in 4..6) {
            return CaptchaPixelAnalysis(
                prediction = null,
                rawComponents = rawComps.size,
                splitComponents = splitComps.size,
                minConfidence = null,
                rejectReason = "comp_count=${splitComps.size}(raw=${rawComps.size})",
            )
        }

        return scoreComponents(splitComps, rawComps.size, pixels, width, height, model, strictness)
    }

    private fun scoreComponents(
        splitComps: List<GlyphComp>,
        rawCount: Int,
        pixels: IntArray,
        width: Int,
        height: Int,
        model: CaptchaMlpModel,
        strictness: CaptchaSolveStrictness,
    ): CaptchaPixelAnalysis {
        val ink = buildSoftInkMap(pixels)
        val sb = StringBuilder(splitComps.size)
        var minConf = 1f
        var minMargin = 1f
        for (comp in splitComps) {
            val feat = extractSoftFeatures(comp, ink, width, height)
            val pred = model.predictDigitWithMargin(feat)
                ?: return CaptchaPixelAnalysis(null, rawCount, splitComps.size, null, "predict_null")
            if (pred.confidence < minConf) minConf = pred.confidence
            if (pred.margin < minMargin) minMargin = pred.margin
            sb.append(('0'.code + pred.digit).toChar())
        }
        val digits = sb.toString()
        val isStrict = strictness == CaptchaSolveStrictness.STRICT
        val confGate = if (isStrict) MIN_MODEL_CONFIDENCE_STRICT else MIN_MODEL_CONFIDENCE_STANDARD
        val marginGate = if (isStrict) MIN_MODEL_MARGIN_STRICT else MIN_MODEL_MARGIN_STANDARD
        val reason = when {
            minMargin < marginGate -> "low_margin=${"%.2f".format(minMargin)}($digits)"
            minConf < confGate -> "low_conf=${"%.2f".format(minConf)}($digits)"
            else -> "ok"
        }
        return CaptchaPixelAnalysis(
            prediction = if (reason == "ok") digits else null,
            rawComponents = rawCount,
            splitComponents = splitComps.size,
            minConfidence = minConf,
            rejectReason = reason,
        )
    }

    internal fun buildForegroundMask(pixels: IntArray, width: Int, height: Int): BooleanArray {
        val mask = BooleanArray(width * height)
        for (i in mask.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (r * 3 + g * 6 + b) / 10
            val sat = max(r, max(g, b)) - min(r, min(g, b))
            if (lum < 195 || sat > 38) {
                mask[i] = true
            }
        }
        return mask
    }

    internal fun buildSoftInkMap(pixels: IntArray): FloatArray {
        val ink = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (r * 3 + g * 6 + b) / 10f
            val sat = (max(r, max(g, b)) - min(r, min(g, b))).toFloat()
            val inkLum = ((215f - lum) / 140f).coerceIn(0f, 1f)
            val inkSat = ((sat - 24f) / 110f).coerceIn(0f, 1f)
            ink[i] = max(inkLum, inkSat)
        }
        return ink
    }

    internal fun removeThinLines(mask: BooleanArray, width: Int, height: Int): BooleanArray {
        val minThick = max(2, height / 18)
        val clean = BooleanArray(mask.size)
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                if (!mask[rowOff + x]) continue
                if (verticalRun(mask, width, height, x, y, minThick) >= minThick &&
                    horizontalRun(mask, width, x, y, minThick) >= minThick
                ) {
                    clean[rowOff + x] = true
                }
            }
        }
        return clean
    }

    private fun verticalRun(
        mask: BooleanArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        cap: Int,
    ): Int {
        var count = 1
        var yy = y - 1
        while (yy >= 0 && mask[yy * width + x] && count < cap) {
            count++
            yy--
        }
        yy = y + 1
        while (yy < height && mask[yy * width + x] && count < cap) {
            count++
            yy++
        }
        return count
    }

    private fun horizontalRun(
        mask: BooleanArray,
        width: Int,
        x: Int,
        y: Int,
        cap: Int,
    ): Int {
        val rowOff = y * width
        var count = 1
        var xx = x - 1
        while (xx >= 0 && mask[rowOff + xx] && count < cap) {
            count++
            xx--
        }
        xx = x + 1
        while (xx < width && mask[rowOff + xx] && count < cap) {
            count++
            xx++
        }
        return count
    }

    internal data class GlyphComp(
        val x0: Int,
        val y0: Int,
        val x1: Int,
        val y1: Int,
        val pts: List<Int>,
    ) {
        val bw: Int get() = x1 - x0 + 1
        val bh: Int get() = y1 - y0 + 1
    }

    private fun extractComponents(clean: BooleanArray, width: Int, height: Int): List<GlyphComp> {
        val visited = BooleanArray(clean.size)
        val minPts = max(12, (height * height) / 60)
        val minH = max(8, height / 4)
        val out = ArrayList<GlyphComp>(8)
        val queue = ArrayDeque<Int>(256)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x
                if (!clean[idx] || visited[idx]) continue
                val comp = floodComponent(clean, visited, queue, width, height, idx)
                if (comp.pts.size >= minPts && comp.bh >= minH) {
                    out += comp
                }
            }
        }
        return out
    }

    private fun floodComponent(
        clean: BooleanArray,
        visited: BooleanArray,
        queue: ArrayDeque<Int>,
        width: Int,
        height: Int,
        startIdx: Int,
    ): GlyphComp {
        queue.clear()
        queue.add(startIdx)
        visited[startIdx] = true
        val pts = ArrayList<Int>(256)
        var x0 = width
        var y0 = height
        var x1 = 0
        var y1 = 0

        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            pts += cur
            val cx = cur % width
            val cy = cur / width
            x0 = min(x0, cx)
            y0 = min(y0, cy)
            x1 = max(x1, cx)
            y1 = max(y1, cy)
            enqueueNeighbors(clean, visited, queue, width, height, cx, cy)
        }
        return GlyphComp(x0, y0, x1, y1, pts)
    }

    private fun enqueueNeighbors(
        clean: BooleanArray,
        visited: BooleanArray,
        queue: ArrayDeque<Int>,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
    ) {
        for (dy in -1..1) {
            val ny = cy + dy
            if (ny !in 0 until height) continue
            for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = cx + dx
                if (nx !in 0 until width) continue
                val nIdx = ny * width + nx
                if (clean[nIdx] && !visited[nIdx]) {
                    visited[nIdx] = true
                    queue.add(nIdx)
                }
            }
        }
    }

    private fun filterDominantComponents(raw: List<GlyphComp>): List<GlyphComp> {
        val heights = raw.map { it.bh }.sorted()
        val areas = raw.map { it.pts.size }.sorted()
        val refH = heights[heights.size / 2].toFloat()
        val refA = areas[areas.size / 2].toFloat()
        return raw
            .filter { it.bh >= refH * 0.58f && it.pts.size >= refA * 0.30f }
            .sortedBy { it.x0 }
    }

    private fun splitWideComponents(
        comps: List<GlyphComp>,
        clean: BooleanArray,
        width: Int,
    ): List<GlyphComp> {
        val out = ArrayList<GlyphComp>(comps.size + 2)
        for (comp in comps) {
            if (comp.bw <= comp.bh * 1.15f) {
                out += comp
                continue
            }
            val splitX = findVerticalValley(comp, clean, width)
            val leftPts = comp.pts.filter { (it % width) <= splitX }
            val rightPts = comp.pts.filter { (it % width) > splitX }
            buildSubComp(leftPts, width)?.let(out::add)
            buildSubComp(rightPts, width)?.let(out::add)
        }
        return out
    }

    private fun findVerticalValley(comp: GlyphComp, clean: BooleanArray, width: Int): Int {
        val midStart = comp.x0 + (comp.bw * 30) / 100
        val midEnd = comp.x0 + (comp.bw * 70) / 100
        var splitX = (comp.x0 + comp.x1) / 2
        var bestColCount = Int.MAX_VALUE
        for (x in midStart..midEnd) {
            var colCount = 0
            for (y in comp.y0..comp.y1) {
                if (clean[y * width + x]) colCount++
            }
            if (colCount < bestColCount) {
                bestColCount = colCount
                splitX = x
            }
        }
        return splitX
    }

    private fun buildSubComp(pts: List<Int>, width: Int): GlyphComp? {
        if (pts.isEmpty()) return null
        var x0 = width
        var y0 = Int.MAX_VALUE
        var x1 = 0
        var y1 = 0
        for (p in pts) {
            val x = p % width
            val y = p / width
            x0 = min(x0, x)
            y0 = min(y0, y)
            x1 = max(x1, x)
            y1 = max(y1, y)
        }
        return GlyphComp(x0, y0, x1, y1, pts)
    }

    internal fun extractSoftFeatures(
        comp: GlyphComp,
        ink: FloatArray,
        width: Int,
        height: Int,
    ): FloatArray {
        val bw = max(1, comp.bw)
        val bh = max(1, comp.bh)
        val dilated = buildDilatedBoxMask(comp, bw, bh, width)
        val patch = FloatArray(bw * bh)
        for (py in 0 until bh) {
            val sy = min(height - 1, comp.y0 + py)
            for (px in 0 until bw) {
                if (dilated[py * bw + px]) {
                    patch[py * bw + px] = ink[sy * width + (comp.x0 + px)]
                }
            }
        }
        return poolPatchToFeatures(patch, bw, bh)
    }

    private fun buildDilatedBoxMask(
        comp: GlyphComp,
        bw: Int,
        bh: Int,
        stride: Int,
    ): BooleanArray {
        val dilated = BooleanArray(bw * bh)
        for (p in comp.pts) {
            val lx = (p % stride) - comp.x0
            val ly = (p / stride) - comp.y0
            for (dy in -1..1) {
                val ny = ly + dy
                if (ny !in 0 until bh) continue
                for (dx in -1..1) {
                    val nx = lx + dx
                    if (nx in 0 until bw) {
                        dilated[ny * bw + nx] = true
                    }
                }
            }
        }
        return dilated
    }

    private fun poolPatchToFeatures(patch: FloatArray, bw: Int, bh: Int): FloatArray {
        val feats = FloatArray(GRID_W * GRID_H + 1)
        val cnt = IntArray(GRID_W * GRID_H)
        for (py in 0 until bh) {
            val gy = min(GRID_H - 1, (py * GRID_H) / bh)
            for (px in 0 until bw) {
                val gx = min(GRID_W - 1, (px * GRID_W) / bw)
                val gIdx = gy * GRID_W + gx
                feats[gIdx] += patch[py * bw + px]
                cnt[gIdx]++
            }
        }
        for (gy in 0 until GRID_H) {
            val sy = min(bh - 1, (gy * bh) / GRID_H)
            for (gx in 0 until GRID_W) {
                val gIdx = gy * GRID_W + gx
                if (cnt[gIdx] > 0) {
                    feats[gIdx] /= cnt[gIdx].toFloat()
                } else {
                    val sx = min(bw - 1, (gx * bw) / GRID_W)
                    feats[gIdx] = patch[sy * bw + sx]
                }
            }
        }
        feats[GRID_W * GRID_H] = min(2.0f, bw.toFloat() / bh.toFloat())
        return feats
    }
}
