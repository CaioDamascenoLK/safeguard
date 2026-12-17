package safeguard.app

import android.content.Context
import safeguard.app.Prefs.lastUpdateMs
import safeguard.app.Prefs.lastUpdateStatus
import java.net.HttpURLConnection
import java.net.URL

/** Baixa as listas ativas. Bloqueante: chame fora da thread principal. */
object ListUpdater {
    data class Result(val ok: Int, val failed: Int)

    @Synchronized
    fun updateAll(ctx: Context): Result {
        var ok = 0
        var failed = 0
        for (url in Prefs.enabledLists(ctx)) {
            if (download(url)) ok++ else failed++
        }
        ctx.lastUpdateMs = System.currentTimeMillis()
        ctx.lastUpdateStatus = when {
            failed == 0 -> "Listas atualizadas"
            ok == 0 -> "Não consegui baixar as listas (usando as últimas salvas)"
            else -> "$ok atualizada(s), $failed com erro (mantive a versão anterior)"
        }
        Engine.rebuildMatcher(ctx)
        return Result(ok, failed)
    }

    /** Baixa e salva lendo direto do download, sem montar o texto todo na memória. */
    private fun download(url: String): Boolean = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "Safeguard")
        try {
            c.responseCode == 200 && c.inputStream.use { Engine.store.saveStream(url, it) }
        } finally {
            c.disconnect()
        }
    } catch (_: Exception) {
        false
    }
}
