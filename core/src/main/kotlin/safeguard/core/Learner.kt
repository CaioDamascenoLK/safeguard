package safeguard.core

/**
 * O "aprendizado" do Safeguard, tudo local e por regras:
 * - domínios que passaram com cara de anúncio ganham nota; nota alta vira bloqueio aprendido,
 *   nota média vira sugestão;
 * - se um app fica insistindo num domínio que foi bloqueado por aprendizado, é sinal de quebra:
 *   o bloqueio é desfeito sozinho e nunca mais é aprendido de novo;
 * - domínio bloqueado pelas listas que parece ser do próprio app vira sugestão de liberar.
 * Seguro para várias threads.
 */
class Learner(
    private val scorer: SuspicionScorer = SuspicionScorer(),
    private val autoThreshold: Int = 70,
    private val suggestThreshold: Int = 40,
) {
    enum class Kind { LEARNED, SUGGEST_BLOCK, SUGGEST_ALLOW, REVERTED, DISMISSED }
    data class Item(val domain: String, val score: Int, val kind: Kind, val uid: Int, val timeMs: Long)

    private val items = LinkedHashMap<String, Item>()
    private val blockedByBase = HashMap<String, MutableSet<String>>()
    private val passedByBase = HashMap<String, MutableSet<String>>()
    private val blockedByUid = HashMap<Int, Int>()
    private val retries = HashMap<String, ArrayDeque<Long>>()

    /** Registra uma consulta. Devolve true se o conjunto de domínios aprendidos mudou. */
    @Synchronized
    fun observe(domain: String, uid: Int, blocked: Boolean, timeMs: Long, appTokens: Set<String>): Boolean {
        val d = normalizeDomain(domain)
        if (d.isEmpty()) return false
        val known = items[d]

        if (blocked) {
            learnedParent(d)?.let { return trackRetry(it, uid, timeMs) }
            val base = Domains.base(d)
            val set = blockedByBase.getOrPut(base) { HashSet() }
            if (set.size < 50) set.add(d)
            if (uid >= 0) blockedByUid[uid] = (blockedByUid[uid] ?: 0) + 1
            if (known == null && appTokens.isNotEmpty() &&
                Domains.tokens(d).dropLast(1).any { w -> appTokens.any { it.length >= 4 && w.contains(it) } }
            ) {
                put(Item(d, 0, Kind.SUGGEST_ALLOW, uid, timeMs))
            }
            return false
        }

        val base = Domains.base(d)
        val passed = passedByBase.getOrPut(base) { HashSet() }
        if (passed.size < 50) passed.add(d)
        if (known != null) return false // já avaliado (inclui revertidos e dispensados)
        // Domínio "movimentado" (vários irmãos passando normal, tipo amazon.com) não ganha bônus de irmão bloqueado.
        val busy = passed.count { it != d } >= 2
        val siblings = if (busy) 0 else blockedByBase[base]?.count { it != d } ?: 0
        val adHeavy = uid >= 0 && (blockedByUid[uid] ?: 0) >= 10
        val score = scorer.score(d, siblings, adHeavy, appTokens)
        return when {
            score >= autoThreshold -> { put(Item(d, score, Kind.LEARNED, uid, timeMs)); true }
            score >= suggestThreshold -> { put(Item(d, score, Kind.SUGGEST_BLOCK, uid, timeMs)); false }
            else -> false
        }
    }

    /** O domínio aprendido que cobre [d] (ele mesmo ou um pai), se houver. */
    private fun learnedParent(d: String): String? {
        var i = 0
        while (true) {
            val level = d.substring(i)
            if (items[level]?.kind == Kind.LEARNED) return level
            val dot = d.indexOf('.', i)
            if (dot < 0) return null
            i = dot + 1
        }
    }

    /**
     * 4 tentativas do mesmo app em 60 s num domínio aprendido = provável quebra: desfaz.
     * Consultas no mesmo segundo (A + AAAA + HTTPS de uma busca só) contam como uma tentativa.
     */
    private fun trackRetry(learned: String, uid: Int, timeMs: Long): Boolean {
        if (retries.size > 1000) retries.clear()
        val key = "$uid|$learned"
        val q = retries.getOrPut(key) { ArrayDeque() }
        if (q.isNotEmpty() && timeMs - q.last() < 1000) return false
        q.addLast(timeMs)
        while (q.isNotEmpty() && timeMs - q.first() > 60_000) q.removeFirst()
        if (q.size >= 4) {
            retries.remove(key)
            val old = items[learned] ?: return false
            put(old.copy(kind = Kind.REVERTED, timeMs = timeMs))
            return true
        }
        return false
    }

    private fun put(item: Item) {
        items.remove(item.domain)
        items[item.domain] = item
        while (items.size > MAX_ITEMS) {
            // descarta primeiro sugestões, depois dispensados, depois aprendidos; revertidos por último
            val order = listOf(Kind.SUGGEST_BLOCK, Kind.SUGGEST_ALLOW, Kind.DISMISSED, Kind.LEARNED, Kind.REVERTED)
            val victim = order.firstNotNullOf { k -> items.values.firstOrNull { it.kind == k } }
            items.remove(victim.domain)
        }
    }

    @Synchronized fun learnedDomains(): Set<String> = items.values.filter { it.kind == Kind.LEARNED }.mapTo(HashSet()) { it.domain }

    /** Mais recentes primeiro. */
    @Synchronized fun items(): List<Item> = items.values.reversed()

    /** O usuário desfez um bloqueio aprendido. */
    @Synchronized fun undo(domain: String) {
        val d = normalizeDomain(domain)
        items[d]?.let { put(it.copy(kind = Kind.REVERTED)) }
    }

    /** O usuário dispensou uma sugestão (ou já resolveu ela com uma regra própria). */
    @Synchronized fun dismiss(domain: String) {
        val d = normalizeDomain(domain)
        items[d]?.let { put(it.copy(kind = Kind.DISMISSED)) }
    }

    @Synchronized fun serialize(): String = buildString {
        for (i in items.values) append("${i.kind}|${i.domain}|${i.score}|${i.uid}|${i.timeMs}\n")
    }

    companion object {
        private const val MAX_ITEMS = 500

        fun parse(text: String): Learner {
            val l = Learner()
            for (line in text.lineSequence()) {
                val p = line.split('|')
                if (p.size != 5) continue
                try {
                    l.items[p[1]] = Item(p[1], p[2].toInt(), Kind.valueOf(p[0]), p[3].toInt(), p[4].toLong())
                } catch (_: Exception) {}
            }
            return l
        }
    }
}
