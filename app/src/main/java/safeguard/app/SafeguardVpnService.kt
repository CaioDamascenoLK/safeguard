package safeguard.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import safeguard.app.Prefs.dnsProviderId
import safeguard.app.Prefs.wantRunning
import safeguard.core.Decision
import safeguard.core.Dns
import safeguard.core.LogEntry
import safeguard.core.UdpPacket
import safeguard.core.UpstreamSelector
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * VPN local que só captura o tráfego de DNS: o celular acha que o DNS é 10.111.222.1,
 * e só esse endereço é roteado pra cá. Bloqueados recebem resposta vazia na hora;
 * o resto é perguntado ao DNS escolhido (criptografado por HTTPS, ou o da rede).
 */
class SafeguardVpnService : VpnService() {

    companion object {
        private const val TAG = "Safeguard"
        const val ACTION_START = "safeguard.action.START"
        const val ACTION_STOP = "safeguard.action.STOP"
        const val ACTION_TOGGLE = "safeguard.action.TOGGLE"
        const val ACTION_RESTART = "safeguard.action.RESTART"
        const val ACTION_REFRESH = "safeguard.action.REFRESH"
        const val ACTION_PAUSE = "safeguard.action.PAUSE"
        const val ACTION_RESUME = "safeguard.action.RESUME"
        private const val CHANNEL = "safeguard_status"
        private const val NOTIF_ID = 1
        private const val TUN_ADDRESS = "10.111.222.2"
        private const val FAKE_DNS = "10.111.222.1"
        /** Último recurso se não der pra saber o DNS da rede. */
        private const val LAST_RESORT_DNS = "1.1.1.1"
        /** MTU 1500 menos cabeçalhos IPv4 (20) e UDP (8). */
        private const val MAX_DNS_REPLY = 1472

        fun start(ctx: Context) {
            ctx.wantRunning = true
            val i = Intent(ctx, SafeguardVpnService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.wantRunning = false
            ctx.startService(Intent(ctx, SafeguardVpnService::class.java).setAction(ACTION_STOP))
        }
    }

    private var session: Session? = null
    private val main = Handler(Looper.getMainLooper())
    private val periodic = object : Runnable {
        override fun run() {
            Engine.saveStats()
            Engine.notifyChanged() // contador do widget e do bloco rápido
            if (session != null) main.postDelayed(this, 30_000)
        }
    }
    private val pauseEnded = Runnable { if (session != null) showNotification() ; Engine.notifyChanged() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { wantRunning = false; return stopAll() }
            ACTION_TOGGLE -> {
                // Veio do widget via startForegroundService: precisa entrar em primeiro plano mesmo pra desligar.
                if (!tryForeground()) return START_NOT_STICKY
                if (session != null) { wantRunning = false; return stopAll() }
                wantRunning = true
            }
            ACTION_REFRESH, ACTION_PAUSE, ACTION_RESUME, ACTION_RESTART -> {
                if (session == null) { stopSelf(); return START_NOT_STICKY } // nada ligado: não fica vivo à toa
                when (intent.action) {
                    ACTION_PAUSE -> Engine.pause(this, 5) // o Engine pede o REFRESH da notificação
                    ACTION_RESUME -> Engine.resume(this)
                    ACTION_REFRESH -> showNotification()
                    ACTION_RESTART -> {
                        session?.stop()
                        session = null
                        if (!setup()) { wantRunning = false; return stopAll() }
                    }
                }
                return START_STICKY
            }
            null -> if (!wantRunning) { stopSelf(); return START_NOT_STICKY } // reinício pelo sistema
        }
        if (!tryForeground()) return START_NOT_STICKY
        if (session == null && !setup()) return stopAll()
        return START_STICKY
    }

    private fun tryForeground(): Boolean = try {
        showNotification()
        true
    } catch (e: Exception) {
        // Android 12+ pode recusar serviço em primeiro plano vindo de segundo plano.
        Log.w(TAG, "startForeground", e)
        stopSelf()
        false
    }

    private fun stopAll(): Int {
        shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
    }

    private fun setup(): Boolean {
        val builder = Builder()
            .setSession("Safeguard")
            .addAddress(TUN_ADDRESS, 32)
            .addDnsServer(FAKE_DNS)
            .addRoute(FAKE_DNS, 32)
            .setMtu(1500)
            .setBlocking(true)
            .setConfigureIntent(openAppIntent())
        try { builder.addDisallowedApplication(packageName) } catch (_: Exception) {}
        for (pkg in Prefs.excludedApps(this)) {
            try { builder.addDisallowedApplication(pkg) } catch (_: Exception) { /* app desinstalado */ }
        }
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)

