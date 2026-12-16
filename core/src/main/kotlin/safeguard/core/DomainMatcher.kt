package safeguard.core

/** Deixa o domínio em minúsculas, sem espaços e sem o ponto final. */
fun normalizeDomain(d: String): String = d.trim().lowercase().trimEnd('.')

/**
 * Decide se um domínio deve ser bloqueado.
 * Um domínio é bloqueado se ele ou qualquer domínio pai estiver em [blocked],
 * a não ser que ele ou um domínio pai esteja em [allowed] (liberado sempre vence).
 */
class DomainMatcher(blocked: Set<String>, allowed: Set<String>) {
    private val blocked: Set<String> = blocked.mapTo(HashSet(blocked.size * 2)) { normalizeDomain(it) }
    private val allowed: Set<String> = allowed.mapTo(HashSet()) { normalizeDomain(it) }

    fun isBlocked(domain: String): Boolean {
        val d = normalizeDomain(domain)
        if (d.isEmpty()) return false
        if (matches(d, allowed)) return false
        return matches(d, blocked)
    }

    private fun matches(d: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var i = 0
        while (true) {
            if (set.contains(d.substring(i))) return true
            val dot = d.indexOf('.', i)
            if (dot < 0) return false
            i = dot + 1
        }
    }
}
