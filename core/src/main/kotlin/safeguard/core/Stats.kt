package safeguard.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Estatísticas: bloqueios por dia (últimos 30 dias) e, só de hoje, os domínios e apps
 * que mais tentaram falar com servidores bloqueados. Seguro para várias threads.
 */
class Stats(private val zone: ZoneId) {
    private val daily = java.util.TreeMap<LocalDate, Int>()
    private var today: LocalDate? = null
    private val domains = HashMap<String, Int>()
    private val apps = HashMap<Int, Int>()

    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    @Synchronized
    fun record(timeMs: Long, domain: String, uid: Int, blocked: Boolean) {
        if (!blocked) return
        val d = day(timeMs)
        daily[d] = (daily[d] ?: 0) + 1
        while (daily.size > MAX_DAYS) daily.pollFirstEntry()
        val t = today
        if (t == null || d.isAfter(t)) { today = d; domains.clear(); apps.clear() }
        if (d != today) return
        if (domains.size < MAX_KEYS || domain in domains) domains[domain] = (domains[domain] ?: 0) + 1
        if (uid >= 0) apps[uid] = (apps[uid] ?: 0) + 1
    }

    /** Bloqueios dos últimos [days] dias até hoje, do mais antigo pro mais novo, com zeros nos dias vazios. */
    @Synchronized
    fun dailyBlocked(nowMs: Long, days: Int): List<Pair<LocalDate, Int>> {
        val end = day(nowMs)
        return (days - 1 downTo 0).map { back -> end.minusDays(back.toLong()).let { it to (daily[it] ?: 0) } }
    }

    @Synchronized
    fun topBlockedDomains(nowMs: Long, limit: Int): List<Pair<String, Int>> =
        if (today != day(nowMs)) emptyList() else top(domains, limit)

    @Synchronized
    fun topBlockedApps(nowMs: Long, limit: Int): List<Pair<Int, Int>> =
        if (today != day(nowMs)) emptyList() else top(apps, limit)

    private fun <K> top(m: Map<K, Int>, limit: Int) =
        m.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }

    @Synchronized
    fun serialize(): String = buildString {
        for ((d, n) in daily) append("D $d $n\n")
        today?.let { append("T $it\n") }
        for ((k, n) in domains) append("d $k $n\n")
        for ((k, n) in apps) append("u $k $n\n")
    }

    companion object {
        private const val MAX_DAYS = 30
        private const val MAX_KEYS = 5000

        fun parse(text: String, zone: ZoneId): Stats {
            val s = Stats(zone)
            for (line in text.lineSequence()) {
                val p = line.split(' ')
                try {
                    when {
                        p.size == 3 && p[0] == "D" -> s.daily[LocalDate.parse(p[1])] = p[2].toInt()
                        p.size == 2 && p[0] == "T" -> s.today = LocalDate.parse(p[1])
                        p.size == 3 && p[0] == "d" -> s.domains[p[1]] = p[2].toInt()
                        p.size == 3 && p[0] == "u" -> s.apps[p[1].toInt()] = p[2].toInt()
                    }
                } catch (_: Exception) { /* linha estragada: ignora */ }
            }
            while (s.daily.size > MAX_DAYS) s.daily.pollFirstEntry()
            return s
        }
    }
}
