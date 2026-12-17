package safeguard.app

import android.content.Context

/** Configurações simples guardadas em SharedPreferences. */
object Prefs {
    // URLs das listas padrão das versões antigas (pra migrar as configurações de quem já usava).
    private const val STEVENBLACK = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    private const val HAGEZI_PRO = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/pro.txt"
    private const val HAGEZI_TIF_MINI = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/tif.mini.txt"
    private const val OLD_ADGUARD = "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt"
    private val OLD_DEFAULTS = setOf(STEVENBLACK, HAGEZI_PRO, HAGEZI_TIF_MINI, OLD_ADGUARD)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("safeguard", Context.MODE_PRIVATE)
    private fun lines(v: String?) = v.orEmpty().split('\n').filter { it.isNotBlank() }

    /** Listas que o usuário colou (as do catálogo vêm de [Engine.catalog]). */
    fun customLists(ctx: Context): List<String> {
        val p = sp(ctx)
        p.getString("custom", null)?.let { return lines(it) }
        // Migração: o que estava em "lists" e não era padrão vira lista própria.
        val migrated = lines(p.getString("lists", null)).filter { it !in OLD_DEFAULTS }
        p.edit().putString("custom", migrated.joinToString("\n")).apply()
        return migrated
    }

    /** Liga/desliga escolhidos pelo usuário (sobrepõem o padrão do catálogo). */
    private fun overrides(ctx: Context): Map<String, Boolean> {
        val p = sp(ctx)
        p.getString("overrides", null)?.let { raw ->
            return lines(raw).mapNotNull { l ->
                val i = l.indexOf('|'); if (i < 0) null else l.substring(i + 1) to (l.substring(0, i) == "on")
            }.toMap()
        }
        // Migração do formato antigo ("disabled").
        val m = HashMap<String, Boolean>()
        // Quem tinha removido uma lista padrão continua sem ela (agora como "desligada").
        p.getString("lists", null)?.let { raw ->
            val had = lines(raw).map { if (it == OLD_ADGUARD) HAGEZI_PRO else it }.toSet()
            for (d in listOf(STEVENBLACK, HAGEZI_PRO, HAGEZI_TIF_MINI)) if (d !in had) m[d] = false
        }
        p.getString("disabled", null)?.let { raw ->
            val off = lines(raw).toSet()
            off.forEach { m[it] = false }
            if (HAGEZI_TIF_MINI !in off && m[HAGEZI_TIF_MINI] != false) m[HAGEZI_TIF_MINI] = true
        }
        saveOverrides(ctx, m)
        return m
    }

    private fun saveOverrides(ctx: Context, m: Map<String, Boolean>) {
        sp(ctx).edit().putString("overrides", m.entries.joinToString("\n") { (if (it.value) "on|" else "off|") + it.key }).apply()
    }

    /** Todas as listas: as do catálogo e depois as do usuário. */
    fun allLists(ctx: Context): List<String> =
        (Engine.catalog.lists.map { it.url } + customLists(ctx)).distinct()

    fun enabledLists(ctx: Context): List<String> {
        val o = overrides(ctx)
        val defaults = Engine.catalog.lists.associate { it.url to it.defaultOn }
        return allLists(ctx).filter { o[it] ?: defaults[it] ?: true }
    }

    fun setEnabled(ctx: Context, url: String, enabled: Boolean) {
        saveOverrides(ctx, overrides(ctx) + (url to enabled))
    }

    fun addList(ctx: Context, url: String) {
        val all = customLists(ctx).toMutableList()
        if (url !in all) all.add(url)
        sp(ctx).edit().putString("custom", all.joinToString("\n")).apply()
    }

    fun removeList(ctx: Context, url: String) {
        sp(ctx).edit().putString("custom", customLists(ctx).filter { it != url }.joinToString("\n")).apply()
    }

    fun isCustom(url: String) = Engine.catalog.lists.none { it.url == url }

    fun listName(url: String): String =
        Engine.catalog.lists.firstOrNull { it.url == url }?.name ?: url.removePrefix("https://").removePrefix("http://")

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

    var Context.autoUpdate: Boolean
        get() = sp(this).getBoolean("autoUpdate", true)
        set(v) { sp(this).edit().putBoolean("autoUpdate", v).apply() }

    /** Tag da última versão que já tentamos instalar (pra não baixar de novo sem parar). */
    var Context.attemptedTag: String
        get() = sp(this).getString("attemptedTag", "") ?: ""
        set(v) { sp(this).edit().putString("attemptedTag", v).apply() }

    var Context.attemptedAtMs: Long
        get() = sp(this).getLong("attemptedAt", 0)
        set(v) { sp(this).edit().putLong("attemptedAt", v).apply() }

    var Context.latestApkUrl: String
        get() = sp(this).getString("latestApkUrl", "") ?: ""
        set(v) { sp(this).edit().putString("latestApkUrl", v).apply() }

    /** Versão cuja instalação falhou (não tenta de novo até sair outra). */
    var Context.failedTag: String
        get() = sp(this).getString("failedTag", "") ?: ""
        set(v) { sp(this).edit().putString("failedTag", v).apply() }

    var Context.permNotifiedTag: String
        get() = sp(this).getString("permNotifiedTag", "") ?: ""
        set(v) { sp(this).edit().putString("permNotifiedTag", v).apply() }
}
