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
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import safeguard.app.Prefs.dnsProviderId
import safeguard.app.Prefs.lastUpdateMs
import safeguard.app.Prefs.lastUpdateStatus
import safeguard.app.Prefs.notifAsked
import safeguard.app.Prefs.crtEffect
import safeguard.app.Prefs.startOnBoot
import safeguard.core.LogEntry
import java.text.DateFormat
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Date

class MainActivity : Activity() {

    private val REQ_VPN = 1
    private val REQ_NOTIF = 2
    private val main = Handler(Looper.getMainLooper())
    private val nf = NumberFormat.getIntegerInstance()

    private lateinit var pages: List<View>
    private lateinit var tabs: List<TextView>
    private var currentTab = 0
    private var built = false
    private lateinit var scanlines: ScanlineView

    // Início
    private lateinit var shield: DotMatrixView
    private lateinit var statusText: TextView
    private lateinit var counterText: TextView
    private lateinit var listSizeText: TextView
    private lateinit var pauseButton: TextView
    private lateinit var warningText: TextView
    private lateinit var updateBanner: TextView

    // Registro
    private lateinit var onlyBlocked: CheckBox
    private lateinit var skull: DotMatrixView
    private lateinit var haText: TextView
    private lateinit var skullCount: TextView
    private var lastBlockedSeen = -1
    private var haUntil = 0L
    private val logAdapter = LogAdapter()

    // Apps
    private val appsAdapter = AppsAdapter()
    private var allApps: List<Apps.Info> = emptyList()
    private var appsFilter = ""
    private val iconCache = HashMap<String, Drawable?>()

    // Números
    private lateinit var chart: BarChartView
    private lateinit var totalsText: TextView
    private lateinit var topDomainsBox: LinearLayout
    private lateinit var topAppsBox: LinearLayout

    // Ajustes
    private lateinit var dnsBox: LinearLayout
    private lateinit var listsBox: LinearLayout
    private lateinit var rulesBox: LinearLayout
    private lateinit var updateStatus: TextView
    private lateinit var versionText: TextView

