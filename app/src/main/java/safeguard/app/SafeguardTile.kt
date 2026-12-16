package safeguard.app

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Bloco nas Configurações rápidas pra ligar e desligar sem abrir o app. */
class SafeguardTile : TileService() {

    companion object {
        fun refresh(ctx: Context) {
            try {
                TileService.requestListeningState(ctx, ComponentName(ctx, SafeguardTile::class.java))
            } catch (_: Exception) {}
        }
    }

    override fun onStartListening() {
        val t = qsTile ?: return
        t.state = if (Engine.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Safeguard"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (Engine.running) "Ligado" else "Desligado"
        t.updateTile()
    }

    override fun onClick() {
        if (Engine.running) {
            SafeguardVpnService.stop(this)
        } else if (VpnService.prepare(this) == null) {
            try {
                SafeguardVpnService.start(this)
            } catch (_: Exception) {
                openApp()
            }
        } else {
            openApp() // primeira vez: precisa autorizar a VPN no app
        }
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}
