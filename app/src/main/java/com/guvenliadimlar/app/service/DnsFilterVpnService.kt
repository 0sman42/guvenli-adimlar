package com.guvenliadimlar.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.guvenliadimlar.app.R
import com.guvenliadimlar.app.data.PrefsManager
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DnsFilterVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var readerThread: Thread? = null
    private var executor: ExecutorService? = null

    @Volatile
    private var keepRunning = false

    private val writeLock = Any()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Güvenli Adımlar — Web & DNS Koruması")
            .setContentText("Zararlı içerik ve engellenen alan adları filtreleniyor.")
            .setSmallIcon(R.drawable.ic_shield_notify)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
        } catch (_: Exception) {}

        startVpnIfNeeded()
        return START_STICKY
    }

    private fun startVpnIfNeeded() {
        if (keepRunning && vpnInterface != null) return

        val builder = Builder()
            .setSession("Güvenli Adımlar DNS Koruması")
            .setMtu(1500)
            .addAddress(VPN_CLIENT_IP, 32)
            .addDnsServer(VPN_DNS_IP)
            .addRoute(VPN_DNS_IP, 32)

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {}

        val pfd = try {
            builder.establish()
        } catch (_: Exception) {
            null
        } ?: run {
            isRunning = false
            return
        }

        vpnInterface = pfd
        keepRunning = true
        isRunning = true
        executor = Executors.newFixedThreadPool(4)

        val prefs = PrefsManager(this)
        readerThread = Thread({
            val input = FileInputStream(pfd.fileDescriptor)
            val output = FileOutputStream(pfd.fileDescriptor)
            val buffer = ByteArray(2048)

            while (keepRunning) {
                val length = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    break
                }
                if (length <= 0) continue

                val parsed = DnsPacketParser.extractIpv4UdpDns(buffer, length) ?: continue
                val pool = executor ?: break
                if (pool.isShutdown) break
                pool.execute {
                    handleDnsQuery(parsed, output, prefs)
                }
            }
        }, "DnsFilterReader").apply {
            isDaemon = true
            start()
        }
    }

    private fun handleDnsQuery(
        pkt: Ipv4UdpDnsPacket,
        output: FileOutputStream,
        prefs: PrefsManager
    ) {
        val domain = DnsPacketParser.extractQueryDomain(pkt.dnsPayload)
        val policy = prefs.getPolicyConfig()
        val filterEnabled = policy.features.webFilterEnabled

        if (!domain.isNullOrBlank()) {
            if (!DnsPacketParser.isNoiseDomain(domain)) {
                recordDomain(domain, prefs)
            }
            if (filterEnabled) {
                val combinedBlocked = policy.blockedDomains.toSet() +
                    WebFilterCatalog.domainsForCategories(policy.blockedCategories)
                if (DnsPacketParser.matchesBlockedDomain(domain, combinedBlocked)) {
                    val nxPayload = DnsPacketParser.buildNxDomainResponse(pkt.dnsPayload)
                    if (nxPayload.isNotEmpty()) {
                        writeResponse(output, pkt, nxPayload)
                    }
                    return
                }
            }
        }

        val upstreamIp = if (filterEnabled && policy.safeSearchDns) UPSTREAM_FAMILY_DNS else UPSTREAM_STANDARD_DNS
        val responsePayload = forwardDns(pkt.dnsPayload, upstreamIp) ?: return
        writeResponse(output, pkt, responsePayload)
    }

    private fun forwardDns(query: ByteArray, upstreamIp: String): ByteArray? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            if (!protect(socket)) return null
            socket.soTimeout = 2500
            val address = InetAddress.getByName(upstreamIp)
            val outPacket = DatagramPacket(query, query.size, address, 53)
            socket.send(outPacket)
            val recvBuf = ByteArray(1500)
            val inPacket = DatagramPacket(recvBuf, recvBuf.size)
            socket.receive(inPacket)
            recvBuf.copyOf(inPacket.length)
        } catch (_: Exception) {
            null
        } finally {
            socket?.close()
        }
    }

    private fun writeResponse(output: FileOutputStream, req: Ipv4UdpDnsPacket, dnsResponse: ByteArray) {
        val wrapped = DnsPacketParser.wrapIpv4UdpPacket(
            srcIp = req.dstIp,
            dstIp = req.srcIp,
            srcPort = req.dstPort,
            dstPort = req.srcPort,
            udpPayload = dnsResponse
        )
        synchronized(writeLock) {
            try {
                output.write(wrapped)
                output.flush()
            } catch (_: Exception) {}
        }
    }

    private fun recordDomain(domain: String, prefs: PrefsManager) {
        val clean = domain.trim().lowercase()
        recentDomains.remove(clean)
        recentDomains.add(0, clean)
        while (recentDomains.size > 15) {
            recentDomains.removeAt(recentDomains.lastIndex)
        }
        prefs.recordRecentDomain(clean)
    }

    private fun stopVpn() {
        keepRunning = false
        isRunning = false
        try {
            vpnInterface?.close()
        } catch (_: Exception) {}
        vpnInterface = null
        executor?.shutdownNow()
        executor = null
        readerThread?.interrupt()
        readerThread = null
    }

    override fun onRevoke() {
        PrefsManager(this).dnsFilterDesired = false
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Güvenli Adımlar DNS Koruması",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_STOP = "com.guvenliadimlar.app.STOP_DNS_VPN"
        private const val CHANNEL_ID = "guvenli_dns_channel"
        private const val NOTIFICATION_ID = 2
        private const val VPN_CLIENT_IP = "10.111.111.1"
        private const val VPN_DNS_IP = "10.111.111.2"
        private const val UPSTREAM_FAMILY_DNS = "1.1.1.3"
        private const val UPSTREAM_STANDARD_DNS = "8.8.8.8"

        @Volatile
        var isRunning: Boolean = false

        val recentDomains = CopyOnWriteArrayList<String>()
    }
}
