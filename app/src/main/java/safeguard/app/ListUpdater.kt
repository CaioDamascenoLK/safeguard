package safeguard.app

import android.content.Context
import safeguard.app.Prefs.lastUpdateMs
import safeguard.app.Prefs.lastUpdateStatus
import java.net.HttpURLConnection
import java.net.URL

/** Baixa as listas ativas. Bloqueante: chame fora da thread principal. */
object ListUpdater {
    private const val MAX_BYTES = 30 * 1024 * 1024

    data class Result(val ok: Int, val failed: Int)

    @Synchronized
    fun updateAll(ctx: Context): Result {
        var ok = 0
        var failed = 0
        for (url in Prefs.enabledLists(ctx)) {
            val body = download(url)
            if (body != null && Engine.store.save(url, body)) ok++ else failed++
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

    private fun download(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "Safeguard")
        try {
            if (c.responseCode != 200) null
            else c.inputStream.use { input ->
                val bytes = input.readNBytesCompat(MAX_BYTES)
                String(bytes, Charsets.UTF_8)
            }
        } finally {
            c.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
