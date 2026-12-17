package safeguard.core

/** Deixa o domínio em minúsculas, sem espaços e sem o ponto final. */
fun normalizeDomain(d: String): String = d.trim().lowercase().trimEnd('.')

/**
 * Decide se um domínio deve ser bloqueado, olhando do mais específico pro mais geral
 * (`a.ads.x.com`, `ads.x.com`, `x.com`, `com`):
 * - a primeira regra do usuário encontrada decide ([allowed] libera, [userBlocked] bloqueia);
 * - sem regra do usuário, as exceções do catálogo liberam;
 * - senão, bloqueia se algum nível estiver nas listas ([blocked]) ou nos aprendidos ([learned]).
 * Assim, liberar `x.com` não anula um bloqueio manual de `ads.x.com`.
 */
class DomainMatcher private constructor(
    private val blocked: Set<String>,
    private val allowed: Set<String>,
    private val userBlocked: Set<String>,
    private val learned: Set<String>,
    private val exceptions: Set<String>,
) {
    constructor(blocked: Set<String>, allowed: Set<String>, userBlocked: Set<String> = emptySet()) :
        this(norm(blocked), norm(allowed), norm(userBlocked), emptySet(), emptySet())

    companion object {
        /** Usa os conjuntos como estão (já normalizados), sem copiar: economiza memória com listas grandes. */
        fun ofNormalized(blocked: Set<String>, allowed: Set<String>, userBlocked: Set<String>,
                         learned: Set<String> = emptySet(), exceptions: Set<String> = emptySet()) =
            DomainMatcher(blocked, allowed, userBlocked, learned, exceptions)

        private fun norm(s: Set<String>): Set<String> = s.mapTo(HashSet(s.size * 2)) { normalizeDomain(it) }
    }

    enum class Verdict { ALLOW, ALLOW_USER, ALLOW_EXCEPTION, BLOCK_USER, BLOCK_LIST, BLOCK_LEARNED;
        val blocked get() = this == BLOCK_USER || this == BLOCK_LIST || this == BLOCK_LEARNED }

    fun decide(domain: String): Verdict {
        val d = normalizeDomain(domain)
        if (d.isEmpty()) return Verdict.ALLOW
        var hit = Verdict.ALLOW
        var exceptionHit = false
        var i = 0
        while (true) {
            val level = d.substring(i)
            if (level in allowed) return Verdict.ALLOW_USER
            if (level in userBlocked) return Verdict.BLOCK_USER
            if (!exceptionHit && level in exceptions) exceptionHit = true
            if (hit == Verdict.ALLOW) {
                if (level in blocked) hit = Verdict.BLOCK_LIST
                else if (level in learned) hit = Verdict.BLOCK_LEARNED
            }
            val dot = d.indexOf('.', i)
            if (dot < 0) break
            i = dot + 1
        }
        return if (exceptionHit) Verdict.ALLOW_EXCEPTION else hit
    }

    fun isBlocked(domain: String): Boolean = decide(domain).blocked
}
