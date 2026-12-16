package safeguard.core

/**
 * Escolhe pra qual DNS de verdade mandar as consultas.
 * Usa o [primary] (ex.: 1.1.1.1); se ele der timeout várias vezes seguidas, passa a usar
 * o DNS da própria rede (Wi-Fi/4G) por um tempo, e depois tenta o principal de novo.
 * Isso evita "sem internet" em redes que bloqueiam DNS de fora ou em portais de login.
 */
class UpstreamSelector(
    private val primary: String,
    private val retryPrimaryAfterMs: Long = 60_000,
    private val failuresToSwitch: Int = 2,
) {
    private var primaryFailures = 0
    private var lastPrimaryFailureMs = 0L

    @Synchronized
    fun choose(nowMs: Long, systemDns: List<String>): String {
        val fallback = systemDns.firstOrNull { it != primary } ?: return primary
        val primaryDown = primaryFailures >= failuresToSwitch && nowMs - lastPrimaryFailureMs < retryPrimaryAfterMs
        return if (primaryDown) fallback else primary
    }

    /** Outro servidor pra tentar a mesma consulta depois de um timeout em [tried]. */
    fun alternative(tried: String, systemDns: List<String>): String? =
        if (tried != primary) primary else systemDns.firstOrNull { it != primary }

    @Synchronized
    fun reportSuccess(server: String) {
        if (server == primary) primaryFailures = 0
    }

    @Synchronized
    fun reportTimeout(server: String, nowMs: Long) {
        if (server == primary) {
            primaryFailures++
            lastPrimaryFailureMs = nowMs
        }
    }

    companion object {
        /** Consultas mais velhas que isso o app que perguntou já desistiu: não vale gastar rede. */
        const val STALE_MS = 4_000L
        fun isStale(createdMs: Long, nowMs: Long): Boolean = nowMs - createdMs > STALE_MS
    }
}
