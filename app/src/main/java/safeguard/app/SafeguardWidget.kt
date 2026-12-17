package safeguard.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.widget.RemoteViews
import java.text.NumberFormat

/** Widget da tela inicial: escudo pra ligar/desligar e o contador de hoje. */
class SafeguardWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, views(ctx))
    }

    companion object {
        fun updateAll(ctx: Context) {
            try {
                val m = AppWidgetManager.getInstance(ctx)
                val ids = m.getAppWidgetIds(ComponentName(ctx, SafeguardWidget::class.java))
                if (ids.isNotEmpty()) m.updateAppWidget(ids, views(ctx))
            } catch (_: Exception) {}
        }

        private fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val on = Engine.running
            val paused = Engine.paused
            val today = Engine.blockedToday()
            v.setTextViewText(R.id.widget_status, when { paused -> "[ PAUSADO ]"; on -> "[ PROTEGIDO ]"; else -> "[ DESLIGADO ]" })
            v.setTextColor(R.id.widget_status, if (on && !paused) C.ACCENT else C.TEXT)
            v.setTextViewText(R.id.widget_count, "${NumberFormat.getIntegerInstance().format(today)} bloqueados hoje")
            v.setInt(R.id.widget_icon, "setColorFilter", if (on && !paused) C.ACCENT else C.MUTED)

            // Sem autorização de VPN ainda, o toque abre o app; senão liga/desliga direto.
            val click = if (VpnService.prepare(ctx) == null) {
                PendingIntent.getForegroundService(
                    ctx, 10,
                    Intent(ctx, SafeguardVpnService::class.java).setAction(SafeguardVpnService.ACTION_TOGGLE),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            } else {
                PendingIntent.getActivity(ctx, 11, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            }
            v.setOnClickPendingIntent(R.id.widget_root, click)
            return v
        }
    }
}
