package tm.veloxpass.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultimodalCorridorMapperTest {
    @Test
    fun mapsDomesticAirCorridorToRailAndBack() {
        val toRail = MultimodalCorridorMapper.findCrossModeCorridor(
            currentMode = TransportVertical.AIR,
            originId = "ASB",
            destinationId = "CRZ",
        )
        assertEquals(
            CrossModeCorridor(TransportVertical.RAIL, "17", "49"),
            toRail,
        )

        val toAir = MultimodalCorridorMapper.findCrossModeCorridor(
            currentMode = TransportVertical.RAIL,
            originId = "17",
            destinationId = "49",
        )
        assertEquals(
            CrossModeCorridor(TransportVertical.AIR, "ASB", "CRZ"),
            toAir,
        )
    }

    @Test
    fun returnsNullForInternationalAirRoutes() {
        assertNull(
            MultimodalCorridorMapper.findCrossModeCorridor(
                currentMode = TransportVertical.AIR,
                originId = "ASB",
                destinationId = "IST",
            ),
        )
    }
}
