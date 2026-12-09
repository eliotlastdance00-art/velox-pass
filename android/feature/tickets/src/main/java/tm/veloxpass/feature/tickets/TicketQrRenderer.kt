package tm.veloxpass.feature.tickets

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Renders the boarding QR locally, so a ticket works at a gate with no network.
 *
 * The payload is produced by the provider; this file only turns text into pixels
 * and adds the quiet zone a scanner needs. Pure enough to unit test the matrix.
 */
internal object TicketQrRenderer {
    /** Scanners need a light margin around the code or they fail on a dark screen. */
    const val DEFAULT_SIZE_PX = 512
    const val QUIET_ZONE_PX = 24

    /** The exact text encoded into the QR. Never empty (falls back to the PNR). */
    fun payloadFor(qrPayload: String, bookingReference: String): String {
        val direct = qrPayload.trim()
        if (direct.isNotEmpty()) return direct
        return bookingReference.trim()
    }

    fun render(payload: String, sizePx: Int = DEFAULT_SIZE_PX): Bitmap? {
        val text = payload.trim()
        if (text.isEmpty() || sizePx <= 0) return null
        return runCatching {
            val inner = (sizePx - QUIET_ZONE_PX * 2).coerceAtLeast(1)
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, inner, inner)
            val pixels = IntArray(sizePx * sizePx) { Color.WHITE }
            for (y in 0 until inner) {
                val rowOffset = (y + QUIET_ZONE_PX) * sizePx + QUIET_ZONE_PX
                for (x in 0 until inner) {
                    if (matrix.get(x, y)) pixels[rowOffset + x] = Color.BLACK
                }
            }
            Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }
}