    private val onEngineChange: () -> Unit = { refreshAll() }
    private val ticker = object : Runnable {
        override fun run() {
            refreshHome()
            if (currentTab == 1) refreshLog()
            main.postDelayed(this, if (currentTab == 1) 300 else 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = vbox().apply { setBackgroundColor(C.BG) }
        val content = FrameLayout(this).apply { setPadding(dp(8), dp(8), dp(8), dp(8)) }
        pages = listOf(
            window("safeguard.exe", buildHome()),
            window("registro.log", buildLog()),
            window("apps.cfg", buildApps()),
            window("numeros.dat", buildStats()),
            window("ajustes.cfg", buildSettings()),
        )
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(buildTabBar())
        applyInsets(root)
        val screen = FrameLayout(this)
        screen.addView(root, FrameLayout.LayoutParams(-1, -1))
        scanlines = ScanlineView(this)
        screen.addView(scanlines, FrameLayout.LayoutParams(-1, -1))
        setContentView(screen)
        built = true
        applyCrt()
        showTab(0)
        firstRunDownload()
    }

    override fun onResume() {
        super.onResume()
        Engine.addListener(onEngineChange)
        refreshAll()
        main.post(ticker)
        Thread { UpdateChecker.check(applicationContext); main.post { refreshHome() } }.start()
    }

    override fun onPause() {
        super.onPause()
        Engine.removeListener(onEngineChange)
        main.removeCallbacks(ticker)
    }

    // ================= Início =================

    private fun buildHome(): View {
        val page = vbox(16).apply { gravity = Gravity.CENTER_HORIZONTAL }
        updateBanner = text("", 13f, C.BG, bold = true).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(C.ACCENT)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
            setOnClickListener { openUrl(UpdateChecker.RELEASES_URL) }
        }
        page.addView(updateBanner.margins(this, bottom = 12))
        page.addView(prompt("./escudo --status").margins(this, top = 4))

        shield = DotMatrixView(this, DotMatrixView.Kind.SHIELD, 7f).apply {
            setOnClickListener { toggle() }
            isClickable = true
            contentDescription = "Ligar ou desligar"
        }
        page.addView(shield, LinearLayout.LayoutParams(dp(230), dp(260)).apply { topMargin = dp(16) })

        statusText = text("", 20f, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = 0.1f }
        page.addView(statusText.margins(this, top = 12))
        counterText = text("", 14f, C.TITLE_TEXT).apply { gravity = Gravity.CENTER }
        page.addView(counterText.margins(this, top = 8))
        listSizeText = text("", 13f, C.MUTED).apply { gravity = Gravity.CENTER }
        page.addView(listSizeText.margins(this, top = 4))
        pauseButton = pillButton("pausar 5 min", primary = false) {
            if (Engine.paused) Engine.resume(this) else Engine.pause(this, 5)
            refreshHome()
        }
        page.addView(pauseButton, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20) })
        warningText = text("", 13f, C.DANGER).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0x22FF5F5F); setStroke(dp(1), C.DANGER) }
            visibility = View.GONE
        }
        page.addView(warningText.margins(this, top = 24))
        return ScrollView(this).apply { addView(page); isFillViewport = true }
    }

    private fun refreshHome() {
        if (!built) return
        val on = Engine.running
        val paused = Engine.paused
        val active = on && !paused
        shield.state = when { paused -> DotMatrixView.State.PAUSED; on -> DotMatrixView.State.ON; else -> DotMatrixView.State.OFF }
        statusText.text = when { paused -> "[ PAUSADO ]"; on -> "[ PROTEGIDO ]"; else -> "[ DESLIGADO ]" }
        statusText.setTextColor(if (active) C.ACCENT else C.MUTED)
        val today = Engine.blockedToday()
        counterText.text = if (on || today > 0) "${nf.format(today)} ameaças bloqueadas hoje" else "toque no escudo pra ligar"
        listSizeText.text = "${nf.format(Engine.blockedDomainCount)} domínios na lista de bloqueio"

        pauseButton.visibility = if (on) View.VISIBLE else View.GONE
        if (paused) {
            val left = ((Engine.pausedUntilMs - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            pauseButton.text = "> retomar agora · %d:%02d".format(left / 60, left % 60)
        } else {
            pauseButton.text = "> pausar 5 min"
        }

        val newVersion = UpdateChecker.available(this)
        updateBanner.visibility = if (newVersion != null) View.VISIBLE else View.GONE
        if (newVersion != null) updateBanner.text = "Versão ${newVersion.removePrefix("v")} disponível · toque pra baixar"

        if (isPrivateDnsStrict()) {
            warningText.text = "O \"DNS particular\" do Android está com um servidor fixo. " +
                "Ele passa por fora do Safeguard. Mude pra \"Automático\" ou \"Desativado\" em " +
                "Configurações > Rede e internet > DNS particular."
            warningText.visibility = View.VISIBLE
        } else {
            warningText.visibility = View.GONE
        }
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
            try {
                startActivityForResult(prepare, REQ_VPN)
            } catch (_: Exception) {
                toast("Não consegui abrir a autorização de VPN")
            }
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
                SafeguardWidget.updateAll(this) // o widget passa a ligar direto
            } else {
                toast("Sem a autorização de VPN o Safeguard não consegue filtrar")
            }
        }
    }

    // ================= Registro =================

    private fun buildLog(): View {
        val page = vbox(12)
        val header = hbox()
        skull = DotMatrixView(this, DotMatrixView.Kind.SKULL, 3.6f)
        header.addView(skull, LinearLayout.LayoutParams(dp(110), dp(124)))
        val side = vbox().apply { setPadding(dp(12), 0, 0, 0) }
        haText = text("", 18f, C.DANGER, bold = true).apply { letterSpacing = 0.15f }
        side.addView(haText)
        skullCount = text("", 13f, C.TITLE_TEXT)
        side.addView(skullCount)
        side.addView(text("barrados hoje", 12f, C.MUTED))
        header.addView(side, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(header)
        onlyBlocked = CheckBox(this).apply {
            text = "Só bloqueados"
            setTextColor(C.MUTED)
            buttonTintList = ColorStateList.valueOf(C.ACCENT)
            setOnCheckedChangeListener { _, _ -> refreshLog() }
        }
        onlyBlocked.typeface = MONO
        page.addView(onlyBlocked.margins(this, top = 6))
        page.addView(prompt("tail -f registro.log  # toque numa linha").margins(this, top = 2, bottom = 8))
        val list = ListView(this).apply {
            adapter = logAdapter
            divider = ColorDrawable(0)
            dividerHeight = dp(4)
            // A entrada vem da própria linha tocada, não da posição (a lista muda sozinha a cada segundo).
            setOnItemClickListener { _, view, _, _ -> (view.tag as? LogEntry)?.let { showDomainActions(it) } }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView, state: Int) { logScrolling = state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE }
                override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {}
            })
        }
        page.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }

    private var logScrolling = false

    private fun refreshLog() {
        // A caveira ri quando o número de bloqueios sobe.
        val blocked = Engine.blockedToday()
        if (lastBlockedSeen in 0 until blocked) {
            skull.laugh()
            haUntil = System.currentTimeMillis() + 2200
        }
        lastBlockedSeen = blocked
        skullCount.text = nf.format(blocked)
        val laughing = System.currentTimeMillis() < haUntil
        haText.text = if (laughing) (if ((System.currentTimeMillis() / 300) % 2 == 0L) "HA HA" else "HA  HA") else ""
        if (logScrolling) return
        val all = Engine.log.recent()
        logAdapter.items = if (onlyBlocked.isChecked) all.filter { it.blocked } else all
        logAdapter.notifyDataSetChanged()
    }

    private fun iconRow(): LinearLayout = hbox().apply {
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = rounded(C.SURFACE2)
        layoutParams = AbsListView.LayoutParams(-1, -2)
        addView(ImageView(context).apply { tag = "icon" }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
        val texts = vbox()
        texts.addView(text("", 15f).apply { tag = "title"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.MIDDLE })
        texts.addView(text("", 12f, C.MUTED).apply { tag = "sub"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun dot(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setSize(dp(12), dp(12))
    }

    private inner class LogAdapter : BaseAdapter() {
        var items: List<LogEntry> = emptyList()
        private val timeFmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val e = items[position]
            val row = (convertView as? LinearLayout) ?: iconRow()
            row.tag = e
            val app = Apps.forUid(this@MainActivity, e.uid)
            val icon = row.findViewWithTag<ImageView>("icon")
            if (app?.icon != null) {
                icon.setImageDrawable(app.icon)
                icon.setPadding(0, 0, 0, 0)
            } else {
                icon.setImageDrawable(dot(if (e.blocked) C.DANGER else C.ACCENT))
                icon.setPadding(dp(7), dp(7), dp(7), dp(7))
            }
            row.findViewWithTag<TextView>("title").apply {
                text = (if (e.blocked) "BLOQ " else "ok   ") + e.domain
                setTextColor(if (e.blocked) C.DANGER else C.TEXT)
            }
            row.findViewWithTag<TextView>("sub").text =
                "[" + timeFmt.format(Date(e.timeMs)) + "] <" + (app?.label ?: "desconhecido") + ">"
            return row
        }
    }

    private fun showDomainActions(e: LogEntry) {
        val domain = e.domain
        val rules = Engine.rules
        val app = Apps.forUid(this, e.uid)
        val options = mutableListOf("Sempre liberar $domain", "Sempre bloquear $domain")
        if (domain in rules.allowed || domain in rules.blocked) options.add("Remover minha regra")
        val canExclude = app != null && app.pkg != "android" && app.pkg !in Prefs.excludedApps(this)
        if (canExclude) options.add("Tirar ${app!!.label} do filtro")
        AlertDialog.Builder(this)
            .setTitle(domain)
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    0 -> rules.allow(domain)
                    1 -> rules.block(domain)
                    else -> when {
                        options[which] == "Remover minha regra" -> rules.remove(domain)
                        canExclude -> {
                            Prefs.setExcluded(this, app!!.pkg, true)
                            Engine.restartVpn(this)
                            toast("${app.label} agora passa por fora do Safeguard")
                            return@setItems
                        }
                    }
                }
                Engine.rebuildMatcher(this)
                toast("Pronto, vale pras próximas consultas")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ================= Apps =================

    private fun buildApps(): View {
        val page = vbox(16)
        page.addView(prompt("cat apps.cfg"))
        page.addView(text("Apps marcados passam direto, sem bloqueio. Bom pra app de banco ou jogo que trava sem anúncio.",
            12f, C.TEXT).margins(this, top = 6, bottom = 10))
        val search = EditText(this).apply {
            hint = "grep app..."
            typeface = MONO
            setHintTextColor(C.MUTED)
            setTextColor(C.TEXT)
            isSingleLine = true
            background = rounded(C.SURFACE2)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { appsFilter = s.toString().trim().lowercase(); refreshApps() }
            })
        }
        page.addView(search.margins(this, bottom = 10))
        val list = ListView(this).apply {
            adapter = appsAdapter
            divider = ColorDrawable(0)
            dividerHeight = dp(4)
            setOnItemClickListener { _, _, pos, _ -> toggleExcluded(appsAdapter.items[pos]) }
        }
        page.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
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
        val now = app.pkg !in Prefs.excludedApps(this)
        Prefs.setExcluded(this, app.pkg, now)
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
            val row = (convertView as? LinearLayout) ?: iconRow().apply {
                addView(Switch(context).apply {
                    tag = "switch"
                    isClickable = false // a linha inteira é o botão
                    isFocusable = false
                })
            }
            val icon = iconCache.getOrPut(app.pkg) { Apps.icon(this@MainActivity, app.pkg) }
            row.findViewWithTag<ImageView>("icon").apply { setImageDrawable(icon); setPadding(0, 0, 0, 0) }
            row.findViewWithTag<TextView>("title").text = app.label
            val off = app.pkg in excluded
            row.findViewWithTag<TextView>("sub").text = if (off) "Fora do filtro" else "Filtrado"
            row.findViewWithTag<Switch>("switch").apply {
                isChecked = off
                thumbTintList = ColorStateList.valueOf(if (off) C.DANGER else C.MUTED)
            }
            return row
        }
    }

    // ================= Números =================

    private fun buildStats(): View {
        val page = vbox(16)
        page.addView(prompt("./stats --dias 14"))
        page.addView(text("Bloqueios dos últimos 14 dias", 12f, C.TEXT).margins(this, top = 6, bottom = 10))
        chart = BarChartView(this).apply {
            background = rounded(C.SURFACE2)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        page.addView(chart, LinearLayout.LayoutParams(-1, dp(180)))
        totalsText = text("", 14f, C.TEXT)
        page.addView(totalsText.margins(this, top = 12))

        page.addView(text("[ mais bloqueados hoje ]", 14f, C.ACCENT, bold = true).margins(this, top = 24))
        topDomainsBox = vbox()
        page.addView(topDomainsBox.margins(this, top = 8))

        page.addView(text("[ apps mais insistentes hoje ]", 14f, C.ACCENT, bold = true).margins(this, top = 24))
        topAppsBox = vbox()
        page.addView(topAppsBox.margins(this, top = 8))
        return ScrollView(this).apply { addView(page) }
    }

    private fun refreshStats() {
        val now = System.currentTimeMillis()
        val days = Engine.stats.dailyBlocked(now, 30)
        val fmt = DateTimeFormatter.ofPattern("d")
        chart.data = days.takeLast(14).map { (d, n) -> d.format(fmt) to n }
        val today = days.last().second
        val week = days.takeLast(7).sumOf { it.second }
        val month = days.sumOf { it.second }
        totalsText.text = "Hoje: ${nf.format(today)}   ·   7 dias: ${nf.format(week)}   ·   30 dias: ${nf.format(month)}"

        topDomainsBox.removeAllViews()
        val domains = Engine.stats.topBlockedDomains(now, 5)
        if (domains.isEmpty()) topDomainsBox.addView(text("Nada bloqueado hoje ainda.", 14f, C.MUTED))
        for ((d, n) in domains) topDomainsBox.addView(statRow(null, d, "${nf.format(n)} bloqueios").margins(this, bottom = 8))

        topAppsBox.removeAllViews()
        val apps = Engine.stats.topBlockedApps(now, 5)
        if (apps.isEmpty()) {
            topAppsBox.addView(text(
                if (Build.VERSION.SDK_INT < 29) "Precisa de Android 10 ou mais novo." else "Nada ainda hoje.", 14f, C.MUTED))
        }
        for ((uid, n) in apps) {
            val app = Apps.forUid(this, uid)
            topAppsBox.addView(statRow(app?.icon, app?.label ?: "App desconhecido", "${nf.format(n)} bloqueios")
                .margins(this, bottom = 8))
        }
    }

    private fun statRow(icon: Drawable?, title: String, sub: String): View {
        val row = iconRow()
        row.layoutParams = LinearLayout.LayoutParams(-1, -2)
        val iv = row.findViewWithTag<ImageView>("icon")
        if (icon != null) iv.setImageDrawable(icon) else { iv.setImageDrawable(dot(C.DANGER)); iv.setPadding(dp(10), dp(10), dp(10), dp(10)) }
        row.findViewWithTag<TextView>("title").text = title
        row.findViewWithTag<TextView>("sub").text = sub
        return row
    }

    // ================= Ajustes =================

    private fun buildSettings(): View {
        val page = vbox(16)
        page.addView(prompt("nano ajustes.cfg"))

        page.addView(text("[ dns ]", 14f, C.ACCENT, bold = true).margins(this, top = 20))
        page.addView(text("Pra onde vão as consultas que não são bloqueadas. As opções com cadeado são criptografadas: " +
            "nem a operadora nem o Wi-Fi veem quais sites você acessa.", 13f, C.MUTED).margins(this, top = 2, bottom = 8))
        dnsBox = vbox()
        page.addView(dnsBox)

        page.addView(text("[ geral ]", 14f, C.ACCENT, bold = true).margins(this, top = 24))
        val bootRow = hbox().apply {
            background = rounded(C.SURFACE2)
            setPadding(dp(14), dp(10), dp(8), dp(10))
        }
        val bootTexts = vbox()
        bootTexts.addView(text("Ligar quando o celular ligar", 14f))
        bootTexts.addView(text("Se estava ligado antes de reiniciar", 12f, C.MUTED))
        bootRow.addView(bootTexts, LinearLayout.LayoutParams(0, -2, 1f))
        bootRow.addView(Switch(this).apply {
            isChecked = startOnBoot
            thumbTintList = ColorStateList.valueOf(if (isChecked) C.ACCENT else C.MUTED)
            setOnCheckedChangeListener { v, checked ->
                startOnBoot = checked
                (v as Switch).thumbTintList = ColorStateList.valueOf(if (checked) C.ACCENT else C.MUTED)
            }
        })
        page.addView(bootRow.margins(this, top = 8))
        val crtRow = hbox().apply {
            background = rounded(C.SURFACE2)
            setPadding(dp(14), dp(10), dp(8), dp(10))
        }
        val crtTexts = vbox()
        crtTexts.addView(text("Efeito de monitor antigo", 14f))
        crtTexts.addView(text("Linhas de varredura tipo CRT", 12f, C.MUTED))
        crtRow.addView(crtTexts, LinearLayout.LayoutParams(0, -2, 1f))
        crtRow.addView(Switch(this).apply {
            isChecked = crtEffect
            thumbTintList = ColorStateList.valueOf(if (isChecked) C.ACCENT else C.MUTED)
            setOnCheckedChangeListener { v, checked ->
                crtEffect = checked
                (v as Switch).thumbTintList = ColorStateList.valueOf(if (checked) C.ACCENT else C.MUTED)
                applyCrt()
            }
        })
        page.addView(crtRow.margins(this, top = 8))

        page.addView(text("[ listas de bloqueio ]", 14f, C.ACCENT, bold = true).margins(this, top = 24))
        page.addView(text("Atualizam sozinhas uma vez por dia. Segure uma lista sua pra remover.", 13f, C.MUTED)
            .margins(this, top = 2, bottom = 8))
        listsBox = vbox()
        page.addView(listsBox)

        val urlInput = EditText(this).apply {
            hint = "colar url de uma lista"
            typeface = MONO
            setHintTextColor(C.MUTED)
            setTextColor(C.TEXT)
            isSingleLine = true
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(C.SURFACE2)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        page.addView(urlInput.margins(this, top = 4))
        val row = hbox()
        row.addView(pillButton("Adicionar", primary = false) {
            val url = urlInput.text.toString().trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                toast("A URL precisa começar com http:// ou https://")
            } else {
                Prefs.addList(this, url)
                urlInput.setText("")
                refreshSettings()
                updateNow()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(pillButton("Atualizar agora") { updateNow() }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(row.margins(this, top = 10))
        updateStatus = text("", 13f, C.MUTED)
        page.addView(updateStatus.margins(this, top = 8))

        page.addView(text("[ suas regras ]", 14f, C.ACCENT, bold = true).margins(this, top = 24))
        page.addView(text("Toque pra remover", 13f, C.MUTED).margins(this, top = 2, bottom = 8))
        rulesBox = vbox()
        page.addView(rulesBox)

        page.addView(text("[ sobre ]", 14f, C.ACCENT, bold = true).margins(this, top = 24))
        versionText = text("", 14f, C.MUTED)
        page.addView(versionText.margins(this, top = 4))
        page.addView(pillButton("Procurar atualização", primary = false) {
            versionText.text = "Procurando..."
            Thread {
                UpdateChecker.check(applicationContext, force = true)
                main.post {
                    refreshSettings(); refreshHome()
                    if (UpdateChecker.available(this) == null) toast("Você já está na versão mais nova")
                }
            }.start()
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        return ScrollView(this).apply { addView(page) }
    }

    private fun refreshSettings() {
        // DNS
        dnsBox.removeAllViews()
        val current = dnsProviderId
        for (p in DnsProviders.ALL) {
            val selected = p.id == current
            val item = hbox().apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) 0x143BFF7A else C.SURFACE2); setStroke(dp(1), if (selected) C.ACCENT else C.BORDER)
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setOnClickListener {
                    if (dnsProviderId != p.id) {
                        dnsProviderId = p.id
                        Engine.restartVpn(this@MainActivity)
                        refreshSettings()
                    }
                }
            }
            val texts = vbox()
            texts.addView(text((if (selected) "(*) " else "( ) ") + p.name + if (p.dohUrl != null) "  [criptografado]" else "", 14f, if (selected) C.ACCENT else C.TEXT, bold = selected))
            texts.addView(text(p.description, 12f, C.MUTED))
            item.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            dnsBox.addView(item.margins(this, bottom = 8))
        }

        // Listas
        listsBox.removeAllViews()
        val enabled = Prefs.enabledLists(this).toSet()
        for (url in Prefs.allLists(this)) {
            val item = hbox().apply {
                background = rounded(C.SURFACE2)
                setPadding(dp(14), dp(10), dp(8), dp(10))
            }
            item.addView(text(prettyName(url), 14f).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(Switch(this).apply {
                isChecked = url in enabled
                thumbTintList = ColorStateList.valueOf(if (isChecked) C.ACCENT else C.MUTED)
                setOnCheckedChangeListener { v, checked ->
                    (v as Switch).thumbTintList = ColorStateList.valueOf(if (checked) C.ACCENT else C.MUTED)
                    Prefs.setEnabled(this@MainActivity, url, checked)
                    Engine.rebuildMatcher(this@MainActivity)
                    if (checked && Engine.store.load(url) == null) updateNow()
                }
            })
            if (url !in Prefs.DEFAULT_LISTS) {
                item.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle("Remover esta lista?").setMessage(url)
                        .setPositiveButton("Remover") { _, _ ->
                            Prefs.removeList(this, url); refreshSettings(); Engine.rebuildMatcher(this)
                        }
                        .setNegativeButton("Cancelar", null).show()
                    true
                }
            }
            listsBox.addView(item.margins(this, bottom = 8))
        }
        val last = lastUpdateMs
        updateStatus.text = if (last == 0L) "Ainda não baixei as listas" else
            "$lastUpdateStatus · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last))}"

        // Regras
        rulesBox.removeAllViews()
        val rules = Engine.rules
        val all = rules.allowed.map { it to true } + rules.blocked.map { it to false }
        if (all.isEmpty()) rulesBox.addView(text("Nenhuma ainda. Use o Registro pra criar.", 14f, C.MUTED))
        for ((domain, allowed) in all) {
            val t = text("${if (allowed) "[+] liberado" else "[x] bloqueado"}   $domain", 14f,
                if (allowed) C.ACCENT else C.DANGER).apply {
                background = rounded(C.SURFACE2)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setOnClickListener {
                    rules.remove(domain); Engine.rebuildMatcher(this@MainActivity); refreshSettings()
                }
            }
            rulesBox.addView(t.margins(this, bottom = 8))
        }

        val newer = UpdateChecker.available(this)
        versionText.text = "Versão instalada: ${UpdateChecker.installedVersion(this)}" +
            if (newer != null) "\nVersão nova disponível: ${newer.removePrefix("v")} (veja na tela Início)" else ""
    }

    private fun prettyName(url: String): String = when {
        "StevenBlack" in url -> "StevenBlack (anúncios + malware)"
        url == Prefs.HAGEZI_PRO -> "HaGeZi Pro (anúncios + rastreadores)"
        url == Prefs.HAGEZI_TIF_MINI -> "HaGeZi TIF Mini (golpes, phishing e malware)"
        else -> url.removePrefix("https://").removePrefix("http://")
    }

    private fun updateNow() {
        updateStatus.text = "Baixando listas..."
        Thread {
            ListUpdater.updateAll(applicationContext)
            main.post { refreshSettings() }
        }.start()
    }

    private fun firstRunDownload() {
        if (lastUpdateMs == 0L) Thread { ListUpdater.updateAll(applicationContext); main.post { refreshAll() } }.start()
    }

    // ================= Navegação =================

    private val tabLabels = listOf("início", "registro", "apps", "números", "ajustes")

    private fun buildTabBar(): View {
        val bar = hbox().apply {
            background = android.graphics.drawable.GradientDrawable().apply { setColor(C.SURFACE); setStroke(dp(1), C.BORDER) }
            setPadding(0, dp(2), 0, dp(2))
        }
        tabs = tabLabels.mapIndexed { i, label ->
            text(label, 12f, C.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                isSingleLine = true
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { showTab(i) }
                bar.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        return bar
    }

    private fun showTab(i: Int) {
        currentTab = i
        pages.forEachIndexed { idx, v -> v.visibility = if (idx == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { idx, t ->
            t.setTextColor(if (idx == i) C.ACCENT else C.MUTED)
            t.text = (if (idx == i) ">" else " ") + tabLabels[idx]
        }
        if (i == 2) loadApps()
        refreshAll()
    }

    private fun refreshAll() {
        if (!built) return
        refreshHome()
        when (currentTab) {
            1 -> refreshLog()
            2 -> refreshApps()
            3 -> refreshStats()
            4 -> refreshSettings()
        }
    }

    private fun applyInsets(root: View) {
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
    }

    private fun applyCrt() {
        scanlines.visibility = if (crtEffect) View.VISIBLE else View.GONE
    }

    private fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { toast(url) }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
