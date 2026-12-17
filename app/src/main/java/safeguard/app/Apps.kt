package safeguard.app

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Process

/** Descobre nome e ícone dos apps a partir do UID ou do pacote. */
object Apps {
    data class Info(val pkg: String, val label: String, val icon: Drawable?)

    private val byUid = HashMap<Int, Info?>()

    /** Apps que aparecem na gaveta de apps (o resto é coisa do sistema). */
    fun launchable(ctx: Context): List<Info> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != ctx.packageName }
            .map { Info(it.packageName, pm.getApplicationLabel(it).toString(), null) }
            .sortedBy { it.label.lowercase() }
    }

    fun icon(ctx: Context, pkg: String): Drawable? =
        try { ctx.packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }

    /** Nome do app dono de [uid]; null se desconhecido. UIDs abaixo de 10000 são do sistema. */
    @Synchronized
    fun forUid(ctx: Context, uid: Int): Info? {
        if (uid < 0) return null
        if (byUid.containsKey(uid)) return byUid[uid]
        val info = if (uid < Process.FIRST_APPLICATION_UID) {
            Info("android", "Sistema Android", null)
        } else {
            val pm = ctx.packageManager
            val pkg = pm.getPackagesForUid(uid)?.firstOrNull()
            pkg?.let {
                try {
                    val ai = pm.getApplicationInfo(it, 0)
                    Info(it, pm.getApplicationLabel(ai).toString(), pm.getApplicationIcon(ai))
                } catch (_: Exception) { Info(it, it, null) }
            }
        }
        byUid[uid] = info
        return info
    }
}
