package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmCaptchaAutoSolverTest {

    @Test
    fun removesThinDiagonalCrossingLineWhilePreservingThickDigitStrokes() {
        val w = 80
        val h = 40
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Draw a thick 5px vertical stroke block (digit-like)
        for (y in 8 until 32) {
            for (x in 20 until 26) {
                pixels[y * w + x] = 0xFF1A2B5C.toInt()
            }
        }
        // Draw a 1px horizontal/diagonal noise line across the empty right side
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
    fun solvesSyntheticFiveDigitCaptchaWithStrikethroughLine() {
        val patterns = mapOf(
            '0' to listOf("1111", "1001", "1001", "1001", "1001", "1111"),
            '1' to listOf("0110", "1110", "0110", "0110", "0110", "1111"),
            '2' to listOf("1111", "0001", "1111", "1000", "1000", "1111"),
            '4' to listOf("1001", "1001", "1111", "0001", "0001", "0001"),
            '7' to listOf("1111", "0001", "0010", "0100", "0100", "0100"),
            '9' to listOf("1111", "1001", "1111", "0001", "0001", "1111"),
        )
        val templates = patterns.map { (ch, rows) ->
            DigitTemplate(ch, rasterizePattern(rows))
        }

        val w = 220
        val h = 72
        val pixels = IntArray(w * h) { 0xFFF4F6F8.toInt() }
        val code = "24297"
        code.forEachIndexed { idx, ch ->
            drawPattern(pixels, w, xOffset = 14 + idx * 40, yOffset = 14, scaleX = 6, scaleY = 7, patterns.getValue(ch))
        }
        // Overlay a 1px strikethrough line
        for (x in 6 until w - 6) {
            val y = 20 + (x * 22) / w
            pixels[y * w + x] = 0xFF1F7A3E.toInt()
        }

        val solved = CaptchaPixelCore.solveFromArgb(pixels, w, h, templates)
        assertEquals("24297", solved)
    }

    @Test
    fun returnsNullOnBlankOrAmbiguousImage() {
        val w = 100
        val h = 40
        val blank = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        val templates = listOf(DigitTemplate('0', IntArray(CaptchaPixelCore.GRID_W * CaptchaPixelCore.GRID_H) { 1 }))
        assertNull(CaptchaPixelCore.solveFromArgb(blank, w, h, templates))
    }

    private fun rasterizePattern(rows: List<String>): IntArray {
        val gw = CaptchaPixelCore.GRID_W
        val gh = CaptchaPixelCore.GRID_H
        val out = IntArray(gw * gh)
        for (gy in 0 until gh) {
            val row = rows[(gy * rows.size) / gh]
            for (gx in 0 until gw) {
                if (row[(gx * row.length) / gw] == '1') {
                    out[gy * gw + gx] = 1
                }
            }
        }
        return out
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
