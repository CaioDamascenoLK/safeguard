package safeguard.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import safeguard.core.BlocklistParser
import safeguard.core.Catalog
import safeguard.core.Domains
import safeguard.core.Learner
import safeguard.core.DnsFilter
import safeguard.core.DomainMatcher
import safeguard.core.ListStore
import safeguard.core.LogEntry
import safeguard.core.QueryLog
import safeguard.core.Stats
import safeguard.core.UserRules
import java.io.File
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Estado compartilhado entre o serviço de VPN, as telas, o widget e o bloco de configurações rápidas. */
object Engine {
    lateinit var store: ListStore; private set
    lateinit var rules: UserRules; private set
    lateinit var stats: Stats; private set
    lateinit var learner: Learner; private set
    @Volatile var catalog: Catalog = Catalog(emptyList(), emptyList(), emptyList()); private set
    @Volatile var learnedCount = 0
        private set
    val log = QueryLog()
    val filter = DnsFilter(DomainMatcher(emptySet(), emptySet()))

    @Volatile var running = false
        private set
    @Volatile var blockedDomainCount = 0
        private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val worker = Executors.newSingleThreadExecutor()
    private var fallback: Set<String> = emptySet()
    private lateinit var statsFile: File
    private lateinit var learnerFile: File
    private lateinit var catalogFile: File
    private lateinit var app: Context

    fun init(ctx: Context) {
        app = ctx.applicationContext
        store = ListStore(File(app.filesDir, "lists"))
        rules = UserRules(File(app.filesDir, "rules"))
        statsFile = File(app.filesDir, "stats.txt")
        learnerFile = File(app.filesDir, "learner.txt")
        catalogFile = File(app.filesDir, "catalog.txt")
        catalog = (if (catalogFile.exists()) Catalog.parse(catalogFile.readText()) else null)
            ?: Catalog.parse(app.assets.open("catalog.txt").bufferedReader().use { it.readText() })!!
        learner = try {
            if (learnerFile.exists()) Learner.parse(learnerFile.readText()) else Learner()
        } catch (_: Exception) { Learner() }
        stats = try {
            if (statsFile.exists()) Stats.parse(statsFile.readText(), ZoneId.systemDefault()) else Stats(ZoneId.systemDefault())
        } catch (_: Exception) { Stats(ZoneId.systemDefault()) }
        fallback = app.assets.open("fallback-hosts.txt").bufferedReader().useLines { BlocklistParser.parse(it) }
        rebuildMatcher(app)
    }

    @Volatile private var cachedBlocked: Set<String>? = null
    @Volatile private var cachedExceptions: Set<String> = emptySet()

    /**
     * Recarrega listas e regras do usuário e troca o filtro em uso (em segundo plano).
     * Com [reloadLists] = false reaproveita as listas já lidas (só muda regras/aprendidos): bem mais leve.
     */
    fun rebuildMatcher(ctx: Context, reloadLists: Boolean = true) {
        val app = ctx.applicationContext
        worker.execute {
            var blocked = cachedBlocked
            if (reloadLists || blocked == null) {
                // Sem cópias extras: o conjunto das listas já sai normalizado do ListStore.
                val enabled = Prefs.enabledLists(app)
                val urls = if (enabled.isEmpty()) enabled else enabled + catalog.extraUrls
                blocked = store.loadAll(urls, fallback)
                val exceptions = HashSet<String>()
                // entrada de um nível só (tipo "com") liberaria tudo: ignorada
                for (u in catalog.allowUrls) store.load(u)?.let { set -> set.filterTo(exceptions) { it.contains('.') } }
                cachedBlocked = blocked
                cachedExceptions = exceptions
            }
            val exceptions = cachedExceptions
            val learned = learner.learnedDomains()
            filter.matcher = DomainMatcher.ofNormalized(blocked, rules.allowed, rules.blocked, learned, exceptions)
            blockedDomainCount = blocked.size + rules.blocked.size + learned.size
            learnedCount = learned.size
            notifyChanged()
        }
    }

    /** Bloqueios de hoje (sobrevive ao app ser fechado, porque vem das estatísticas salvas). */
    fun blockedToday(): Int = stats.dailyBlocked(System.currentTimeMillis(), 1).first().second

