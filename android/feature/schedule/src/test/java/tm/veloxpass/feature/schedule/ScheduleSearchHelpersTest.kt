package tm.veloxpass.feature.schedule

import org.junit.Assert.assertEquals
import org.junit.Test
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.StationItem

class ScheduleSearchHelpersTest {
    @Test
    fun resolvesDefaultRailAndAirRoutesWithFallbackAndCatalog() {
        val railFallback = defaultRailRoute(emptyList(), AppLanguage.TK)
        assertEquals("17", railFallback.originId)
        assertEquals("Aşgabat", railFallback.originLabel)
        assertEquals("4", railFallback.destinationId)
        assertEquals("Ашхабад", defaultRailRoute(emptyList(), AppLanguage.RU).originLabel)
        assertEquals("Ashgabat", defaultRailRoute(emptyList(), AppLanguage.EN).originLabel)

        val stations = listOf(
            StationItem(17L, "Aşgabat", "Ашхабад", "Ashgabat"),
            StationItem(4L, "Türkmenbaşy", "Туркменбаши", "Turkmenbashy"),
        )
        val railLocalized = defaultRailRoute(stations, AppLanguage.RU)
        assertEquals("17", railLocalized.originId)
        assertEquals("Ашхабад", railLocalized.originLabel)
        assertEquals("4", railLocalized.destinationId)
        assertEquals("Туркменбаши", railLocalized.destinationLabel)

        val airFallback = defaultAirRoute(emptyList(), AppLanguage.EN)
        assertEquals("ASB", airFallback.originId)
        assertEquals("KRW", airFallback.destinationId)

        val airports = listOf(
            AirportItem("ASB", "Aşgabat", "Ашхабад", "Ashgabat", "Aşgabat", "Ашхабад", "Ashgabat"),
            AirportItem(
                code = "KRW",
                titleTk = "Türkmenbaşy",
                titleRu = "Туркменбаши",
                titleEn = "Turkmenbashy",
                cityTk = "Türkmenbaşy",
                cityRu = "Туркменбаши",
                cityEn = "Turkmenbashy",
            ),
        )
        val airLocalized = defaultAirRoute(airports, AppLanguage.EN)
        assertEquals("Ashgabat (ASB)", airLocalized.originLabel)
        assertEquals("Turkmenbashy (KRW)", airLocalized.destinationLabel)
    }
}
