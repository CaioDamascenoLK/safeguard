package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QueryLogTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private fun at(day: Int, hour: Int) = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun keepsNewestFirstAndDropsOldestOverCapacity() {
        val log = QueryLog(capacity = 3)
        for (i in 1..5) log.add(LogEntry(i.toLong(), "d$i.com", false))
        assertEquals(listOf("d5.com", "d4.com", "d3.com"), log.recent().map { it.domain })
    }

    @Test fun countsOnlyBlockedFromToday() {
        val log = QueryLog()
        log.add(LogEntry(at(15, 23), "old.com", true))
        log.add(LogEntry(at(16, 1), "a.com", true))
        log.add(LogEntry(at(16, 2), "b.com", false))
        log.add(LogEntry(at(16, 3), "c.com", true))
        assertEquals(2, log.blockedToday(at(16, 12), zone))
    }

    @Test fun todayCountSurvivesRingBufferOverflow() {
        val log = QueryLog(capacity = 2)
        for (i in 0 until 10) log.add(LogEntry(at(16, 1) + i, "x$i.com", true))
        assertEquals(10, log.blockedToday(at(16, 12), zone))
    }
}
