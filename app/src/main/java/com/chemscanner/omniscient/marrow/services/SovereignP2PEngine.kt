package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import timber.log.Timber
import java.net.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import java.security.MessageDigest
import java.io.DataInputStream
import java.io.DataOutputStream
import com.chemscanner.omniscient.security.WireGuard
import java.util.concurrent.Semaphore

/**
 * VORTEX P2P ENGINE v5.4 - BROADCAST RECOVERY
 * MISSION: Guaranteed Peer Discovery via UDP Broadcast for Hotspot compatibility.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class SovereignP2PEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val shadowMesh: Lazy<ShadowMeshService>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    companion object {
        private const val VORTEX_UDP_PORT = 9991
        private const val VORTEX_TCP_PORT = 9992
        // FIXED: Folosim Broadcast universal pentru compatibilitate maximă cu Hotspot-uri
        private const val DISCOVERY_BROADCAST = "255.255.255.255" 
        private const val DISCOVERY_INTERVAL = 5000L 
        private const val MAX_UDP_BUFFER = 65507
        private const val MAX_PEERS = 128 
    }
    
    private val knownPeers = ConcurrentHashMap<String, PeerInfo>()
    private val messageHistory = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private var udpSocket: DatagramSocket? = null
    private var tcpServer: ServerSocket? = null
    @Volatile private var isEngineRunning = false
    private val clients = Semaphore(16)
    private val outbound = Semaphore(32)
    private val openClients = ConcurrentHashMap.newKeySet<Socket>()
    private var myBlindedId: String = ""
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    data class PeerInfo(val ip: String, var lastSeen: Long)

    @Synchronized fun startEngine() {
        if (isEngineRunning) return
        isEngineRunning = true
        acquireLocks()
        myBlindedId = generateBlindedId()
        startDiscoveryReceiver()
        startTcpServer()
        startDiscoveryLoop()
        globalKnowledge.logEvent("VORTEX", "Vortex Broadcast Engine Online", 5)
    }

    private fun acquireLocks() {
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("VORTEX_MLOCK").apply { setReferenceCounted(true); acquire() }
            wifiLock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "VORTEX_WLOCK")
            } else {
                @Suppress("DEPRECATION")
                wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "VORTEX_WLOCK")
            }.apply { acquire() }
        } catch (e: Exception) { Timber.e(e) }
    }

    private fun generateBlindedId(): String {
        val raw = shadowMesh.get().getMyNodeId() + (System.currentTimeMillis() / 3600000)
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(8).uppercase()
    }

    private fun startDiscoveryReceiver() {
        scope.launch {
            try {
                // FIXED: Bind pe 0.0.0.0 pentru a asculta pe toate interfețele (Hotspot + Wi-Fi)
                udpSocket = DatagramSocket(VORTEX_UDP_PORT, InetAddress.getByName("0.0.0.0")).apply {
                    broadcast = true
                    reuseAddress = true
                }
                val buffer = ByteArray(2048)
                while (isEngineRunning) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    udpSocket?.receive(packet)
                    val data = String(packet.data, 0, packet.length)
                    val senderIp = packet.address?.hostAddress ?: continue
                    
                    if (data.startsWith("V_HELLO:")) {
                        val peerId = data.substringAfter("V_HELLO:")
                        if (peerId.matches(Regex("[A-F0-9]{8}")) && peerId != myBlindedId) {
                            registerPeer(peerId, senderIp)
                        }
                    }
                }
            } catch (e: Exception) { if (isEngineRunning) Timber.e(e) }
        }
    }

    private fun startTcpServer() {
        scope.launch {
            try {
                tcpServer = ServerSocket(VORTEX_TCP_PORT)
                while (isEngineRunning) {
                    val socket = tcpServer?.accept() ?: break
                    if (clients.tryAcquire()) {
                        openClients.add(socket)
                        handleTcpClient(socket)
                    } else socket.close()
                }
            } catch (e: Exception) { if (isEngineRunning) Timber.e(e) }
        }
    }

    private fun handleTcpClient(socket: Socket) {
        scope.launch {
            try {
                socket.soTimeout = 5000
                val senderIp = socket.inetAddress?.hostAddress ?: return@launch
                socket.use { s ->
                    val input = DataInputStream(s.getInputStream())
                    val type = input.readUTF()
                    if (type != "IDENTITY_SYNC" && type != "MESH_MSG") return@use
                    val payloadBytes = WireGuard.readField(input, 1, WireGuard.MAX_FRAME)
                    val payload = String(payloadBytes, Charsets.UTF_8)
                    
                    when (type) {
                        "IDENTITY_SYNC" -> {
                            shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.LOCAL_MESH, senderIp)
                            // Discovery triggers identity exchange only once per peer; no recursive reply.
                        }
                        "MESH_MSG" -> {
                            shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.LOCAL_MESH, senderIp)
                        }
                    }
                }
            } catch (e: Exception) { }
            finally { openClients.remove(socket); runCatching { socket.close() }; clients.release() }
        }
    }

    @Synchronized fun registerPeer(nodeId: String, ip: String) {
        if (!isEngineRunning || !nodeId.matches(Regex("[A-Za-z0-9_]{1,64}"))) return
        val isNew = !knownPeers.containsKey(nodeId)
        if (isNew && knownPeers.size >= MAX_PEERS) return
        knownPeers[nodeId] = PeerInfo(ip, System.currentTimeMillis())
        if (isNew) {
            Timber.i("VORTEX: Peer $nodeId registered at $ip")
            globalKnowledge.logEvent("VORTEX", "New Peer Detected: $nodeId", 4)
            syncIdentityWithPeer(ip)
        }
    }

    private fun syncIdentityWithPeer(ip: String) {
        scope.launch {
            try {
                val identityPacket = shadowMesh.get().getIdentityPacket() ?: return@launch
                sendTcpData(ip, "IDENTITY_SYNC", identityPacket)
            } catch (e: Exception) { }
        }
    }

    private fun sendTcpData(ip: String, type: String, payload: String) {
        if (!isEngineRunning || payload.toByteArray(Charsets.UTF_8).size !in 1..WireGuard.MAX_FRAME || !outbound.tryAcquire()) return
        scope.launch {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(ip, VORTEX_TCP_PORT), 4000)
                    val output = DataOutputStream(s.getOutputStream())
                    output.writeUTF(type)
                    val bytes = payload.toByteArray(Charsets.UTF_8)
                    output.writeInt(bytes.size)
                    output.write(bytes)
                    output.flush()
                }
            } catch (e: Exception) { }
            finally { outbound.release() }
        }
    }

    private fun startDiscoveryLoop() {
        scope.launch {
            while (isEngineRunning) {
                broadcastLocalPresence()
                knownPeers.entries.removeIf { System.currentTimeMillis() - it.value.lastSeen > 300000 }
                delay(DISCOVERY_INTERVAL)
            }
        }
    }

    private fun broadcastLocalPresence() {
        scope.launch {
            try {
                val data = "V_HELLO:$myBlindedId".toByteArray()
                // FIXED: Trimitem pe adresa de Broadcast pentru a "trezi" telefoanele din jur
                val group = InetAddress.getByName(DISCOVERY_BROADCAST)
                val packet = DatagramPacket(data, data.size, group, VORTEX_UDP_PORT)
                udpSocket?.send(packet)
            } catch (e: Exception) { 
                // Fallback: Dacă adresa de broadcast e blocată, încercăm pe gateway-ul standard de hotspot
                try {
                    val fallback = InetAddress.getByName("192.168.43.255")
                    udpSocket?.send(DatagramPacket("V_HELLO:$myBlindedId".toByteArray(), 8 + myBlindedId.length, fallback, VORTEX_UDP_PORT))
                } catch (ex: Exception) {}
            }
        }
    }

    fun broadcastMessage(payload: String) {
        knownPeers.values.map { it.ip }.distinct().forEach { ip ->
            sendTcpData(ip, "MESH_MSG", payload)
        }
    }

    fun updatePeerActivity(nodeId: String, ip: String? = null) {
        if (ip != null) registerPeer(nodeId, ip)
        else knownPeers[nodeId]?.lastSeen = System.currentTimeMillis()
    }

    @Synchronized fun stopEngine() {
        isEngineRunning = false
        multicastLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }
        udpSocket?.close()
        tcpServer?.close()
        openClients.forEach { runCatching { it.close() } }
        knownPeers.clear()
        messageHistory.clear()
    }
}
