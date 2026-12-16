package safeguard.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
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
import safeguard.app.Prefs.lastUpdateMs
import safeguard.app.Prefs.lastUpdateStatus
import safeguard.core.LogEntry
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.time.ZoneId

class MainActivity : Activity() {

    private val REQ_VPN = 1
    private val main = Handler(Looper.getMainLooper())
    private val nf = NumberFormat.getIntegerInstance()

    private lateinit var pages: List<View>
    private lateinit var tabs: List<TextView>
    private var currentTab = 0

    // Início
    private lateinit var powerButton: FrameLayout
    private lateinit var powerIcon: ImageView
    private lateinit var statusText: TextView
    private lateinit var counterText: TextView
    private lateinit var listSizeText: TextView
    private lateinit var warningText: TextView

    // Registro
    private lateinit var onlyBlocked: CheckBox
    private val logAdapter = LogAdapter()

    // Listas
    private lateinit var listsBox: LinearLayout
    private lateinit var rulesBox: LinearLayout
    private lateinit var updateStatus: TextView

    private val onEngineChange: () -> Unit = { refreshAll() }
    private val ticker = object : Runnable {
        override fun run() {
            refreshHome()
            if (currentTab == 1) refreshLog()
            main.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = vbox().apply { setBackgroundColor(C.BG) }
        val content = FrameLayout(this)
        pages = listOf(buildHome(), buildLog(), buildLists())
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(buildTabBar())
        applyInsets(root)
        setContentView(root)
        showTab(0)
        firstRunDownload()
    }

    override fun onResume() {
        super.onResume()
        Engine.addListener(onEngineChange)
        refreshAll()
        main.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        Engine.removeListener(onEngineChange)
        main.removeCallbacks(ticker)
    }

    // ---------- Início ----------

    private fun buildHome(): View {
        val page = vbox(24).apply { gravity = Gravity.CENTER_HORIZONTAL }
        page.addView(text("Safeguard", 26f, bold = true).margins(this, top = 8))
        page.addView(text("Bloqueador de anúncios pro celular inteiro", 14f, C.MUTED).margins(this, top = 4))

        powerIcon = ImageView(this).apply { setImageResource(R.drawable.ic_shield) }
        powerButton = FrameLayout(this).apply {
            addView(powerIcon, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
            setOnClickListener { toggle() }
            isClickable = true
        }
        page.addView(powerButton, LinearLayout.LayoutParams(dp(200), dp(200)).apply { topMargin = dp(48) })

        statusText = text("", 22f, bold = true).apply { gravity = Gravity.CENTER }
        page.addView(statusText.margins(this, top = 28))
        counterText = text("", 16f, C.MUTED).apply { gravity = Gravity.CENTER }
        page.addView(counterText.margins(this, top = 8))
        listSizeText = text("", 13f, C.MUTED).apply { gravity = Gravity.CENTER }
        page.addView(listSizeText.margins(this, top = 4))
        warningText = text("", 13f, C.DANGER).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(0x22FF6B6B)
            visibility = View.GONE
        }
        page.addView(warningText.margins(this, top = 24))
        return ScrollView(this).apply { addView(page); isFillViewport = true }
    }

    private fun refreshHome() {
        val on = Engine.running
        powerButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) 0x223DDC97 else C.SURFACE)
            setStroke(dp(4), if (on) C.ACCENT else C.SURFACE2)
        }
        powerIcon.imageTintList = ColorStateList.valueOf(if (on) C.ACCENT else C.MUTED)
        statusText.text = if (on) "Protegido" else "Desligado"
        statusText.setTextColor(if (on) C.ACCENT else C.TEXT)
        val today = Engine.log.blockedToday(System.currentTimeMillis(), ZoneId.systemDefault())
        counterText.text = if (on || today > 0) "${nf.format(today)} bloqueados hoje" else "Toque no escudo pra ligar"
        listSizeText.text = "${nf.format(Engine.blockedDomainCount)} domínios na lista de bloqueio"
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
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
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

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) SafeguardVpnService.start(this)
            else toast("Sem a autorização de VPN o Safeguard não consegue filtrar")
        }
    }

    // ---------- Registro ----------

    private fun buildLog(): View {
        val page = vbox(16)
        val header = hbox()
        header.addView(text("Registro", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        onlyBlocked = CheckBox(this).apply {
            text = "Só bloqueados"
            setTextColor(C.MUTED)
            buttonTintList = ColorStateList.valueOf(C.ACCENT)
            setOnCheckedChangeListener { _, _ -> refreshLog() }
        }
        header.addView(onlyBlocked)
        page.addView(header)
        page.addView(text("Toque num domínio pra liberar ou bloquear", 13f, C.MUTED).margins(this, top = 2, bottom = 8))
        val list = ListView(this).apply {
            adapter = logAdapter
            divider = android.graphics.drawable.ColorDrawable(0)
            dividerHeight = dp(8)
            setOnItemClickListener { _, _, pos, _ -> showDomainActions(logAdapter.items[pos].domain) }
        }
        page.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        return page
    }

    private fun refreshLog() {
        val all = Engine.log.recent()
        logAdapter.items = if (onlyBlocked.isChecked) all.filter { it.blocked } else all
        logAdapter.notifyDataSetChanged()
    }

    private inner class LogAdapter : BaseAdapter() {
        var items: List<LogEntry> = emptyList()
        private val timeFmt = DateFormat.getTimeInstance(DateFormat.MEDIUM)

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val e = items[position]
            val row = (convertView as? LinearLayout) ?: hbox().apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(C.SURFACE, 12)
                layoutParams = android.widget.AbsListView.LayoutParams(-1, -2)
                val dot = View(context).apply { tag = "dot" }
                addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) })
                val texts = vbox()
                texts.addView(text("", 15f).apply { tag = "domain"; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                texts.addView(text("", 12f, C.MUTED).apply { tag = "sub" })
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            }
            row.findViewWithTag<View>("dot").background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (e.blocked) C.DANGER else C.ACCENT)
            }
            row.findViewWithTag<TextView>("domain").text = e.domain
            row.findViewWithTag<TextView>("sub").text =
                (if (e.blocked) "Bloqueado" else "Permitido") + " · " + timeFmt.format(Date(e.timeMs))
            return row
        }
    }

    private fun showDomainActions(domain: String) {
        val rules = Engine.rules
        val options = mutableListOf("Sempre liberar", "Sempre bloquear")
        if (domain in rules.allowed || domain in rules.blocked) options.add("Remover minha regra")
        AlertDialog.Builder(this)
            .setTitle(domain)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Sempre liberar" -> rules.allow(domain)
                    "Sempre bloquear" -> rules.block(domain)
                    else -> rules.remove(domain)
                }
                Engine.rebuildMatcher(this)
                toast("Pronto, vale pras próximas consultas")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Listas ----------

    private fun buildLists(): View {
        val page = vbox(16)
        page.addView(text("Listas de bloqueio", 22f, bold = true))
        page.addView(text("Atualizam sozinhas uma vez por dia", 13f, C.MUTED).margins(this, top = 2, bottom = 12))
        listsBox = vbox()
        page.addView(listsBox)

        val urlInput = EditText(this).apply {
            hint = "Colar URL de uma lista"
            setHintTextColor(C.MUTED)
            setTextColor(C.TEXT)
            isSingleLine = true
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(C.SURFACE, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        page.addView(urlInput.margins(this, top = 12))
        val row = hbox()
        row.addView(pillButton("Adicionar", primary = false) {
            val url = urlInput.text.toString().trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                toast("A URL precisa começar com http:// ou https://")
            } else {
                Prefs.addList(this, url)
                urlInput.setText("")
                refreshLists()
                updateNow()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(pillButton("Atualizar agora") { updateNow() }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(row.margins(this, top = 10))
        updateStatus = text("", 13f, C.MUTED)
        page.addView(updateStatus.margins(this, top = 8))

        page.addView(text("Suas regras", 18f, bold = true).margins(this, top = 28))
        page.addView(text("Toque pra remover", 13f, C.MUTED).margins(this, top = 2, bottom = 8))
        rulesBox = vbox()
        page.addView(rulesBox)
        return ScrollView(this).apply { addView(page) }
    }

    private fun refreshLists() {
        listsBox.removeAllViews()
        val enabled = Prefs.enabledLists(this).toSet()
        for (url in Prefs.allLists(this)) {
            val item = hbox().apply {
                background = rounded(C.SURFACE, 12)
                setPadding(dp(14), dp(10), dp(8), dp(10))
            }
            val name = text(prettyName(url), 14f).apply { maxLines = 2 }
            item.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            val sw = Switch(this).apply {
                isChecked = url in enabled
                thumbTintList = ColorStateList.valueOf(if (isChecked) C.ACCENT else C.MUTED)
                setOnCheckedChangeListener { v, checked ->
                    (v as Switch).thumbTintList = ColorStateList.valueOf(if (checked) C.ACCENT else C.MUTED)
                    Prefs.setEnabled(this@MainActivity, url, checked)
                    Engine.rebuildMatcher(this@MainActivity)
                }
            }
            item.addView(sw)
            if (url !in Prefs.DEFAULT_LISTS) {
                item.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle("Remover esta lista?").setMessage(url)
                        .setPositiveButton("Remover") { _, _ ->
                            Prefs.removeList(this, url); refreshLists(); Engine.rebuildMatcher(this)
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

        rulesBox.removeAllViews()
        val rules = Engine.rules
        val all = rules.allowed.map { it to true } + rules.blocked.map { it to false }
        if (all.isEmpty()) rulesBox.addView(text("Nenhuma ainda. Use o Registro pra criar.", 14f, C.MUTED))
        for ((domain, allowed) in all) {
            val t = text("${if (allowed) "✓ Liberado" else "✕ Bloqueado"}   $domain", 14f,
                if (allowed) C.ACCENT else C.DANGER).apply {
                background = rounded(C.SURFACE, 12)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setOnClickListener {
                    rules.remove(domain); Engine.rebuildMatcher(this@MainActivity); refreshLists()
                }
            }
            rulesBox.addView(t.margins(this, bottom = 8))
        }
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
            main.post { refreshLists() }
        }.start()
    }

    private fun firstRunDownload() {
        if (lastUpdateMs == 0L) Thread { ListUpdater.updateAll(applicationContext); main.post { refreshAll() } }.start()
    }

    // ---------- Navegação ----------

    private fun buildTabBar(): View {
        val bar = hbox().apply {
            setBackgroundColor(C.SURFACE)
            setPadding(0, dp(6), 0, dp(6))
        }
        tabs = listOf("Início", "Registro", "Listas").mapIndexed { i, label ->
            text(label, 14f, C.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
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
        tabs.forEachIndexed { idx, t -> t.setTextColor(if (idx == i) C.ACCENT else C.MUTED) }
        refreshAll()
    }

    private fun refreshAll() {
        if (!::listsBox.isInitialized) return
        refreshHome()
        when (currentTab) {
            1 -> refreshLog()
            2 -> refreshLists()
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

    private fun toast(msg: String) = android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
}
