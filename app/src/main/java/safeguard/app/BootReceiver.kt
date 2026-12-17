package safeguard.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import safeguard.app.Prefs.startOnBoot
import safeguard.app.Prefs.wantRunning

/** Religa o bloqueio quando o celular liga ou quando o app é atualizado. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            AutoUpdater.notify(ctx, "Safeguard atualizado",
                "Versão ${UpdateChecker.installedVersion(ctx)} instalada", Intent(ctx, MainActivity::class.java))
        }
        if (!ctx.wantRunning) return
        if (action == Intent.ACTION_BOOT_COMPLETED && !ctx.startOnBoot) return
        if (VpnService.prepare(ctx) != null) return // autorização da VPN foi revogada
        try { SafeguardVpnService.start(ctx) } catch (_: Exception) {}
    }
}
