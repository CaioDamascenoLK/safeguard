package safeguard.core

/**
 * Lê listas de bloqueio em formato hosts ("0.0.0.0 dominio") ou no formato
 * simples de adblock ("||dominio^"). Ignora comentários, exceções e curingas.
 */
object BlocklistParser {
    private val ignored = setOf("localhost", "localhost.localdomain", "local", "broadcasthost",
        "ip6-localhost", "ip6-loopback", "0.0.0.0", "127.0.0.1", "::1")

    fun parse(lines: Sequence<String>): Set<String> {
        val out = HashSet<String>()
        for (raw in lines) parseLine(raw)?.let { out.add(it) }
        return out
    }

    internal fun parseLine(raw: String): String? {
        var line = raw.trim()
        if (line.isEmpty() || line[0] == '#' || line[0] == '!' || line.startsWith("@@")) return null
        val hash = line.indexOf('#')
        if (hash >= 0) line = line.substring(0, hash).trim()
        val candidate = if (line.startsWith("||")) {
            if (!line.endsWith("^")) return null
            line.substring(2, line.length - 1)
        } else {
            val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
            when (parts.size) {
                1 -> parts[0]
                2 -> if (looksLikeIp(parts[0])) parts[1] else return null
                else -> return null
            }
        }
        val d = normalizeDomain(candidate)
        if (d in ignored || !isValidDomain(d)) return null
        return d
    }

    private fun looksLikeIp(s: String) = s.all { it.isDigit() || it == '.' || it == ':' }

    private fun isValidDomain(d: String): Boolean {
        if (d.isEmpty() || d.length > 253 || !d.contains('.')) return false
        if (looksLikeIp(d)) return false
        return d.all { it.isLetterOrDigit() || it == '-' || it == '.' || it == '_' }
    }
}
