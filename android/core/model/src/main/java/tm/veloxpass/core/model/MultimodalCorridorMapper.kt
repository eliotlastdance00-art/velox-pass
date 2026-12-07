package tm.veloxpass.core.model

data class CrossModeCorridor(
    val targetMode: TransportVertical,
    val originId: String,
    val destinationId: String,
)

object MultimodalCorridorMapper {
    private val airToRail = mapOf(
        "ASB" to "17",
        "KRW" to "4",
        "BKN" to "8",
        "TAZ" to "27",
        "MYP" to "32",
        "CRZ" to "49",
        "KEA" to "70",
    )

    private val railToAir = airToRail.entries.associate { (air, rail) -> rail to air }

    fun findCrossModeCorridor(
        currentMode: TransportVertical,
        originId: String,
        destinationId: String,
    ): CrossModeCorridor? {
        val normOrig = originId.trim().uppercase()
        val normDest = destinationId.trim().uppercase()
        if (normOrig.isEmpty() || normDest.isEmpty() || normOrig == normDest) return null
        val (targetMode, table) = when (currentMode) {
            TransportVertical.AIR -> TransportVertical.RAIL to airToRail
            TransportVertical.RAIL -> TransportVertical.AIR to railToAir
        }
        val mappedOrig = table[normOrig]
        val mappedDest = table[normDest]
        return if (mappedOrig != null && mappedDest != null) {
            CrossModeCorridor(targetMode, mappedOrig, mappedDest)
        } else {
            null
        }
    }
}
