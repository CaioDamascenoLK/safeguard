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
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import safeguard.app.Prefs.wantRunning
import safeguard.core.Decision
import safeguard.core.LogEntry
import safeguard.core.UpstreamSelector
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * VPN local que só captura o tráfego de DNS: o celular acha que o DNS é 10.111.222.1,
 * e só esse endereço é roteado pra cá. Bloqueados recebem resposta vazia na hora;
 * o resto é perguntado ao DNS de verdade.
 */
class SafeguardVpnService : VpnService() {

    companion object {
        private const val TAG = "Safeguard"
        const val ACTION_START = "safeguard.action.START"
        const val ACTION_STOP = "safeguard.action.STOP"
        private const val CHANNEL = "safeguard_status"
        private const val NOTIF_ID = 1
        private const val TUN_ADDRESS = "10.111.222.2"
        private const val FAKE_DNS = "10.111.222.1"

        fun start(ctx: Context) {
            ctx.wantRunning = true
            val i = Intent(ctx, SafeguardVpnService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.wantRunning = false
            ctx.startService(Intent(ctx, SafeguardVpnService::class.java).setAction(ACTION_STOP))
        }
    }

    private var session: Session? = null
    private val selector = UpstreamSelector(Prefs.UPSTREAM_DNS)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // Reinício pelo sistema (intent nulo) só se o usuário ainda quer ligado.
        if (intent == null && !wantRunning) { stopSelf(); return START_NOT_STICKY }
        try {
            goForeground()
        } catch (e: Exception) {
            // Android 12+ pode recusar serviço em primeiro plano vindo de segundo plano.
            Log.w(TAG, "startForeground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (session == null && !setup()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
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
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)

        val fd = try { builder.establish() } catch (e: Exception) { Log.e(TAG, "establish", e); null }
            ?: return false
        session = try { Session(fd).also { it.start() } } catch (e: Exception) {
            Log.e(TAG, "session", e)
            try { fd.close() } catch (_: IOException) {}
            return false
        }
        Engine.setRunning(true)
        SafeguardTile.refresh(this)
        return true
    }

    /**
     * Uma "ligada" do bloqueio. A thread leitora é dona do tun: só ela fecha o descritor,
     * e acorda pelo pipe [wakeW] quando a sessão é encerrada (read() bloqueado não acorda sozinho).
     */
    private inner class Session(private val tun: ParcelFileDescriptor) {
        @Volatile var stopped = false
            private set
        private val wake = Os.pipe()
        private val output = FileOutputStream(tun.fileDescriptor)
        // Fila limitada: se o DNS de verdade estiver lento, as consultas mais antigas são descartadas.
        private val workers = ThreadPoolExecutor(
            4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64), ThreadPoolExecutor.DiscardOldestPolicy(),
        )
        private val reader = Thread({ readLoop() }, "safeguard-tun")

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
                            write(d.packet)
                            Engine.log.add(LogEntry(System.currentTimeMillis(), d.domain, true))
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

        private fun forward(d: Decision.Forward, createdMs: Long) {
            if (stopped || UpstreamSelector.isStale(createdMs, System.currentTimeMillis())) return
            val system = systemDnsServers()
            var server = selector.choose(System.currentTimeMillis(), system)
            var reply = ask(server, d.query.payload)
            if (reply == null) {
                selector.reportTimeout(server, System.currentTimeMillis())
                val alt = selector.alternative(server, system)
                if (alt != null && !stopped && !UpstreamSelector.isStale(createdMs, System.currentTimeMillis())) {
                    server = alt
                    reply = ask(server, d.query.payload)
                }
            }
            if (reply == null) return
            selector.reportSuccess(server)
            write(Engine.filter.wrapUpstreamReply(d.query, reply))
            if (d.domain.isNotEmpty()) Engine.log.add(LogEntry(System.currentTimeMillis(), d.domain, false))
        }

        /** Pergunta a [server]; devolve a resposta ou null se não veio em 2,5 s. */
        private fun ask(server: String, query: ByteArray): ByteArray? = try {
            DatagramSocket().use { s ->
                protect(s)
                s.soTimeout = 2500
                val addr = InetAddress.getByName(server)
                s.connect(addr, 53) // só aceita resposta desse servidor
                s.send(DatagramPacket(query, query.size))
                val rb = ByteArray(8192)
                val rp = DatagramPacket(rb, rb.size)
                while (true) {
                    s.receive(rp)
                    // Confere o ID da consulta pra não entregar resposta trocada.
                    if (rp.length >= 2 && rb[0] == query[0] && rb[1] == query[1]) break
                }
                rb.copyOf(rp.length)
            }
        } catch (e: Exception) {
            Log.d(TAG, "ask $server: ${e.message}")
            null
        }

        private fun write(packet: ByteArray) {
            if (stopped) return
            try { synchronized(output) { if (!stopped) output.write(packet) } } catch (_: IOException) {}
        }
    }

    /** Servidores DNS da rede de verdade (Wi-Fi ou dados), ignorando a própria VPN. */
    private fun systemDnsServers(): List<String> = try {
        val cm = getSystemService(ConnectivityManager::class.java)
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
        Engine.setRunning(false)
        SafeguardTile.refresh(this)
    }

    override fun onRevoke() {
        // Outro app de VPN assumiu ou o usuário desligou nas configurações.
        wantRunning = false
        shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Status do bloqueio", NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, SafeguardVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("Safeguard ativo")
            .setContentText("Bloqueando anúncios e rastreadores")
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Desligar", stopIntent).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }
}