    fun record(e: LogEntry) {
        log.add(e)
        stats.record(e.timeMs, e.domain, e.uid, e.blocked)
        // Não aprende durante a pausa nem com o que o usuário/catálogo liberou.
        if (paused) return
        val verdict = filter.matcher.decide(e.domain)
        if (verdict == safeguard.core.DomainMatcher.Verdict.ALLOW_USER || verdict == safeguard.core.DomainMatcher.Verdict.ALLOW_EXCEPTION) return
        if (learner.observe(e.domain, e.uid, e.blocked, e.timeMs, tokensFor(e.uid))) scheduleRebuild()
    }

    private val tokenCache = java.util.concurrent.ConcurrentHashMap<Int, Set<String>>()

    private fun tokensFor(uid: Int): Set<String> {
        if (!::app.isInitialized || uid < android.os.Process.FIRST_APPLICATION_UID) return emptySet()
        tokenCache[uid]?.let { return it }
        val info = Apps.forUid(app, uid)
        val t = if (info != null) Domains.appTokens(info.label, info.pkg) else emptySet()
        if (tokenCache.size > 500) tokenCache.clear()
        tokenCache[uid] = t
        return t
    }

    /** Várias mudanças do aprendizado em sequência viram uma reconstrução só. */
    private var rebuildPending = false
    private fun scheduleRebuild() {
        synchronized(this) { if (rebuildPending) return; rebuildPending = true }
        main.postDelayed({
            synchronized(this) { rebuildPending = false }
            rebuildMatcher(app, reloadLists = false)
        }, 2000)
    }

    /** Novo catálogo baixado e válido: guarda e passa a usar. */
    fun setCatalog(text: String): Boolean {
        val c = Catalog.parse(text) ?: return false
        try { catalogFile.writeText(text) } catch (_: Exception) {}
        catalog = c
        return true
    }

    // ---------- Ações do usuário sobre o aprendizado ----------

    fun acceptBlockSuggestion(ctx: Context, domain: String) { rules.block(domain); learner.dismiss(domain); rebuildMatcher(ctx, reloadLists = false) }
    fun acceptAllowSuggestion(ctx: Context, domain: String) { rules.allow(domain); learner.dismiss(domain); rebuildMatcher(ctx, reloadLists = false) }
    fun undoLearned(ctx: Context, domain: String) { learner.undo(domain); rebuildMatcher(ctx, reloadLists = false) }

    /** A tela principal está aberta (pra pedir confirmação de atualização direto, sem notificação). */
    @Volatile var uiVisible = false
    fun dismissSuggestion(domain: String) { learner.dismiss(domain); notifyChanged() }

    fun saveStats() {
        try {
            val tmp = File(statsFile.parentFile, "stats.tmp")
            tmp.writeText(stats.serialize())
            tmp.renameTo(statsFile)
            val lt = File(learnerFile.parentFile, "learner.tmp")
            lt.writeText(learner.serialize())
            lt.renameTo(learnerFile)
        } catch (_: Exception) {}
    }

    // ---------- Pausa ----------

    val pausedUntilMs: Long get() = filter.pausedUntilMs
    val paused: Boolean get() = running && System.currentTimeMillis() < filter.pausedUntilMs

    fun pause(ctx: Context, minutes: Int) {
        filter.pausedUntilMs = System.currentTimeMillis() + minutes * 60_000L
        poke(ctx)
    }

    fun resume(ctx: Context) {
        filter.pausedUntilMs = 0
        poke(ctx)
    }

    /** Avisa o serviço (notificação) e o resto da interface que algo mudou. */
    private fun poke(ctx: Context) {
        if (running) {
            try {
                ctx.startService(Intent(ctx, SafeguardVpnService::class.java).setAction(SafeguardVpnService.ACTION_REFRESH))
            } catch (_: Exception) {}
        }
        notifyChanged()
    }

    /** Reinicia a VPN (necessário quando a lista de apps excluídos ou o DNS muda). */
    fun restartVpn(ctx: Context) {
        if (!running) return
        val app = ctx.applicationContext
        // Espera 1 s: vários toques seguidos viram um reinício só.
        main.removeCallbacks(restartTask)
        restartTask = Runnable {
            try {
                app.startService(Intent(app, SafeguardVpnService::class.java).setAction(SafeguardVpnService.ACTION_RESTART))
            } catch (_: Exception) {}
        }
        main.postDelayed(restartTask, 1000)
    }
    private var restartTask = Runnable {}

    fun setRunning(value: Boolean) {
        running = value
        if (!value) filter.pausedUntilMs = 0
        notifyChanged()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun notifyChanged() {
        main.post {
            listeners.forEach { it() }
            if (::app.isInitialized) {
                SafeguardWidget.updateAll(app)
                SafeguardTile.refresh(app)
            }
        }
    }
}
