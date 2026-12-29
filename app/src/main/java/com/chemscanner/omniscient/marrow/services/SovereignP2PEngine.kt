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
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.security.PrivateLanAddress
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong
import android.os.SystemClock
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * VORTEX P2P ENGINE v5.4 - BROADCAST RECOVERY
 * MISSION: Guaranteed Peer Discovery via UDP Broadcast for Hotspot compatibility.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class SovereignP2PEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val shadowMesh: Lazy<ShadowMeshService>,
    private val privateChat: Lazy<PrivateChatController>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    companion object {
        private const val VORTEX_UDP_PORT = 9991
        private const val VORTEX_TCP_PORT = 9992
        // FIXED: Folosim Broadcast universal pentru compatibilitate maximă cu Hotspot-uri
        private const val DISCOVERY_BROADCAST = "255.255.255.255" 
        private const val DISCOVERY_INTERVAL = 5000L 
        private const val MAX_UDP_BUFFER = 65507 
    }
    
    private val knownPeers = ConcurrentHashMap<String, PeerInfo>()
    private val messageHistory = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    @Volatile private var udpSocket: DatagramSocket? = null
    @Volatile private var tcpServer: ServerSocket? = null
    @Volatile private var isEngineRunning = false
    private val connectionSlots = Semaphore(16)
    private val sendSlots = Semaphore(8)
    private val batchSlots = Semaphore(2)
    private val generation = AtomicLong(0)
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile private var myBlindedId: String = ""
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    data class PeerInfo(val ip: String, var lastSeen: Long)

    fun engineRunning(): Boolean = isEngineRunning

    fun peerCount(): Int = knownPeers.values.map { it.ip }.distinct().size

    @Synchronized fun startEngine() {
        if (isEngineRunning) return
        isEngineRunning = true
        val epoch = generation.incrementAndGet()
        acquireLocks()
        myBlindedId = generateBlindedId()
        startDiscoveryReceiver(epoch)
        startTcpServer(epoch)
        startDiscoveryLoop(epoch)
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

    private fun running(epoch: Long) = isEngineRunning && generation.get() == epoch

    private fun startDiscoveryReceiver(epoch: Long) {
        scope.launch {
            try {
                // FIXED: Bind pe 0.0.0.0 pentru a asculta pe toate interfețele (Hotspot + Wi-Fi)
                val local = DatagramSocket(null).apply {
                    broadcast = true
                    reuseAddress = true
                    bind(InetSocketAddress("0.0.0.0", VORTEX_UDP_PORT))
                }
                synchronized(this@SovereignP2PEngine) {
                    if (!running(epoch)) { local.close(); return@launch }
                    udpSocket = local
                }
                val buffer = ByteArray(2048)
                while (running(epoch)) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    local.receive(packet)
                    if (!running(epoch)) break
                    val data = String(packet.data, 0, packet.length)
                    val senderIp = packet.address?.hostAddress ?: continue
                    
                    if (data.startsWith("V_HELLO:")) {
                        val peerId = data.substringAfter("V_HELLO:")
                        if (peerId.matches(Regex("[A-F0-9]{8}")) && peerId != myBlindedId) {
                            registerPeer(peerId, senderIp)
                        }
                    }
                }
            } catch (e: Exception) { synchronized(this@SovereignP2PEngine) { if (running(epoch)) { Timber.e(e); stopEngine() } } }
        }
    }

    private fun startTcpServer(epoch: Long) {
        scope.launch {
            try {
                val local = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(VORTEX_TCP_PORT))
                }
                synchronized(this@SovereignP2PEngine) {
                    if (!running(epoch)) { local.close(); return@launch }
                    tcpServer = local
                }
                while (running(epoch)) {
                    val socket = local.accept()
                    handleTcpClient(socket, epoch)
                }
            } catch (e: Exception) { synchronized(this@SovereignP2PEngine) { if (running(epoch)) { Timber.e(e); stopEngine() } } }
        }
    }

    private fun handleTcpClient(socket: Socket, epoch: Long) {
        if (!connectionSlots.tryAcquire()) { socket.close(); return }
        synchronized(this) {
            if (!running(epoch)) { socket.close(); connectionSlots.release(); return }
            activeSockets.add(socket)
        }
        scope.launch {
            try {
                socket.soTimeout = 5000
                val senderIp = socket.inetAddress?.hostAddress ?: return@launch
                socket.use { s ->
                    val input = DataInputStream(s.getInputStream())
                    val type = input.readUTF()
                    if (type == "PRIVATE_SESSION_V1") {
                        if (running(epoch) && PrivateLanAddress.allowed(s.inetAddress))
                            privateChat.get().acceptIncoming(s, input)
                        return@use
                    }
                    if (type !in setOf("IDENTITY_SYNC", "MESH_MSG")) return@use
                    val payloadBytes = WireGuard.readField(input, 1, WireGuard.MAX_FRAME)
                    if (!running(epoch)) return@use
                    val payload = String(payloadBytes, Charsets.UTF_8)
                    
                    when (type) {
                        "IDENTITY_SYNC" -> {
                            shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.LOCAL_MESH, senderIp)
                        }
                        "MESH_MSG" -> {
                            shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.LOCAL_MESH, senderIp)
                        }
                    }
                }
            } catch (e: Exception) { Timber.w("VORTEX: rejected inbound frame") }
            finally { activeSockets.remove(socket); runCatching { socket.close() }; connectionSlots.release() }
        }
    }

    @Synchronized fun registerPeer(nodeId: String, ip: String) {
        if (!isEngineRunning || nodeId.length !in 8..66 || (!knownPeers.containsKey(nodeId) && knownPeers.size >= 128)) return
        val isNew = !knownPeers.containsKey(nodeId)
        knownPeers[nodeId] = PeerInfo(ip, SystemClock.elapsedRealtime())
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
        val epoch = generation.get()
        if (!running(epoch) || !sendSlots.tryAcquire()) return
        scope.launch {
            try { sendFrame(ip, type, payload, epoch) }
            finally { sendSlots.release() }
        }
    }

    private fun sendFrame(ip: String, type: String, payload: String, epoch: Long): Boolean {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        if (!running(epoch) || bytes.size !in 1..WireGuard.MAX_FRAME) return false
        val socket = Socket()
        synchronized(this) {
            if (!running(epoch)) { socket.close(); return false }
            activeSockets.add(socket)
        }
        return try {
            socket.use { s ->
                s.connect(InetSocketAddress(ip, VORTEX_TCP_PORT), 4000)
                val output = DataOutputStream(s.getOutputStream())
                output.writeUTF(type)
                output.writeInt(bytes.size)
                output.write(bytes)
                output.flush()
            }
            true // Local socket write, NOT a receiver acknowledgement.
        } catch (_: Exception) { Timber.w("VORTEX: send failed"); false }
        finally { activeSockets.remove(socket); runCatching { socket.close() } }
    }

    /** New explicit LAN-only duplex route; never broadcast or fall back to group encryption. */
    suspend fun privateConnect(ip: String, socket: Socket,
                               exchange: (Socket, DataInputStream, DataOutputStream) -> Unit) = withContext(Dispatchers.IO) {
        val address = PrivateLanAddress.parse(ip)
        val epoch = generation.get()
        synchronized(this@SovereignP2PEngine) {
            check(running(epoch) && !socket.isClosed)
            activeSockets.add(socket)
        }
        try {
            socket.use { s ->
                s.connect(InetSocketAddress(address, VORTEX_TCP_PORT), 4000)
                check(running(epoch))
                s.soTimeout = 15000
                val output = DataOutputStream(s.getOutputStream())
                output.writeUTF("PRIVATE_SESSION_V1")
                output.flush()
                exchange(s, DataInputStream(s.getInputStream()), output)
            }
        } finally { activeSockets.remove(socket); runCatching { socket.close() } }
        Unit
    }

    // Backpressure for attachments; evaluate socket writes before next fragment.
    suspend fun broadcastMessageAwait(payload: String): Int = withContext(Dispatchers.IO) {
        val epoch = generation.get()
        if (!running(epoch) || !batchSlots.tryAcquire()) return@withContext 0
        try {
            knownPeers.values.map { it.ip }.distinct().count { ip ->
                currentCoroutineContext().ensureActive()
                sendFrame(ip, "MESH_MSG", payload, epoch)
            }
        } finally { batchSlots.release() }
    }

    private fun startDiscoveryLoop(epoch: Long) {
        scope.launch {
            while (running(epoch)) {
                broadcastLocalPresence(epoch)
                knownPeers.entries.removeIf { SystemClock.elapsedRealtime() - it.value.lastSeen > 300000 }
                delay(DISCOVERY_INTERVAL)
            }
        }
    }

    private fun broadcastLocalPresence(epoch: Long) {
        scope.launch {
            if (!running(epoch)) return@launch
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
        knownPeers.values.distinctBy { it.ip }.forEach { peer ->
            sendTcpData(peer.ip, "MESH_MSG", payload)
        }
    }

    fun updatePeerActivity(nodeId: String, ip: String? = null) {
        if (ip != null) {
            knownPeers.entries.filter { it.value.ip == ip }.forEach { it.value.lastSeen = SystemClock.elapsedRealtime() }
        } else knownPeers[nodeId]?.lastSeen = SystemClock.elapsedRealtime()
    }

    @Synchronized fun stopEngine() {
        isEngineRunning = false
        generation.incrementAndGet()
        activeSockets.forEach { runCatching { it.close() } }
        multicastLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }
        udpSocket?.close()
        tcpServer?.close()
        udpSocket = null
        tcpServer = null
        knownPeers.clear()
        messageHistory.clear()
    }
}

