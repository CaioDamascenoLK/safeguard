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

    private val listener: () -> Unit = { render(Engine.running) }

    override fun onStartListening() {
        Engine.addListener(listener)
        render(Engine.running)
    }

    override fun onStopListening() {
        Engine.removeListener(listener)
    }

    private fun render(on: Boolean) {
        val t = qsTile ?: return
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Safeguard"
        if (Build.VERSION.SDK_INT >= 29) {
            t.subtitle = when {
                Engine.paused -> "Pausado"
                on -> "Ligado"
                else -> "Desligado"
            }
        }
        t.updateTile()
    }

    override fun onClick() {
        if (Engine.running) {
            render(false) // mostra na hora; o estado real chega pelo listener
            SafeguardVpnService.stop(this)
        } else if (VpnService.prepare(this) == null) {
            try {
                render(true)
                SafeguardVpnService.start(this)
            } catch (_: Exception) {
                render(false)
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
