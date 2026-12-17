package safeguard.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import safeguard.app.Prefs.autoUpdate
import safeguard.app.Prefs.dnsProviderId
import safeguard.app.Prefs.lastUpdateMs
import safeguard.app.Prefs.lastUpdateStatus
import safeguard.app.Prefs.notifAsked
import safeguard.app.Prefs.startOnBoot
import safeguard.core.Learner
import safeguard.core.LogEntry
import java.text.DateFormat
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private val REQ_VPN = 1
    private val REQ_NOTIF = 2
    private val main = Handler(Looper.getMainLooper())
    private val nf = NumberFormat.getIntegerInstance()

    private lateinit var pages: List<View>
    private lateinit var navItems: List<LinearLayout>
    private var current = 0
    private var built = false

    // Início
    private lateinit var shield: DotMatrixView
    private lateinit var statusChip: TextView
    private lateinit var counter: TextView
    private lateinit var counterLabel: TextView
    private lateinit var learnedValue: TextView
    private lateinit var suggestValue: TextView
    private lateinit var pauseCard: LinearLayout
    private lateinit var pauseText: TextView
    private lateinit var pauseIcon: ImageView
    private lateinit var updateCard: LinearLayout
    private lateinit var updateText: TextView
    private lateinit var warningCard: TextView
    private var shownCount = 0

    // Registro
    private lateinit var skull: DotMatrixView
    private lateinit var haText: TextView
    private lateinit var skullCount: TextView
    private lateinit var onlyBlockedChip: TextView
    private var onlyBlocked = false
    private val logAdapter = LogAdapter()
    private var lastBlockedSeen = -1
    private var haUntil = 0L
    private var logScrolling = false

    // Sugestões
    private lateinit var suggestBox: LinearLayout
    private var suggestSignature = ""

    // Números
    private lateinit var chart: BarChartView
    private lateinit var todayValue: TextView
    private lateinit var weekValue: TextView
    private lateinit var monthValue: TextView
    private lateinit var topDomainsBox: LinearLayout
    private lateinit var topAppsBox: LinearLayout

    // Ajustes
    private lateinit var dnsBox: LinearLayout
    private lateinit var listsBox: LinearLayout
    private lateinit var rulesBox: LinearLayout
    private lateinit var updateStatus: TextView
    private lateinit var versionText: TextView
    private lateinit var appsCountText: TextView

    // Apps
    private val appsAdapter = AppsAdapter()
    private var allApps: List<Apps.Info> = emptyList()
    private var appsFilter = ""
    private val iconCache = HashMap<String, Drawable?>()

    private val onEngineChange: () -> Unit = { refresh() }
    private val ticker = object : Runnable {
        override fun run() {
            refreshHome()
            if (current == 1) refreshLog()
            main.postDelayed(this, if (current == 1) 300 else 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        val root = vbox().apply { setBackgroundColor(C.BG) }
        val content = FrameLayout(this)
        pages = listOf(buildHome(), buildLog(), buildSuggestions(), buildStats(), buildSettings(), buildApps())
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(-1, -1)); it.visibility = View.GONE }
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(buildNav())
        applyInsets(root)
        setContentView(root)
        built = true
        show(0, animate = false)
        firstRunDownload()
    }

    override fun onResume() {
        super.onResume()
        Engine.addListener(onEngineChange)
        refresh()
        main.post(ticker)
        Engine.uiVisible = true
        // Só confere se tem versão nova; a instalação automática roda no trabalho diário,
        // pra não reiniciar o app no meio do uso. Pelo banner dá pra atualizar na hora.
        Thread {
            UpdateChecker.check(applicationContext)
            main.post { refreshHome() }
        }.start()
    }

    override fun onPause() {
        super.onPause()
        Engine.removeListener(onEngineChange)
        main.removeCallbacks(ticker)
        Engine.uiVisible = false
    }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        when (current) {
            0 -> @Suppress("DEPRECATION") super.onBackPressed()
            5 -> show(4)
            else -> show(0)
        }
    }

    private fun page(content: View): ScrollView = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(content)
    }

    private fun title(t: String, sub: String? = null): View {
        val box = vbox()
        box.addView(text(t, 26f, bold = true))
        if (sub != null) box.addView(text(sub, 14f, C.MUTED).margins(this, top = 6))
        return box
    }

    // ================= Início =================

    private fun buildHome(): View {
        val p = vbox(20)
        val header = hbox()
        header.addView(text("Safeguard", 24f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        statusChip = chip("Desligado", C.MUTED, C.SURFACE2)
        header.addView(statusChip)
        p.addView(header)

        updateCard = hbox().apply {
            background = touchable(C.ACCENT_BG, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
        }
        updateText = text("", 14f, C.ACCENT, bold = true)
        updateCard.addView(updateText, LinearLayout.LayoutParams(0, -2, 1f))
        updateCard.addView(button("Atualizar", primary = true) { updateNowFromBanner() })
        p.addView(updateCard.margins(this, top = 16))

        shield = DotMatrixView(this, DotMatrixView.Kind.SHIELD, 7f).apply {
            isClickable = true
            contentDescription = "Ligar ou desligar"
            setOnClickListener {
                animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(4f)).start()
                }.start()
                toggle()
            }
        }
        p.addView(shield, LinearLayout.LayoutParams(dp(220), dp(250)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(18)
        })

        counter = text("0", 46f, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = -0.02f }
        p.addView(counter.margins(this, top = 8))
        counterLabel = text("", 14f, C.MUTED).apply { gravity = Gravity.CENTER }
        p.addView(counterLabel.margins(this, top = 8))

        val row = hbox()
        fun statCard(label: String, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val c = vbox(16).apply { background = touchable(C.SURFACE, 18); setOnClickListener { onClick() }; pressable() }
            c.addView(text(label, 13f, C.MUTED))
            val v = text("0", 22f, bold = true)
            c.addView(v.margins(this, top = 6))
            return c to v
        }
        val (lc, lv) = statCard("Aprendidos") { show(2) }
        val (sc, sv) = statCard("Sugestões") { show(2) }
        learnedValue = lv; suggestValue = sv
        row.addView(lc, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
        row.addView(sc, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(row.margins(this, top = 24))

        pauseCard = hbox().apply {
            background = touchable(C.SURFACE, 18)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnClickListener {
                if (Engine.paused) Engine.resume(this@MainActivity) else Engine.pause(this@MainActivity, 5)
                refreshHome()
            }
            pressable()
        }
        pauseIcon = icon(R.drawable.ic_pause, C.TEXT, 20)
        pauseCard.addView(pauseIcon)
        pauseText = text("Pausar por 5 minutos", 15f)
        pauseCard.addView(pauseText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        pauseCard.addView(icon(R.drawable.ic_chevron, C.MUTED, 18))
        p.addView(pauseCard.margins(this, top = 10))

        warningCard = text("", 13f, C.WARN).apply {
            background = shape(C.WARN_BG, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
        }
        p.addView(warningCard.margins(this, top = 10))
        return page(p)
    }

    private fun refreshHome() {
        if (!built) return
        val on = Engine.running
        val paused = Engine.paused
        shield.state = when { paused -> DotMatrixView.State.PAUSED; on -> DotMatrixView.State.ON; else -> DotMatrixView.State.OFF }
        val (label, fg, bg) = when {
            paused -> Triple("Pausado", C.WARN, C.WARN_BG)
            on -> Triple("Ativo", C.ACCENT, C.ACCENT_BG)
            else -> Triple("Desligado", C.MUTED, C.SURFACE2)
        }
        if (statusChip.text != label) {
            statusChip.text = label
            statusChip.animateTextColor(fg)
            statusChip.background = shape(bg, 999)
        }
        val today = Engine.blockedToday()
        if (today != shownCount) { counter.animateNumber(shownCount, today); shownCount = today }
        counterLabel.text = if (on || today > 0) "anúncios bloqueados hoje" else "Toque no escudo pra ligar"

        learnedValue.text = nf.format(Engine.learnedCount)
        val suggestions = Engine.learner.items().count {
            it.kind == Learner.Kind.SUGGEST_BLOCK || it.kind == Learner.Kind.SUGGEST_ALLOW
        }
        suggestValue.text = nf.format(suggestions)
        suggestValue.setTextColor(if (suggestions > 0) C.WARN else C.TEXT)

        pauseCard.visibility = if (on) View.VISIBLE else View.GONE
        if (paused) {
            val left = ((Engine.pausedUntilMs - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            pauseText.text = "Retomar agora · faltam %d:%02d".format(left / 60, left % 60)
            pauseIcon.setImageResource(R.drawable.ic_play)
        } else {
            pauseText.text = "Pausar por 5 minutos"
            pauseIcon.setImageResource(R.drawable.ic_pause)
        }

        val newVersion = UpdateChecker.available(this)
        val showUpdate = newVersion != null
        if (showUpdate && updateCard.visibility != View.VISIBLE) { updateCard.visibility = View.VISIBLE; updateCard.enter() }
        if (!showUpdate) updateCard.visibility = View.GONE
        if (newVersion != null) updateText.text = "Versão ${newVersion.removePrefix("v")} disponível"

        if (isPrivateDnsStrict()) {
            warningCard.text = "O \"DNS particular\" do Android está com um servidor fixo, e ele passa por fora do Safeguard. " +
                "Mude pra \"Automático\" ou \"Desativado\" em Configurações > Rede e internet > DNS particular."
            warningCard.visibility = View.VISIBLE
        } else {
            warningCard.visibility = View.GONE
        }
    }

    private fun updateNowFromBanner() {
        toast("Baixando a versão nova...")
        Thread {
            AutoUpdater.run(applicationContext, force = true)
            main.post {
                if (!packageManager.canRequestPackageInstalls()) openUrl(UpdateChecker.RELEASES_URL)
            }
        }.start()
    }

    private fun isPrivateDnsStrict(): Boolean = try {
        Settings.Global.getString(contentResolver, "private_dns_mode") == "hostname"
    } catch (_: Exception) { false }

    private fun toggle() {
        if (Engine.running) {
            SafeguardVpnService.stop(this)
            return
        }
        // Um pedido de permissão de cada vez: primeiro notificações, depois a VPN.
        if (Build.VERSION.SDK_INT >= 33 && !notifAsked &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifAsked = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            return
        }
        askVpnAndStart()
    }

    private fun askVpnAndStart() {
        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            try { startActivityForResult(prepare, REQ_VPN) } catch (_: Exception) { toast("Não consegui abrir a autorização de VPN") }
        } else {
            SafeguardVpnService.start(this)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF) askVpnAndStart()
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                SafeguardVpnService.start(this)
                SafeguardWidget.updateAll(this)
            } else {
                toast("Sem a autorização de VPN o Safeguard não consegue filtrar")
            }
        }
    }

    // ================= Registro =================

    private fun buildLog(): View {
        val p = vbox(20)
        p.addView(title("Registro"))
        val head = hbox().apply { background = shape(C.SURFACE, 18); setPadding(dp(12), dp(12), dp(16), dp(12)) }
        skull = DotMatrixView(this, DotMatrixView.Kind.SKULL, 3.4f)
        head.addView(skull, LinearLayout.LayoutParams(dp(96), dp(108)))
        val side = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        haText = text("", 18f, C.DANGER, bold = true).apply { letterSpacing = 0.12f }
        side.addView(haText)
        skullCount = text("0", 28f, bold = true)
        side.addView(skullCount.margins(this, top = 4))
        side.addView(text("barrados hoje", 13f, C.MUTED).margins(this, top = 4))
        head.addView(side, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(head.margins(this, top = 16))

        onlyBlockedChip = chip("Só bloqueados", C.MUTED, C.SURFACE2).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener {
                onlyBlocked = !onlyBlocked
                text = if (onlyBlocked) "✓ Só bloqueados" else "Só bloqueados"
                setTextColor(if (onlyBlocked) C.DANGER else C.MUTED)
                background = shape(if (onlyBlocked) C.DANGER_BG else C.SURFACE2, 999)
                refreshLog(force = true)
            }
            pressable()
        }
        p.addView(onlyBlockedChip, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14); bottomMargin = dp(10) })

        val list = ListView(this).apply {
            adapter = logAdapter
            divider = ColorDrawable(0)
            dividerHeight = dp(6)
            selector = ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            setOnItemClickListener { _, view, _, _ -> (view.tag as? LogEntry)?.let { showDomainActions(it) } }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView, state: Int) { logScrolling = state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE }
                override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {}
            })
        }
        p.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        return p
    }

    private fun refreshLog(force: Boolean = false) {
        val blocked = Engine.blockedToday()
        if (lastBlockedSeen in 0 until blocked) {
            skull.laugh()
            haUntil = System.currentTimeMillis() + 2200
        }
        lastBlockedSeen = blocked
        skullCount.text = nf.format(blocked)
        val laughing = System.currentTimeMillis() < haUntil
        haText.text = if (laughing) (if ((System.currentTimeMillis() / 300) % 2 == 0L) "HA HA" else "HA  HA") else ""
        if (logScrolling && !force) return
        val all = Engine.log.recent()
        val items = if (onlyBlocked) all.filter { it.blocked } else all
        if (!force && items.firstOrNull() == logAdapter.items.firstOrNull() && items.size == logAdapter.items.size) return
        logAdapter.items = items
        logAdapter.notifyDataSetChanged()
    }

    private fun dot(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setSize(dp(10), dp(10))
    }

    private fun rowView(): LinearLayout = hbox().apply {
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = shape(C.SURFACE, 14)
        layoutParams = AbsListView.LayoutParams(-1, -2)
        addView(ImageView(context).apply { tag = "icon" }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) })
        val texts = vbox()
        texts.addView(mono("", 13f).apply { tag = "title" })
        texts.addView(text("", 12f, C.MUTED).apply { tag = "sub"; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }
            .margins(context, top = 5))
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private inner class LogAdapter : BaseAdapter() {
        var items: List<LogEntry> = emptyList()
        private val seen = HashSet<LogEntry>()
        private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val e = items[position]
            val row = (convertView as? LinearLayout) ?: rowView()
            row.tag = e
            val app = Apps.forUid(this@MainActivity, e.uid)
            val icon = row.findViewWithTag<ImageView>("icon")
            if (app?.icon != null) { icon.setImageDrawable(app.icon); icon.setPadding(0, 0, 0, 0) }
            else { icon.setImageDrawable(dot(if (e.blocked) C.DANGER else C.ACCENT)); icon.setPadding(dp(9), dp(9), dp(9), dp(9)) }
            row.findViewWithTag<TextView>("title").apply {
                text = e.domain
                setTextColor(if (e.blocked) C.DANGER else C.TEXT)
            }
            row.findViewWithTag<TextView>("sub").text = listOfNotNull(
                if (e.blocked) "Bloqueado" else "Permitido", app?.label, timeFmt.format(Date(e.timeMs)),
            ).joinToString("  ·  ")
            // linha nova entra deslizando
            if (seen.add(e) && seen.size > 1 && position < 3) row.enter()
            else { row.animate().cancel(); row.alpha = 1f; row.translationY = 0f }
            if (seen.size > 2000) seen.clear()
            return row
        }
    }

    private fun showDomainActions(e: LogEntry) {
        val domain = e.domain
        val rules = Engine.rules
        val app = Apps.forUid(this, e.uid)
        val isLearned = Engine.learner.learnedDomains().any { domain == it || domain.endsWith(".$it") }
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options.add("Sempre liberar" to { rules.allow(domain); Engine.rebuildMatcher(this, reloadLists = false) })
        options.add("Sempre bloquear" to { rules.block(domain); Engine.rebuildMatcher(this, reloadLists = false) })
        if (isLearned) options.add("Desfazer o que o Safeguard aprendeu" to {
            Engine.learner.learnedDomains().filter { domain == it || domain.endsWith(".$it") }.forEach { Engine.undoLearned(this, it) }
        })
        if (domain in rules.allowed || domain in rules.blocked) options.add("Remover minha regra" to { rules.remove(domain); Engine.rebuildMatcher(this, reloadLists = false) })
        if (app != null && app.pkg != "android" && app.pkg !in Prefs.excludedApps(this)) {
            options.add("Tirar ${app.label} do filtro" to {
                Prefs.setExcluded(this, app.pkg, true); Engine.restartVpn(this)
            })
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(domain)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                options[which].second()
                toast("Pronto")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ================= Sugestões =================

    private fun buildSuggestions(): View {
        val p = vbox(20)
        p.addView(title("Sugestões", "O que o Safeguard aprendeu observando seu celular"))
        suggestBox = vbox()
        p.addView(suggestBox.margins(this, top = 12))
        return page(p)
    }

    private fun refreshSuggestions(force: Boolean = false) {
        val items = Engine.learner.items()
        val sig = items.joinToString { it.domain + it.kind }
        if (!force && sig == suggestSignature) return
        suggestSignature = sig
        suggestBox.removeAllViews()

        val groups = listOf(
            Triple(Learner.Kind.SUGGEST_BLOCK, "Parece anúncio ou rastreio", "Bloquear"),
            Triple(Learner.Kind.SUGGEST_ALLOW, "Parece ser do próprio app", "Liberar"),
            Triple(Learner.Kind.LEARNED, "Bloqueados por aprendizado", "Desfazer"),
            Triple(Learner.Kind.REVERTED, "Desfeitos (algo estava quebrando)", ""),
        )
        var delay = 0L
        var any = false
        for ((kind, header, action) in groups) {
            val list = items.filter { it.kind == kind }.take(if (kind == Learner.Kind.REVERTED) 10 else 40)
            if (list.isEmpty()) continue
            any = true
            suggestBox.addView(sectionTitle(header.uppercase()).margins(this, top = 18, bottom = 8))
            for (it in list) {
                val row = suggestionRow(it, kind, action)
                suggestBox.addView(row.margins(this, bottom = 8))
                row.enter(delay); delay = (delay + 40).coerceAtMost(400)
            }
        }
        if (!any) {
            val empty = card(20)
            empty.addView(text("Nada por aqui ainda", 16f, bold = true))
            empty.addView(text("Com o Safeguard ligado, ele vai observando os domínios que passam. " +
                "O que tiver cara de anúncio aparece aqui, e o que ele tiver certeza é bloqueado sozinho.", 14f, C.MUTED)
                .margins(this, top = 8))
            suggestBox.addView(empty.margins(this, top = 8))
            empty.enter()
        }
    }

    private fun suggestionRow(item: Learner.Item, kind: Learner.Kind, action: String): View {
        val row = hbox().apply { background = shape(C.SURFACE, 16); setPadding(dp(14), dp(12), dp(10), dp(12)) }
        val texts = vbox()
        texts.addView(mono(item.domain, 13f))
        val app = Apps.forUid(this, item.uid)
        val (chipText, fg, bg) = when (kind) {
            Learner.Kind.LEARNED -> Triple("Aprendido", C.ACCENT, C.ACCENT_BG)
            Learner.Kind.SUGGEST_BLOCK -> Triple("Suspeito · ${item.score}%", C.WARN, C.WARN_BG)
            Learner.Kind.SUGGEST_ALLOW -> Triple("Liberar?", C.INFO, C.INFO_BG)
            else -> Triple("Desfeito", C.MUTED, C.SURFACE2)
        }
        val meta = hbox()
        meta.addView(chip(chipText, fg, bg))
        app?.let { meta.addView(text(it.label, 12f, C.MUTED).margins(this, start = 8)) }
        texts.addView(meta.margins(this, top = 8))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        val d = item.domain
        when (kind) {
            Learner.Kind.SUGGEST_BLOCK -> {
                row.addView(button("Ignorar", fg = C.MUTED, bg = C.SURFACE) { Engine.dismissSuggestion(d) })
                row.addView(button(action, fg = C.WARN, bg = C.WARN_BG) { Engine.acceptBlockSuggestion(this, d); toast("$d bloqueado") })
            }
            Learner.Kind.SUGGEST_ALLOW -> {
                row.addView(button("Ignorar", fg = C.MUTED, bg = C.SURFACE) { Engine.dismissSuggestion(d) })
                row.addView(button(action, fg = C.INFO, bg = C.INFO_BG) { Engine.acceptAllowSuggestion(this, d); toast("$d liberado") })
            }
            Learner.Kind.LEARNED ->
                row.addView(button(action, fg = C.TEXT, bg = C.SURFACE2) { Engine.undoLearned(this, d); toast("Desfeito") })
            else -> {}
        }
        return row
    }

    // ================= Números =================

    private fun buildStats(): View {
        val p = vbox(20)
        p.addView(title("Números", "Bloqueios dos últimos 14 dias"))
        chart = BarChartView(this).apply {
            background = shape(C.SURFACE, 18)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        p.addView(chart, LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(16) })

        val row = hbox()
        fun metric(label: String): TextView {
            val c = vbox(14).apply { background = shape(C.SURFACE, 16) }
            c.addView(text(label, 12f, C.MUTED))
            val v = text("0", 20f, bold = true)
            c.addView(v.margins(this, top = 6))
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = if (row.childCount < 2) dp(8) else 0 })
            return v
        }
        todayValue = metric("Hoje"); weekValue = metric("7 dias"); monthValue = metric("30 dias")
        p.addView(row.margins(this, top = 10))

        p.addView(sectionTitle("MAIS BLOQUEADOS HOJE").margins(this, top = 24, bottom = 8))
        topDomainsBox = vbox()
        p.addView(topDomainsBox)
        p.addView(sectionTitle("APPS MAIS INSISTENTES HOJE").margins(this, top = 20, bottom = 8))
        topAppsBox = vbox()
        p.addView(topAppsBox)
        return page(p)
    }

    private fun refreshStats() {
        val now = System.currentTimeMillis()
        val days = Engine.stats.dailyBlocked(now, 30)
        val fmt = DateTimeFormatter.ofPattern("d")
        chart.data = days.takeLast(14).map { (d, n) -> d.format(fmt) to n }
        todayValue.text = nf.format(days.last().second)
        weekValue.text = nf.format(days.takeLast(7).sumOf { it.second })
        monthValue.text = nf.format(days.sumOf { it.second })

        topDomainsBox.removeAllViews()
        val domains = Engine.stats.topBlockedDomains(now, 5)
        if (domains.isEmpty()) topDomainsBox.addView(text("Nada bloqueado hoje ainda.", 14f, C.MUTED))
        val maxD = domains.maxOfOrNull { it.second } ?: 1
        for ((d, n) in domains) topDomainsBox.addView(barRow(null, d, n, maxD, mono = true).margins(this, bottom = 8))

        topAppsBox.removeAllViews()
        val apps = Engine.stats.topBlockedApps(now, 5)
        if (apps.isEmpty()) topAppsBox.addView(text(
            if (Build.VERSION.SDK_INT < 29) "Precisa de Android 10 ou mais novo." else "Nada ainda hoje.", 14f, C.MUTED))
        val maxA = apps.maxOfOrNull { it.second } ?: 1
        for ((uid, n) in apps) {
            val app = Apps.forUid(this, uid)
            topAppsBox.addView(barRow(app?.icon, app?.label ?: "App desconhecido", n, maxA).margins(this, bottom = 8))
        }
    }

    /** Linha com barrinha de proporção que cresce animada. */
    private fun barRow(icon: Drawable?, title: String, n: Int, max: Int, mono: Boolean = false): View {
        val box = vbox().apply { background = shape(C.SURFACE, 14); setPadding(dp(14), dp(12), dp(14), dp(12)) }
        val top = hbox()
        if (icon != null) top.addView(ImageView(this).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
        top.addView((if (mono) mono(title, 13f) else text(title, 14f)), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(text(nf.format(n), 13f, C.MUTED))
        box.addView(top)
        val track = FrameLayout(this).apply { background = shape(C.SURFACE2, 999) }
        val bar = View(this).apply { background = shape(C.DANGER, 999); pivotX = 0f; scaleX = 0f }
        track.addView(bar, FrameLayout.LayoutParams(-1, dp(4)))
        box.addView(track, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(10) })
        bar.animate().scaleX(n.toFloat() / max).setDuration(700).setInterpolator(DecelerateInterpolator(2f)).start()
        return box
    }

    // ================= Ajustes =================

    private fun switchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = hbox().apply { setPadding(0, dp(10), 0, dp(10)) }
        val t = vbox()
        t.addView(text(title, 15f))
        t.addView(text(sub, 12f, C.MUTED).margins(this, top = 4))
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.ACCENT, C.MUTED))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.ACCENT_BG, C.SURFACE2))
            setOnCheckedChangeListener { _, c -> onChange(c) }
        })
        return row
    }

    private fun buildSettings(): View {
        val p = vbox(20)
        p.addView(title("Ajustes"))

        p.addView(sectionTitle("PROTEÇÃO").margins(this, top = 20, bottom = 8))
        val prot = card(16).apply { setPadding(dp(16), dp(6), dp(16), dp(6)) }
        prot.addView(switchRow("Ligar quando o celular ligar", "Se estava ligado antes de reiniciar", startOnBoot) { startOnBoot = it })
        prot.addView(switchRow("Atualizar o app sozinho", "Baixa e instala versões novas", autoUpdate) { autoUpdate = it })
        p.addView(prot)

        val appsRow = hbox().apply {
            background = touchable(C.SURFACE, 18)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnClickListener { show(5) }
            pressable()
        }
        val at = vbox()
        at.addView(text("Apps fora do filtro", 15f))
        appsCountText = text("", 12f, C.MUTED)
        at.addView(appsCountText.margins(this, top = 4))
        appsRow.addView(at, LinearLayout.LayoutParams(0, -2, 1f))
        appsRow.addView(icon(R.drawable.ic_chevron, C.MUTED, 18))
        p.addView(appsRow.margins(this, top = 10))

        p.addView(sectionTitle("DNS").margins(this, top = 24, bottom = 8))
        p.addView(text("Pra onde vão as consultas que não são bloqueadas. As criptografadas escondem da operadora e do Wi-Fi quais sites você acessa.",
            13f, C.MUTED).margins(this, bottom = 10))
        dnsBox = vbox()
        p.addView(dnsBox)

        p.addView(sectionTitle("LISTAS DE BLOQUEIO").margins(this, top = 24, bottom = 8))
        p.addView(text("As recomendadas vêm do catálogo do Safeguard e se atualizam sozinhas todo dia. Segure uma lista sua pra remover.",
            13f, C.MUTED).margins(this, bottom = 10))
        listsBox = vbox()
        p.addView(listsBox)
        val urlInput = EditText(this).apply {
            hint = "Colar URL de uma lista"
            setHintTextColor(C.MUTED)
            setTextColor(C.TEXT)
            isSingleLine = true
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            background = shape(C.SURFACE, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            textSize = 14f
        }
        p.addView(urlInput.margins(this, top = 4))
        val row = hbox()
        row.addView(button("Adicionar") {
            val url = urlInput.text.toString().trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) toast("A URL precisa começar com http:// ou https://")
            else { Prefs.addList(this, url); urlInput.setText(""); refreshSettings(); updateListsNow() }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(button("Atualizar agora", primary = true) { updateListsNow() }, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(row.margins(this, top = 10))
        updateStatus = text("", 12f, C.MUTED)
        p.addView(updateStatus.margins(this, top = 10))

        p.addView(sectionTitle("SUAS REGRAS").margins(this, top = 24, bottom = 8))
        rulesBox = vbox()
        p.addView(rulesBox)

        p.addView(sectionTitle("SOBRE").margins(this, top = 24, bottom = 8))
        val about = card(16)
        versionText = text("", 14f)
        about.addView(versionText)
        about.addView(button("Procurar atualização") {
            versionText.text = "Procurando..."
            Thread {
                UpdateChecker.check(applicationContext, force = true)
                main.post {
                    refreshSettings(); refreshHome()
                    if (UpdateChecker.available(this) == null) toast("Você já está na versão mais nova")
                }
            }.start()
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        p.addView(about)
        return page(p)
    }

    private fun refreshSettings() {
        val excludedCount = Prefs.excludedApps(this).size
        appsCountText.text = if (excludedCount == 0) "Nenhum app excluído" else "$excludedCount app(s) passam direto"

        dnsBox.removeAllViews()
        val currentDns = dnsProviderId
        for (prov in DnsProviders.ALL) {
            val selected = prov.id == currentDns
            val item = hbox().apply {
                background = touchable(if (selected) C.ACCENT_BG else C.SURFACE, 16, if (selected) C.ACCENT else 0)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener {
                    if (dnsProviderId != prov.id) { dnsProviderId = prov.id; Engine.restartVpn(this@MainActivity); refreshSettings() }
                }
            }
            val t = vbox()
            t.addView(text(prov.name, 15f, if (selected) C.ACCENT else C.TEXT, bold = selected))
            t.addView(text(prov.description, 12f, C.MUTED).margins(this, top = 4))
            item.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            if (prov.dohUrl != null) item.addView(chip("Criptografado", C.ACCENT, if (selected) C.BG else C.ACCENT_BG))
            dnsBox.addView(item.margins(this, bottom = 8))
        }

        listsBox.removeAllViews()
        val enabled = Prefs.enabledLists(this).toSet()
        for (url in Prefs.allLists(this)) {
            val item = hbox().apply { background = shape(C.SURFACE, 16); setPadding(dp(16), dp(10), dp(10), dp(10)) }
            val t = vbox()
            t.addView(text(Prefs.listName(url), 14f).apply { maxLines = 2 })
            t.addView(text(if (Prefs.isCustom(url)) "Sua lista" else "Recomendada", 12f, C.MUTED).margins(this, top = 4))
            item.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(Switch(this).apply {
                isChecked = url in enabled
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.ACCENT, C.MUTED))
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.ACCENT_BG, C.SURFACE2))
                setOnCheckedChangeListener { _, checked ->
                    Prefs.setEnabled(this@MainActivity, url, checked)
                    Engine.rebuildMatcher(this@MainActivity)
                    if (checked && !Engine.store.has(url)) updateListsNow()
                }
            })
            if (Prefs.isCustom(url)) {
                item.setOnLongClickListener {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Remover esta lista?").setMessage(url)
                        .setPositiveButton("Remover") { _, _ -> Prefs.removeList(this, url); refreshSettings(); Engine.rebuildMatcher(this) }
                        .setNegativeButton("Cancelar", null).show()
                    true
                }
            }
            listsBox.addView(item.margins(this, bottom = 8))
        }
        val last = lastUpdateMs
        updateStatus.text = if (last == 0L) "Ainda não baixei as listas" else
            "$lastUpdateStatus · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last))}"

        rulesBox.removeAllViews()
        val rules = Engine.rules
        val all = rules.allowed.map { it to true } + rules.blocked.map { it to false }
        if (all.isEmpty()) rulesBox.addView(text("Nenhuma ainda. Toque num domínio no Registro pra criar.", 14f, C.MUTED))
        for ((domain, allowed) in all) {
            val r = hbox().apply { background = shape(C.SURFACE, 14); setPadding(dp(14), dp(12), dp(10), dp(12)) }
            r.addView(chip(if (allowed) "Liberado" else "Bloqueado", if (allowed) C.ACCENT else C.DANGER, if (allowed) C.ACCENT_BG else C.DANGER_BG))
            r.addView(mono(domain, 13f).margins(this, start = 10), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
            r.addView(button("Remover", fg = C.MUTED, bg = C.SURFACE) { rules.remove(domain); Engine.rebuildMatcher(this, reloadLists = false); refreshSettings() })
            rulesBox.addView(r.margins(this, bottom = 8))
        }

        val newer = UpdateChecker.available(this)
        versionText.text = "Versão instalada: ${UpdateChecker.installedVersion(this)}" +
            if (newer != null) "\nVersão nova disponível: ${newer.removePrefix("v")}" else ""
    }

    private fun updateListsNow() {
        updateStatus.text = "Baixando listas..."
        Thread { ListUpdater.updateAll(applicationContext); main.post { refreshSettings() } }.start()
    }

    private fun firstRunDownload() {
        if (lastUpdateMs == 0L) Thread { ListUpdater.updateAll(applicationContext); main.post { refresh() } }.start()
    }

    // ================= Apps fora do filtro =================

    private fun buildApps(): View {
        val p = vbox(20)
        val head = hbox()
        head.addView(icon(R.drawable.ic_back, C.TEXT, 24).apply {
            setOnClickListener { show(4) }
            background = touchable(C.BG, 999)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        })
        head.addView(text("Apps fora do filtro", 22f, bold = true).margins(this, start = 10), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        p.addView(head)
        p.addView(text("Apps marcados passam direto, sem bloqueio. Bom pra app de banco ou jogo que trava sem anúncio.", 13f, C.MUTED)
            .margins(this, top = 10, bottom = 12))
        val search = EditText(this).apply {
            hint = "Procurar app"
            setHintTextColor(C.MUTED)
            setTextColor(C.TEXT)
            isSingleLine = true
            textSize = 14f
            background = shape(C.SURFACE, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { appsFilter = s.toString().trim().lowercase(); refreshApps() }
            })
        }
        p.addView(search.margins(this, bottom = 10))
        val list = ListView(this).apply {
            adapter = appsAdapter
            divider = ColorDrawable(0)
            dividerHeight = dp(6)
            selector = ColorDrawable(0)
            setOnItemClickListener { _, _, pos, _ -> toggleExcluded(appsAdapter.items[pos]) }
        }
        p.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        return p
    }

    private fun loadApps() {
        if (allApps.isNotEmpty()) { refreshApps(); return }
        Thread {
            val apps = Apps.launchable(applicationContext)
            main.post { allApps = apps; refreshApps() }
        }.start()
    }

    private fun refreshApps() {
        val excluded = Prefs.excludedApps(this)
        appsAdapter.excluded = excluded
        appsAdapter.items = allApps
            .filter { appsFilter.isEmpty() || appsFilter in it.label.lowercase() || appsFilter in it.pkg }
            .sortedWith(compareBy({ it.pkg !in excluded }, { it.label.lowercase() }))
        appsAdapter.notifyDataSetChanged()
    }

    private fun toggleExcluded(app: Apps.Info) {
        Prefs.setExcluded(this, app.pkg, app.pkg !in Prefs.excludedApps(this))
        Engine.restartVpn(this)
        refreshApps()
    }

    private inner class AppsAdapter : BaseAdapter() {
        var items: List<Apps.Info> = emptyList()
        var excluded: Set<String> = emptySet()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val app = items[position]
            val row = (convertView as? LinearLayout) ?: rowView().apply {
                addView(Switch(context).apply {
                    tag = "switch"; isClickable = false; isFocusable = false
                    thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.WARN, C.MUTED))
                    trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.WARN_BG, C.SURFACE2))
                })
            }
            val ic = iconCache.getOrPut(app.pkg) { Apps.icon(this@MainActivity, app.pkg) }
            row.findViewWithTag<ImageView>("icon").apply { setImageDrawable(ic); setPadding(0, 0, 0, 0) }
            row.findViewWithTag<TextView>("title").apply { text = app.label; typeface = android.graphics.Typeface.DEFAULT; textSize = 15f }
            val off = app.pkg in excluded
            row.findViewWithTag<TextView>("sub").text = if (off) "Passa direto, sem bloqueio" else "Filtrado"
            row.findViewWithTag<Switch>("switch").isChecked = off
            return row
        }
    }

    // ================= Navegação =================

    private val navDefs = listOf(
        Triple(R.drawable.ic_nav_home, "Início", 0),
        Triple(R.drawable.ic_nav_log, "Registro", 1),
        Triple(R.drawable.ic_nav_bulb, "Sugestões", 2),
        Triple(R.drawable.ic_nav_chart, "Números", 3),
        Triple(R.drawable.ic_nav_settings, "Ajustes", 4),
    )

    private fun buildNav(): View {
        val bar = hbox().apply {
            setBackgroundColor(C.BG)
            setPadding(dp(6), dp(6), dp(6), dp(8))
        }
        navItems = navDefs.map { (res, label, idx) ->
            vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
                val pill = FrameLayout(context).apply { tag = "pill" }
                pill.addView(icon(res, C.MUTED, 22).apply { tag = "icon" }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
                addView(pill, LinearLayout.LayoutParams(dp(56), dp(30)))
                addView(text(label, 11f, C.MUTED).apply { tag = "label"; gravity = Gravity.CENTER }.margins(context, top = 4),
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
                setOnClickListener { show(idx) }
                bar.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        val wrap = vbox()
        wrap.addView(View(this).apply { setBackgroundColor(C.BORDER) }, LinearLayout.LayoutParams(-1, dp(1)))
        wrap.addView(bar)
        return wrap
    }

    private fun show(i: Int, animate: Boolean = true) {
        val old = current
        current = i
        pages.forEachIndexed { idx, v ->
            if (idx == i) {
                v.visibility = View.VISIBLE
                if (animate && old != i) {
                    v.alpha = 0f
                    v.translationY = dp(14).toFloat()
                    v.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
                }
            } else if (v.visibility == View.VISIBLE) {
                if (animate) v.animate().alpha(0f).setDuration(120).withEndAction { if (current != idx) v.visibility = View.GONE }.start()
                else v.visibility = View.GONE
            }
        }
        val navIndex = if (i == 5) 4 else i
        navItems.forEachIndexed { idx, item ->
            val sel = idx == navIndex
            val pill = item.findViewWithTag<FrameLayout>("pill")
            pill.background = if (sel) shape(C.ACCENT_BG, 999) else null
            item.findViewWithTag<ImageView>("icon").imageTintList = ColorStateList.valueOf(if (sel) C.ACCENT else C.MUTED)
            item.findViewWithTag<TextView>("label").setTextColor(if (sel) C.ACCENT else C.MUTED)
            if (sel && animate) { pill.scaleX = 0.7f; pill.animate().scaleX(1f).setDuration(300).setInterpolator(OvershootInterpolator(2.5f)).start() }
        }
        if (i == 5) loadApps()
        refresh()
    }

    private fun refresh() {
        if (!built) return
        refreshHome()
        when (current) {
            1 -> refreshLog(force = true)
            2 -> refreshSuggestions()
            3 -> refreshStats()
            4 -> refreshSettings()
            5 -> refreshApps()
        }
    }

    private fun applyInsets(root: View) {
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
    }

    private fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { toast(url) }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
