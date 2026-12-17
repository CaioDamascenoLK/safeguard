package safeguard.core

/** Deixa o domínio em minúsculas, sem espaços e sem o ponto final. */
fun normalizeDomain(d: String): String = d.trim().lowercase().trimEnd('.')

/**
 * Decide se um domínio deve ser bloqueado, olhando do mais específico pro mais geral
 * (`a.ads.x.com`, `ads.x.com`, `x.com`, `com`):
 * - a primeira regra do usuário encontrada decide ([allowed] libera, [userBlocked] bloqueia);
 * - sem regra do usuário, bloqueia se algum nível estiver nas listas ([blocked]).
 * Assim, liberar `x.com` não anula um bloqueio manual de `ads.x.com`.
 */
class DomainMatcher private constructor(
    private val blocked: Set<String>,
    private val allowed: Set<String>,
    private val userBlocked: Set<String>,
    @Suppress("UNUSED_PARAMETER") marker: Unit,
) {
    constructor(blocked: Set<String>, allowed: Set<String>, userBlocked: Set<String> = emptySet()) :
        this(norm(blocked), norm(allowed), norm(userBlocked), Unit)

    companion object {
        /** Usa os conjuntos como estão (já normalizados), sem copiar: economiza memória com listas grandes. */
        fun ofNormalized(blocked: Set<String>, allowed: Set<String>, userBlocked: Set<String>) =
            DomainMatcher(blocked, allowed, userBlocked, Unit)

        private fun norm(s: Set<String>): Set<String> = s.mapTo(HashSet(s.size * 2)) { normalizeDomain(it) }
    }

    fun isBlocked(domain: String): Boolean {
        val d = normalizeDomain(domain)
        if (d.isEmpty()) return false
        var listHit = false
        var i = 0
        while (true) {
            val level = d.substring(i)
            if (level in allowed) return false
            if (level in userBlocked) return true
            if (!listHit && level in blocked) listHit = true
            val dot = d.indexOf('.', i)
            if (dot < 0) return listHit
            i = dot + 1
        }
    }
}
