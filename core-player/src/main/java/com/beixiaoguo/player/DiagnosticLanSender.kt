package com.beixiaoguo.player

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class DiagnosticPeer(
    val serviceName: String,
    val label: String,
    val host: String,
    val port: Int,
)

class DiagnosticLanDiscovery(context: Context) {
    companion object {
        const val SERVICE_TYPE = "_kaixinguo-diagnostic._tcp."
    }

    private val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val handler = Handler(Looper.getMainLooper())
    private val peers = ConcurrentHashMap<String, DiagnosticPeer>()
    @Volatile private var listener: NsdManager.DiscoveryListener? = null
    @Volatile private var onChanged: ((List<DiagnosticPeer>) -> Unit)? = null

    fun start(changed: (List<DiagnosticPeer>) -> Unit) {
        stop()
        peers.clear()
        onChanged = changed
        val current = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { stop() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { stop() }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                peers.remove(serviceInfo.serviceName)
                publish()
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            val label = runCatching {
                                info.attributes["label"]?.toString(Charsets.UTF_8)
                            }.getOrNull().orEmpty().ifBlank { info.serviceName }
                            peers[info.serviceName] = DiagnosticPeer(info.serviceName, label, host, info.port)
                            publish()
                        }
                    })
                }
            }
        }
        listener = current
        runCatching { manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, current) }
    }

    fun stop() {
        listener?.let { runCatching { manager.stopServiceDiscovery(it) } }
        listener = null
    }

    private fun publish() {
        val snapshot = peers.values.sortedBy { it.label }
        handler.post { onChanged?.invoke(snapshot) }
    }
}

object DiagnosticLanSender {
    suspend fun send(
        peer: DiagnosticPeer,
        sourceName: String,
        sourceVersion: String,
        report: String,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val bounded = PlaybackDiagnostics.enforceUtf8ByteLimit(report, 180 * 1024)
        val payload = JSONObject()
            .put("protocol", 1)
            .put("type", "diagnostic")
            .put("reportId", "diag-" + UUID.randomUUID().toString().take(12))
            .put("sourceName", sourceName.take(60))
            .put("sourceVersion", sourceVersion.take(40))
            .put("report", bounded)
            .toString() + "\n"
        Socket().use { socket ->
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(peer.host, peer.port), 3_000)
            socket.soTimeout = 5_000
            socket.getOutputStream().write(payload.toByteArray(Charsets.UTF_8))
            socket.getOutputStream().flush()
            val input = BufferedInputStream(socket.getInputStream())
            val response = ByteArrayOutputStream()
            while (response.size() < 8_192) {
                val char = input.read()
                if (char < 0 || char == '\n'.code) break
                response.write(char)
            }
            val text = response.toByteArray().toString(Charsets.UTF_8).trim()
            if (text.isBlank()) return@withContext false to "接收端没有返回确认"
            val ack = JSONObject(text)
            ack.optBoolean("accepted", false) to ack.optString("message", "已发送")
        }
    }
}
