package safeguard.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import safeguard.app.Prefs.attemptedAtMs
import safeguard.app.Prefs.attemptedTag
import safeguard.app.Prefs.autoUpdate
import safeguard.app.Prefs.failedTag
import safeguard.app.Prefs.permNotifiedTag
import safeguard.app.Prefs.latestApkUrl
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização automática: baixa o APK da última Release e instala pelo PackageInstaller.
 * Como é o próprio app se atualizando, no Android 12+ a instalação pode acontecer sem pedir nada;
 * quando o sistema exigir confirmação, aparece uma notificação "toque pra atualizar".
 */
object AutoUpdater {
    private const val TAG = "SafeguardUpdate"
    private const val CHANNEL = "safeguard_updates"
    private const val RETRY_MS = 6L * 60 * 60 * 1000

    /** Bloqueante: chame fora da thread principal. */
    @Synchronized
    fun run(ctx: Context, force: Boolean = false) {
        if (!ctx.autoUpdate && !force) return
        val tag = UpdateChecker.available(ctx) ?: return
        val url = ctx.latestApkUrl
        if (url.isEmpty() || tag == ctx.failedTag) return
        if (!force && ctx.attemptedTag == tag && System.currentTimeMillis() - ctx.attemptedAtMs < RETRY_MS) return
        ctx.attemptedTag = tag
        ctx.attemptedAtMs = System.currentTimeMillis()

        if (!ctx.packageManager.canRequestPackageInstalls()) {
            if (ctx.permNotifiedTag == tag && !force) return // avisa uma vez por versão
            ctx.permNotifiedTag = tag
            notify(ctx, "Permita que o Safeguard se atualize",
                "Toque e ative \"Permitir desta fonte\". É só uma vez.",
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            return
        }
        val apk = download(ctx, url) ?: return
        install(ctx, apk, tag)
    }

    private fun download(ctx: Context, url: String): File? = try {
        val out = File(ctx.cacheDir, "update.apk")
        val c = URL(url).openConnection() as HttpURLConnection // segue o redirecionamento do GitHub
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "Safeguard")
        try {
            if (c.responseCode != 200) null
            else { c.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }; out }
        } finally { c.disconnect() }
    } catch (e: Exception) {
        Log.w(TAG, "download", e); null
    }

    private fun install(ctx: Context, apk: File, tag: String) {
        try {
            Engine.saveStats() // a instalação reinicia o app: guarda estatísticas e aprendizado antes
            val pi = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                s.openWrite("safeguard.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    s.fsync(out)
                }
                val result = Intent(ctx, InstallResultReceiver::class.java).putExtra("tag", tag)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                s.commit(PendingIntent.getBroadcast(ctx, 20, result, flags).intentSender)
            }
        } catch (e: Exception) {
            Log.w(TAG, "install", e)
        } finally {
            apk.delete() // a sessão já copiou o arquivo
        }
    }

    fun notify(ctx: Context, title: String, text: String, open: Intent) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Atualizações", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(ctx, 21, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            nm.notify(2, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build())
        } catch (_: SecurityException) { /* sem permissão de notificação */ }
    }
}

/** Recebe o resultado da instalação. Se o Android pedir confirmação, vira notificação. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                if (Engine.uiVisible) {
                    // App aberto: mostra a confirmação na hora
                    try { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
                }
                AutoUpdater.notify(ctx, "Atualização do Safeguard pronta",
                    "Toque pra instalar a versão ${intent.getStringExtra("tag")?.removePrefix("v") ?: "nova"}", confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> {
                Log.w("SafeguardUpdate", "falhou: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                intent.getStringExtra("tag")?.let { ctx.failedTag = it }
            }
        }
    }
}
