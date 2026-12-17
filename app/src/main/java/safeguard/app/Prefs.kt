package safeguard.app

import android.content.Context

/** Configurações simples guardadas em SharedPreferences. */
object Prefs {
    const val STEVENBLACK = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    const val HAGEZI_PRO = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/pro.txt"
    const val HAGEZI_TIF_MINI = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/tif.mini.txt"
    /** Lista padrão da versão 1.0.4, trocada pelo HaGeZi Pro. */
    private const val OLD_ADGUARD = "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt"

    val DEFAULT_LISTS = listOf(STEVENBLACK, HAGEZI_PRO, HAGEZI_TIF_MINI)
    /** Listas que vêm desligadas até o usuário ligar. */
    private val DEFAULT_OFF = setOf(HAGEZI_TIF_MINI)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("safeguard", Context.MODE_PRIVATE)

    /** Todas as listas conhecidas, na ordem em que foram adicionadas. */
    fun allLists(ctx: Context): List<String> {
        val saved = sp(ctx).getString("lists", null) ?: return DEFAULT_LISTS
        return saved.split('\n').filter { it.isNotBlank() }
            .map { if (it == OLD_ADGUARD) HAGEZI_PRO else it }
            .distinct()
    }

    fun enabledLists(ctx: Context): List<String> {
        val off = disabled(ctx)
        return allLists(ctx).filter { it !in off }
    }

    private fun disabled(ctx: Context): Set<String> {
        val saved = sp(ctx).getString("disabled", null) ?: return DEFAULT_OFF
        return saved.split('\n').filter { it.isNotBlank() }.toSet()
    }

    fun setEnabled(ctx: Context, url: String, enabled: Boolean) {
        val off = disabled(ctx).toMutableSet()
        if (enabled) off.remove(url) else off.add(url)
        sp(ctx).edit().putString("disabled", off.joinToString("\n")).apply()
    }

    fun addList(ctx: Context, url: String) {
        val all = allLists(ctx).toMutableList()
        if (url !in all) all.add(url)
        sp(ctx).edit().putString("lists", all.joinToString("\n")).apply()
    }

    fun removeList(ctx: Context, url: String) {
        val all = allLists(ctx).filter { it != url }
        sp(ctx).edit().putString("lists", all.joinToString("\n")).apply()
    }

    var Context.lastUpdateMs: Long
        get() = sp(this).getLong("lastUpdate", 0)
        set(v) { sp(this).edit().putLong("lastUpdate", v).apply() }

    var Context.lastUpdateStatus: String
        get() = sp(this).getString("lastUpdateStatus", "") ?: ""
        set(v) { sp(this).edit().putString("lastUpdateStatus", v).apply() }

    /** Se o usuário quer o bloqueio ligado (pra religar depois de o sistema matar o serviço). */
    var Context.wantRunning: Boolean
        get() = sp(this).getBoolean("wantRunning", false)
        set(v) { sp(this).edit().putBoolean("wantRunning", v).apply() }

    /** Apps que passam por fora do filtro (nome do pacote). */
    fun excludedApps(ctx: Context): Set<String> =
        sp(ctx).getString("excluded", "")!!.split('\n').filter { it.isNotBlank() }.toSet()

    fun setExcluded(ctx: Context, pkg: String, excluded: Boolean) {
        val set = excludedApps(ctx).toMutableSet()
        if (excluded) set.add(pkg) else set.remove(pkg)
        sp(ctx).edit().putString("excluded", set.joinToString("\n")).apply()
    }

    var Context.dnsProviderId: String
        get() = sp(this).getString("dns", DnsProviders.DEFAULT.id) ?: DnsProviders.DEFAULT.id
        set(v) { sp(this).edit().putString("dns", v).apply() }

    var Context.startOnBoot: Boolean
        get() = sp(this).getBoolean("startOnBoot", true)
        set(v) { sp(this).edit().putBoolean("startOnBoot", v).apply() }

    var Context.lastVersionCheckMs: Long
        get() = sp(this).getLong("lastVersionCheck", 0)
        set(v) { sp(this).edit().putLong("lastVersionCheck", v).apply() }

    var Context.latestTag: String
        get() = sp(this).getString("latestTag", "") ?: ""
        set(v) { sp(this).edit().putString("latestTag", v).apply() }

    var Context.notifAsked: Boolean
        get() = sp(this).getBoolean("notifAsked", false)
        set(v) { sp(this).edit().putBoolean("notifAsked", v).apply() }

    var Context.crtEffect: Boolean
        get() = sp(this).getBoolean("crt", false)
        set(v) { sp(this).edit().putBoolean("crt", v).apply() }
}
