package safeguard.core

import java.time.Instant
import java.time.ZoneId

data class LogEntry(val timeMs: Long, val domain: String, val blocked: Boolean, val uid: Int = -1)

/** Registro das últimas consultas + contagem de bloqueios. Seguro para várias threads. */
class QueryLog(private val capacity: Int = 500) {
    private val entries = ArrayDeque<LogEntry>()
    private val blockedTimes = ArrayDeque<Long>() // só as últimas 48 h, pra contar "hoje"

    @Synchronized fun add(e: LogEntry) {
        entries.addFirst(e)
        while (entries.size > capacity) entries.removeLast()
        if (e.blocked) {
            blockedTimes.addLast(e.timeMs)
            val cutoff = e.timeMs - 48L * 3600 * 1000
            while (blockedTimes.isNotEmpty() && blockedTimes.first() < cutoff) blockedTimes.removeFirst()
        }
    }

    @Synchronized fun recent(): List<LogEntry> = entries.toList()

    @Synchronized fun blockedToday(nowMs: Long, zone: ZoneId): Int {
        val start = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        return blockedTimes.count { it >= start }
    }
}
