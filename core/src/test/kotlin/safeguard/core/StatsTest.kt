package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class StatsTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private fun at(day: Int, hour: Int) = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun dailyBlockedIsZeroFilledOldestFirst() {
        val s = Stats(zone)
        s.record(at(15, 10), "a.com", 10100, true)
        s.record(at(17, 10), "a.com", 10100, true)
        s.record(at(17, 11), "b.com", 10100, true)
        s.record(at(17, 12), "ok.com", 10100, false)
        assertEquals(
            listOf(LocalDate.of(2026, 12, 15) to 1, LocalDate.of(2026, 12, 16) to 0, LocalDate.of(2026, 12, 17) to 2),
            s.dailyBlocked(at(17, 20), 3),
        )
    }

    @Test fun topDomainsAndAppsAreFromTodayOnly() {
        val s = Stats(zone)
        s.record(at(16, 10), "old.com", 1, true)
        s.record(at(17, 1), "a.com", 10100, true)
        s.record(at(17, 2), "a.com", 10100, true)
        s.record(at(17, 3), "b.com", 10200, true)
        s.record(at(17, 4), "c.com", -1, true)
        s.record(at(17, 5), "ok.com", 10200, false)
        assertEquals(listOf("a.com" to 2, "b.com" to 1), s.topBlockedDomains(at(17, 9), 2))
        assertEquals(listOf(10100 to 2, 10200 to 1), s.topBlockedApps(at(17, 9), 5))
        assertEquals(emptyList<Pair<String, Int>>(), s.topBlockedDomains(at(18, 9), 5))
    }

    @Test fun keepsAtMostThirtyDays() {
        val s = Stats(zone)
        for (d in 1..17) s.record(at(d, 10), "a.com", 1, true)
        val start = ZonedDateTime.of(2026, 11, 1, 10, 0, 0, 0, zone)
        for (i in 0 until 30) s.record(start.plusDays(i.toLong()).toInstant().toEpochMilli(), "a.com", 1, true)
        assertEquals(30, s.dailyBlocked(at(17, 20), 60).count { it.second > 0 })
    }

    @Test fun serializeRoundTrips() {
        val s = Stats(zone)
        s.record(at(16, 10), "x.com", 1, true)
        s.record(at(17, 10), "a.com", 10100, true)
        val back = Stats.parse(s.serialize(), zone)
        assertEquals(s.dailyBlocked(at(17, 20), 3), back.dailyBlocked(at(17, 20), 3))
        assertEquals(listOf("a.com" to 1), back.topBlockedDomains(at(17, 20), 5))
        assertEquals(listOf(10100 to 1), back.topBlockedApps(at(17, 20), 5))
    }

    @Test fun parseOfGarbageIsEmpty() {
        assertEquals(0, Stats.parse("lixo\n???", zone).dailyBlocked(at(17, 20), 3).sumOf { it.second })
    }
}
