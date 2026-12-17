package safeguard.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import safeguard.core.BlocklistParser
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
    private lateinit var app: Context

    fun init(ctx: Context) {
        app = ctx.applicationContext
        store = ListStore(File(app.filesDir, "lists"))
        rules = UserRules(File(app.filesDir, "rules"))
        statsFile = File(app.filesDir, "stats.txt")
        stats = try {
            if (statsFile.exists()) Stats.parse(statsFile.readText(), ZoneId.systemDefault()) else Stats(ZoneId.systemDefault())
        } catch (_: Exception) { Stats(ZoneId.systemDefault()) }
        fallback = app.assets.open("fallback-hosts.txt").bufferedReader().useLines { BlocklistParser.parse(it) }
        rebuildMatcher(app)
    }

    /** Recarrega listas e regras do usuário e troca o filtro em uso (em segundo plano). */
    fun rebuildMatcher(ctx: Context) {
        val app = ctx.applicationContext
        worker.execute {
            // Sem cópias extras: o conjunto das listas já sai normalizado do ListStore.
            val blocked = store.loadAll(Prefs.enabledLists(app), fallback)
            filter.matcher = DomainMatcher.ofNormalized(blocked, rules.allowed, rules.blocked)
            blockedDomainCount = blocked.size + rules.blocked.size
            notifyChanged()
        }
    }

    /** Bloqueios de hoje (sobrevive ao app ser fechado, porque vem das estatísticas salvas). */
    fun blockedToday(): Int = stats.dailyBlocked(System.currentTimeMillis(), 1).first().second

    fun record(e: LogEntry) {
        log.add(e)
        stats.record(e.timeMs, e.domain, e.uid, e.blocked)
    }

    fun saveStats() {
        try {
            val tmp = File(statsFile.parentFile, "stats.tmp")
            tmp.writeText(stats.serialize())
            tmp.renameTo(statsFile)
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