        val fd = try { builder.establish() } catch (e: Exception) { Log.e(TAG, "establish", e); null }
            ?: return false
        session = try { Session(fd, DnsProviders.byId(dnsProviderId)).also { it.start() } } catch (e: Exception) {
            Log.e(TAG, "session", e)
            try { fd.close() } catch (_: IOException) {}
            return false
        }
        Engine.setRunning(true)
        main.removeCallbacks(periodic)
        main.postDelayed(periodic, 30_000)
        return true
    }

    /**
     * Uma "ligada" do bloqueio. A thread leitora é dona do tun: só ela fecha o descritor,
     * e acorda pelo pipe quando a sessão é encerrada (read() bloqueado não acorda sozinho).
     */
    private inner class Session(private val tun: ParcelFileDescriptor, private val provider: DnsProvider) {
        @Volatile var stopped = false
            private set
        private val wake = Os.pipe()
        private val output = FileOutputStream(tun.fileDescriptor)
        // Fila limitada: se o DNS de verdade estiver lento, as consultas mais antigas são descartadas.
        private val workers = ThreadPoolExecutor(
            4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64), ThreadPoolExecutor.DiscardOldestPolicy(),
        )
        private val reader = Thread({ readLoop() }, "safeguard-tun")
        private val selector = UpstreamSelector(provider.id)
        private val cm = getSystemService(ConnectivityManager::class.java)

        fun start() = reader.start()

        fun stop() {
            if (stopped) return
            stopped = true
            workers.shutdownNow()
            try { Os.write(wake[1], byteArrayOf(1), 0, 1) } catch (_: Exception) {}
        }

        private fun readLoop() {
            val buf = ByteArray(32767)
            val input = FileInputStream(tun.fileDescriptor)
            try {
                while (!stopped) {
                    val fds = arrayOf(
                        StructPollfd().apply { fd = tun.fileDescriptor; events = OsConstants.POLLIN.toShort() },
                        StructPollfd().apply { fd = wake[0]; events = OsConstants.POLLIN.toShort() },
                    )
                    try {
                        Os.poll(fds, -1)
                    } catch (e: ErrnoException) {
                        if (e.errno == OsConstants.EINTR) continue else break
                    }
                    if (stopped || fds[1].revents.toInt() != 0) break
                    if (fds[0].revents.toInt() and OsConstants.POLLIN == 0) {
                        if (fds[0].revents.toInt() != 0) break // erro ou tun fechado
                        continue
                    }
                    val n = try { input.read(buf) } catch (_: IOException) { break }
                    if (n < 0) break
                    if (n == 0 || stopped) continue
                    when (val d = Engine.filter.handle(buf, n)) {
                        is Decision.Reply -> {
                            val uid = ownerUid(d.query) // antes de responder, enquanto o socket do app existe
                            write(d.packet)
                            Engine.record(LogEntry(System.currentTimeMillis(), d.domain, true, uid))
                        }
                        is Decision.Forward -> {
                            val created = System.currentTimeMillis()
                            try { workers.execute { forward(d, created) } } catch (_: Exception) {}
                        }
                        Decision.Ignore -> {}
                    }
                }
            } finally {
                stopped = true
                workers.shutdownNow()
                try { tun.close() } catch (_: IOException) {}
                try { Os.close(wake[0]) } catch (_: Exception) {}
                try { Os.close(wake[1]) } catch (_: Exception) {}
            }
        }

        /** Qual app fez a consulta (Android 10+). -1 se não der pra saber. */
        private fun ownerUid(q: UdpPacket): Int {
            if (Build.VERSION.SDK_INT < 29) return -1
            return try {
                cm.getConnectionOwnerUid(
                    OsConstants.IPPROTO_UDP,
                    InetSocketAddress(InetAddress.getByAddress(q.srcIp), q.srcPort),
                    InetSocketAddress(InetAddress.getByAddress(q.dstIp), q.dstPort),
                )
            } catch (_: Exception) { -1 }
        }

        private fun forward(d: Decision.Forward, createdMs: Long) {
            if (stopped || UpstreamSelector.isStale(createdMs, System.currentTimeMillis())) return
            val uid = ownerUid(d.query)
            val fallbacks = if (provider.id == DnsProviders.NETWORK) emptyList() else listOf(DnsProviders.NETWORK)
            var target = selector.choose(System.currentTimeMillis(), fallbacks)
            var reply = ask(target, d.query.payload)
            if (reply == null) {
                selector.reportTimeout(target, System.currentTimeMillis())
                val alt = selector.alternative(target, fallbacks)
                if (alt != null && !stopped) {
                    target = alt
                    reply = ask(target, d.query.payload)
                }
            }
            if (reply == null) return
            selector.reportSuccess(target)
            write(Engine.filter.wrapUpstreamReply(d.query, Dns.fitReply(reply, d.query.payload, MAX_DNS_REPLY)))
            if (d.domain.isNotEmpty()) Engine.record(LogEntry(System.currentTimeMillis(), d.domain, false, uid))
        }

        private fun ask(target: String, query: ByteArray): ByteArray? {
            if (target == DnsProviders.NETWORK) {
                val servers = systemDnsServers().ifEmpty { listOf(LAST_RESORT_DNS) }
                return askUdp(servers.first(), query) ?: servers.getOrNull(1)?.let { askUdp(it, query) }
            }
            val url = DnsProviders.byId(target).dohUrl ?: return null
            return askDoh(url, query)
        }

        /** DNS sobre HTTPS (RFC 8484): ninguém no caminho vê quais sites você acessa. */
        private fun askDoh(url: String, query: ByteArray): ByteArray? = try {
            val c = URL(url).openConnection() as HttpURLConnection
            // Prazo curto: se o DoH falhar ainda sobra tempo pra tentar o DNS da rede.
            c.connectTimeout = 1500
            c.readTimeout = 1500
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/dns-message")
            c.setRequestProperty("Accept", "application/dns-message")
            c.setFixedLengthStreamingMode(query.size)
            c.outputStream.use { it.write(query) }
            // Sem disconnect(): lendo e fechando o corpo, a conexão TLS volta pro pool e é reaproveitada.
            if (c.responseCode != 200) {
                try { c.errorStream?.use { it.readBytes() } } catch (_: Exception) {}
                null
            } else {
                c.inputStream.use { it.readBytes() }.takeIf { validReply(it, query) }
            }
        } catch (e: Exception) {
            Log.d(TAG, "doh: ${e.message}")
            null
        }

        /** Pergunta via UDP a [server]; devolve a resposta ou null se não veio em 2,5 s. */
        private fun askUdp(server: String, query: ByteArray): ByteArray? = try {
            DatagramSocket().use { s ->
                protect(s)
                s.soTimeout = 2500
                s.connect(InetAddress.getByName(server), 53) // só aceita resposta desse servidor
                s.send(DatagramPacket(query, query.size))
                val rb = ByteArray(8192)
                val rp = DatagramPacket(rb, rb.size)
                while (true) {
                    s.receive(rp)
                    if (validReply(rb.copyOf(rp.length), query)) break
                }
                rb.copyOf(rp.length)
            }
        } catch (e: Exception) {
            Log.d(TAG, "udp $server: ${e.message}")
            null
        }

        /** Confere o ID da consulta pra não entregar resposta trocada. */
        private fun validReply(r: ByteArray, q: ByteArray) = r.size >= 12 && r[0] == q[0] && r[1] == q[1]

        private fun write(packet: ByteArray) {
            if (stopped) return
            try { synchronized(output) { if (!stopped) output.write(packet) } } catch (_: IOException) {}
        }
    }

    /** Servidores DNS da rede de verdade (Wi-Fi ou dados), ignorando a própria VPN. */
    private fun systemDnsServers(): List<String> = try {
        val cm = getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm.allNetworks.asSequence()
            .filter { n ->
                val caps = cm.getNetworkCapabilities(n)
                caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            .flatMap { n -> cm.getLinkProperties(n)?.dnsServers.orEmpty().asSequence() }
            .mapNotNull { it.hostAddress }
            .distinct()
            .toList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun shutdown() {
        session?.stop()
        session = null
        main.removeCallbacks(periodic)
        main.removeCallbacks(pauseEnded)
        Engine.saveStats()
        Engine.setRunning(false)
    }

    override fun onRevoke() {
        // Outro app de VPN assumiu ou o usuário desligou nas configurações.
        wantRunning = false
        stopAll()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun serviceIntent(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, SafeguardVpnService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun showNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Status do bloqueio", NotificationManager.IMPORTANCE_LOW)
        )
        val paused = System.currentTimeMillis() < Engine.pausedUntilMs
        val noIcon: android.graphics.drawable.Icon? = null
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (paused) {
            val until = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(Engine.pausedUntilMs))
            b.setContentTitle("Safeguard pausado")
                .setContentText("Volta a bloquear às $until")
                .addAction(Notification.Action.Builder(noIcon, "Retomar agora", serviceIntent(ACTION_RESUME, 3)).build())
            main.removeCallbacks(pauseEnded)
            main.postDelayed(pauseEnded, Engine.pausedUntilMs - System.currentTimeMillis() + 500)
        } else {
            b.setContentTitle("Safeguard ativo")
                .setContentText("Bloqueando anúncios e rastreadores")
                .addAction(Notification.Action.Builder(noIcon, "Pausar 5 min", serviceIntent(ACTION_PAUSE, 2)).build())
        }
        b.addAction(Notification.Action.Builder(noIcon, "Desligar", serviceIntent(ACTION_STOP, 1)).build())
        val notif = b.build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }
}
