package safeguard.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import safeguard.core.BlocklistParser
import safeguard.core.DnsFilter
import safeguard.core.DomainMatcher
import safeguard.core.ListStore
import safeguard.core.QueryLog
import safeguard.core.UserRules
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Estado compartilhado entre o serviço de VPN, as telas e o bloco de configurações rápidas. */
object Engine {
    lateinit var store: ListStore; private set
    lateinit var rules: UserRules; private set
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

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        store = ListStore(File(app.filesDir, "lists"))
        rules = UserRules(File(app.filesDir, "rules"))
        fallback = app.assets.open("fallback-hosts.txt").bufferedReader().useLines { BlocklistParser.parse(it) }
        rebuildMatcher(app)
    }

    /** Recarrega listas e regras do usuário e troca o filtro em uso (em segundo plano). */
    fun rebuildMatcher(ctx: Context) {
        val app = ctx.applicationContext
        worker.execute {
            val blocked = HashSet(store.loadAll(Prefs.enabledLists(app), fallback))
            blocked.addAll(rules.blocked)
            filter.matcher = DomainMatcher(blocked, rules.allowed)
            blockedDomainCount = blocked.size
            notifyChanged()
        }
    }

    fun setRunning(value: Boolean) {
        running = value
        notifyChanged()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun notifyChanged() {
        main.post { listeners.forEach { it() } }
    }
}
