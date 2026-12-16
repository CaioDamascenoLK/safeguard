package safeguard.app

import android.content.Context

/** Configurações simples guardadas em SharedPreferences. */
object Prefs {
    val DEFAULT_LISTS = listOf(
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
        "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
    )
    const val UPSTREAM_DNS = "1.1.1.1"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("safeguard", Context.MODE_PRIVATE)

    /** Todas as listas conhecidas, na ordem em que foram adicionadas. */
    fun allLists(ctx: Context): List<String> {
        val saved = sp(ctx).getString("lists", null) ?: return DEFAULT_LISTS
        return saved.split('\n').filter { it.isNotBlank() }
    }

    fun enabledLists(ctx: Context): List<String> {
        val off = disabled(ctx)
        return allLists(ctx).filter { it !in off }
    }

    private fun disabled(ctx: Context): Set<String> =
        sp(ctx).getString("disabled", "")!!.split('\n').filter { it.isNotBlank() }.toSet()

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
}
