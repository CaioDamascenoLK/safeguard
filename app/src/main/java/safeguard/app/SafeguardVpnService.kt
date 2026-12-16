package safeguard.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import safeguard.app.Prefs.wantRunning
import safeguard.core.Decision
import safeguard.core.LogEntry
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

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

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var pool: ExecutorService? = null
    private val upstream: InetAddress by lazy { InetAddress.getByName(Prefs.UPSTREAM_DNS) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // Reinício pelo sistema (intent nulo) só se o usuário ainda quer ligado.
        if (intent == null && !wantRunning) { stopSelf(); return START_NOT_STICKY }
        goForeground()
        if (tun == null && !setup()) {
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
        tun = fd
        val workers = Executors.newFixedThreadPool(4)
        pool = workers
        val output = FileOutputStream(fd.fileDescriptor)
        reader = Thread({ readLoop(FileInputStream(fd.fileDescriptor), output, workers) }, "safeguard-tun").also { it.start() }
        Engine.setRunning(true)
        SafeguardTile.refresh(this)
        return true
    }

    private fun readLoop(input: FileInputStream, output: FileOutputStream, workers: ExecutorService) {
        val buf = ByteArray(32767)
        while (!Thread.currentThread().isInterrupted) {
            val n = try { input.read(buf) } catch (_: IOException) { break }
            if (n < 0) break
            if (n == 0) continue
            when (val d = Engine.filter.handle(buf, n)) {
                is Decision.Reply -> {
                    write(output, d.packet)
                    Engine.log.add(LogEntry(System.currentTimeMillis(), d.domain, true))
                }
                is Decision.Forward -> try {
                    workers.execute { forward(d, output) }
                } catch (_: Exception) { break } // pool já desligado
                Decision.Ignore -> {}
            }
        }
    }

    private fun forward(d: Decision.Forward, output: FileOutputStream) {
        try {
            DatagramSocket().use { s ->
                protect(s)
                s.soTimeout = 5000
                val q = d.query.payload
                s.send(DatagramPacket(q, q.size, upstream, 53))
                val rb = ByteArray(4096)
                val rp = DatagramPacket(rb, rb.size)
                s.receive(rp)
                write(output, Engine.filter.wrapUpstreamReply(d.query, rb.copyOf(rp.length)))
            }
            if (d.domain.isNotEmpty()) Engine.log.add(LogEntry(System.currentTimeMillis(), d.domain, false))
        } catch (e: Exception) {
            Log.d(TAG, "forward ${d.domain}: ${e.message}")
        }
    }

    private fun write(output: FileOutputStream, packet: ByteArray) {
        try { synchronized(output) { output.write(packet) } } catch (_: IOException) {}
    }

    private fun shutdown() {
        reader?.interrupt()
        reader = null
        pool?.shutdownNow()
        pool = null
        try { tun?.close() } catch (_: IOException) {}
        tun = null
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
