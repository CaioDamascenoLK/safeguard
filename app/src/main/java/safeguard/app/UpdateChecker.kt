package safeguard.app

import android.content.Context
import safeguard.app.Prefs.lastVersionCheckMs
import safeguard.app.Prefs.latestApkUrl
import safeguard.app.Prefs.latestTag
import safeguard.core.Versions
import java.net.HttpURLConnection
import java.net.URL

/** Confere nas Releases do GitHub se tem versão nova. */
object UpdateChecker {
    const val RELEASES_URL = "https://github.com/CaioDamascenoLK/safeguard/releases/latest"
    private const val API = "https://api.github.com/repos/CaioDamascenoLK/safeguard/releases/latest"
    private const val EVERY_MS = 6L * 60 * 60 * 1000

    fun installedVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) { "" }

    /** A versão nova disponível (ex.: "v1.1.9"), ou null se já está na mais nova. */
    fun available(ctx: Context): String? {
        val tag = ctx.latestTag
        return if (tag.isNotEmpty() && Versions.isNewer(tag, installedVersion(ctx))) tag else null
    }

    /** Bloqueante. Só consulta a internet se a última checagem foi há mais de 6 h (ou se [force]). */
    fun check(ctx: Context, force: Boolean = false) {
        if (!force && System.currentTimeMillis() - ctx.lastVersionCheckMs < EVERY_MS) return
        try {
            val c = URL(API).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Safeguard")
            try {
                if (c.responseCode == 200) {
                    val body = c.inputStream.bufferedReader().use { it.readText() }
                    Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)?.let { ctx.latestTag = it.groupValues[1] }
                    ctx.latestApkUrl = ""
                    Regex("\"browser_download_url\"\\s*:\\s*\"(https://github\\.com/CaioDamascenoLK/safeguard/releases/download/[^\"]+\\.apk)\"")
                        .find(body)?.let { ctx.latestApkUrl = it.groupValues[1] }
                }
            } finally { c.disconnect() }
            ctx.lastVersionCheckMs = System.currentTimeMillis()
        } catch (_: Exception) {}
    }
}
