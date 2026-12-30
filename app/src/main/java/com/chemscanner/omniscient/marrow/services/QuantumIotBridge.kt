package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.util.Base64
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.asStateFlow
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * QUANTUM IOT BRIDGE v8.6 - STABLE STEALTH & SOVEREIGN HYBRID
 * MISSION: Absolute Anonymity + High Availability via Window Overlap.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class QuantumIotBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val shadowMesh: Lazy<ShadowMeshService>,
    private val lifiService: Lazy<LiFiService>,
    private val p2pEngine: Lazy<SovereignP2PEngine>,
    private val starlinkService: Lazy<StarlinkService>
) {
    companion object {
        const val BASE_STEALTH_PREFIX = "q_mesh/v8"
        
        const val VPN_RELAY_REQ = "vpn/req"
        const val VPN_RELAY_RES = "vpn/res"
        const val AI_RELAY_REQUEST = "akasha/ai_req"
        const val AI_RELAY_RESPONSE = "akasha/ai_res"
        
        const val TOPIC_GENERAL = "phantom/delta"
        const val TOPIC_MEDIA = "phantom/omega_files"
        const val TOPIC_VOICE = "phantom/ultra_voice"
        const val TOPIC_SIGNALING = "phantom/signal"
        
        const val TOPIC_QUANTUM = "quantum/pulse"
        const val LICENSE_REVOCATION = "license/revocation"

        /**
         * Generates a "Moving Target" topic ID based on Sovereign Time.
         */
        fun getStealthTopic(subType: String, secret: String, baseTime: Long, windowOffset: Long = 0): String {
            val window = (baseTime / 300000) + windowOffset
            val raw = "XILON_SALT_${secret}_${subType}_$window"
            val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            return "$BASE_STEALTH_PREFIX/${Base64.encodeToString(hash, Base64.NO_WRAP or Base64.URL_SAFE).take(12)}"
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var gridEnabled = false
    private val _gridActive = kotlinx.coroutines.flow.MutableStateFlow(false)
    val gridActive = _gridActive.asStateFlow()
    private var mqttClient: MqttClient? = null

    fun toggleGrid() {
        gridEnabled = !gridEnabled
        if (gridEnabled) setupMqtt("ssl://broker.emqx.io:8883") else scope.launch {
            runCatching { mqttClient?.disconnect() }; runCatching { mqttClient?.close() }; mqttClient = null; subscribedTopics.clear(); _gridActive.value = false
        }
    }
    fun disableGrid(){
        if(gridEnabled)toggleGrid()
    }
    private val clientId by lazy { "N_${UUID.randomUUID().toString().take(6)}" }

    private var vpnResponseCallback: ((ByteArray) -> Unit)? = null
    private val vpnResponseBuffer = ConcurrentHashMap<String, MutableMap<Int, ByteArray>>()
    private val vpnRequestBuffer = ConcurrentHashMap<String, MutableMap<Int, ByteArray>>()
    private val subscribedTopics = ConcurrentHashMap.newKeySet<String>()

    init {
        scope.launch {
            delay(2000)
            if (gridEnabled) setupMqtt("ssl://broker.emqx.io:8883")
        }
        startTopicRotationLoop()
        startNodeWatchdog()
        monitorAndPublish()
        // No automatic broker reconnect on satellite detection. NTN route has separate explicit consent.
        observeGroupChanges()
        observeTimeSync()
    }

    private fun startTopicRotationLoop() {
        scope.launch {
            // STAGGERED START: Prevent 1M nodes from hitting the broker at the same time
            delay(getRotationJitter())
            while (isActive) {
                if (isConnected()) resubscribeAll()
                // Refresh every 2.5 minutes to ensure overlaps are always fresh
                delay(150000) 
            }
        }
    }

    private fun observeSatelliteStatus() {
        scope.launch {
            starlinkService.get().isSatelliteActive.collect { isActive ->
                if (isActive && gridEnabled) setupMqtt("ssl://broker.emqx.io:8883")
            }
        }
    }

    private fun observeGroupChanges() {
        scope.launch {
            globalKnowledge.sovereignGroups.collect { _ ->
                if (isConnected()) resubscribeAll()
            }
        }
    }

    private fun observeTimeSync() {
        scope.launch {
            globalKnowledge.atomicOffset.collect { _ ->
                if (isConnected()) resubscribeAll()
            }
        }
    }

    fun isConnected(): Boolean = gridEnabled && mqttClient?.isConnected == true
    fun setVpnCallback(callback: (ByteArray) -> Unit) { vpnResponseCallback = callback }

    private fun setupMqtt(url: String) {
        scope.launch {
            if (!gridEnabled) return@launch
            try {
                mqttClient?.let { if (it.isConnected) it.disconnect() }
                mqttClient = MqttClient(url, clientId, MemoryPersistence())
                val options = MqttConnectOptions().apply {
                    isCleanSession = true 
                    connectionTimeout = 30
                    keepAliveInterval = 60
                    isAutomaticReconnect = true
                    isHttpsHostnameVerificationEnabled = true
                }
                
                mqttClient?.setCallback(object : MqttCallbackExtended {
                    override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                        _gridActive.value = true
                        resubscribeAll()
                        globalKnowledge.logEvent("STEALTH_GRID", "Xilon Grid Online. TLS broker connected; metadata visible to broker.", 5)
                        shadowMesh.get().broadcastMyIdentity()
                    }
                    override fun connectionLost(p0: Throwable?) {
                        _gridActive.value = false
                        Timber.w("STEALTH_GRID: Connection lost. Reconnecting...")
                    }
                    override fun messageArrived(topic: String?, message: MqttMessage?) {
                        handleIncomingTraffic(topic, message?.payload?.let { String(it) } ?: "")
                    }
                    override fun deliveryComplete(p0: IMqttDeliveryToken?) {}
                })
                mqttClient?.connect(options)
            } catch (e: Exception) { 
                Timber.e(e, "STEALTH_GRID: Connection failed")
                yield()
                delay(10000)
                if (gridEnabled) setupMqtt(url) 
            }
        }
    }

    private fun resubscribeAll() {
        val masterSecret = globalKnowledge.activeSovereignSecret.value.ifEmpty { "DEFAULT" }
        val sovereignTime = globalKnowledge.getSovereignTime()
        val newTopics = mutableSetOf<String>()
        
        // Window Overlap: -2, -1, 0, +1, +2 (25 minutes coverage)
        val windows = listOf(0L, 1L, -1L, 2L, -2L)

        val functionalChannels = listOf(
            TOPIC_GENERAL, TOPIC_MEDIA, TOPIC_VOICE, TOPIC_SIGNALING,
            TOPIC_QUANTUM, VPN_RELAY_REQ, VPN_RELAY_RES, 
            LICENSE_REVOCATION
        )
        
        for (win in windows) {
            functionalChannels.forEach { newTopics.add(getStealthTopic(it, masterSecret, sovereignTime, win)) }
            
            globalKnowledge.sovereignGroups.value.forEach { group ->
                newTopics.add(getStealthTopic("GRP_MSG_${group.groupId}", group.sharedSecret, sovereignTime, win))
                newTopics.add(getStealthTopic("GRP_MEDIA_${group.groupId}", group.sharedSecret, sovereignTime, win))
            }
            
            newTopics.add(getStealthTopic("PRIVATE", shadowMesh.get().getMyNodeId(), sovereignTime, win))
        }

        val toUnsubscribe = subscribedTopics.filter { !newTopics.contains(it) }
        toUnsubscribe.forEach { topic ->
            try { mqttClient?.unsubscribe(topic); subscribedTopics.remove(topic) } catch (e: Exception) {}
        }

        newTopics.forEach { subscribeToTopic(it) }
    }

    fun subscribeToTopic(topic: String) {
        if (subscribedTopics.contains(topic)) return
        try { 
            mqttClient?.subscribe(topic, 1)
            subscribedTopics.add(topic) 
        } catch (e: Exception) {
            Timber.e("STEALTH_GRID: Failed to subscribe to $topic")
        }
    }

    private fun handleIncomingTraffic(topic: String?, payload: String) {
        scope.launch(Dispatchers.IO) {
            val masterSecret = globalKnowledge.activeSovereignSecret.value.ifEmpty { "DEFAULT" }
            val sovereignTime = globalKnowledge.getSovereignTime()
            val isRevocation = listOf(0L, 1L, -1L, 2L, -2L).any { topic == getStealthTopic(LICENSE_REVOCATION, masterSecret, sovereignTime, it) }
            
            if (isRevocation) {
                // Unsigned public broker revocation is not trusted.
            } else {
                shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.GRID_MQTT)
            }
        }
    }

    private fun handleLicenseRevocation(payload: String) {
        if (payload.startsWith("REVOKE|")) {
            val revokedCode = payload.substringAfter("REVOKE|")
            if (revokedCode == globalKnowledge.getActiveLicenseCode()) globalKnowledge.revokeLicense()
        }
    }

    private fun assemblePacket(fragments: Map<Int, ByteArray>, total: Int): ByteArray {
        val combined = ByteArray(fragments.values.sumOf { it.size })
        var pos = 0
        for (i in 0 until total) { fragments[i]?.let { System.arraycopy(it, 0, combined, pos, it.size); pos += it.size } }
        return combined
    }

    private fun executeVpnRelay(senderId: String, pId: String, pData: ByteArray) {
        scope.launch(Dispatchers.IO) {
            try {
                if (pData.size < 20) return@launch
                val dest = InetAddress.getByAddress(pData.sliceArray(16..19))
                val proto = pData[9].toInt()
                val port = if (pData.size >= 24) ((pData[22].toInt() and 0xff) shl 8) or (pData[23].toInt() and 0xff) else 53
                if (proto == 17) {
                    val socket = DatagramSocket()
                    socket.send(DatagramPacket(pData.copyOfRange(if (pData.size > 28) 28 else 0, pData.size), if (pData.size > 28) pData.size - 28 else pData.size, dest, port))
                    val rxPkt = DatagramPacket(ByteArray(4096), 4096)
                    socket.soTimeout = 2000; try { socket.receive(rxPkt); sendVpnResponse(senderId, pId, rxPkt.data.copyOfRange(0, rxPkt.length)) } catch (e: Exception) {}
                    socket.close()
                } else if (proto == 6) handleUserSpaceTcpFlow(senderId, pId, pData, dest, port)
            } catch (e: Exception) {}
        }
    }

    private fun handleUserSpaceTcpFlow(senderId: String, pId: String, pData: ByteArray, dest: InetAddress, port: Int) {
        scope.launch(Dispatchers.IO) {
            try {
                val start = 20 + (((pData[20 + 12].toInt() shr 4) and 0x0F) * 4)
                if (pData.size > start) {
                    val s = Socket(dest, port).apply { soTimeout = 5000 }
                    s.getOutputStream().write(pData.copyOfRange(start, pData.size))
                    val buf = ByteArray(16384); val read = s.getInputStream().read(buf)
                    if (read > 0) sendVpnResponse(senderId, pId, buf.copyOfRange(0, read))
                    s.close()
                }
            } catch (e: Exception) {}
        }
    }

    private fun sendVpnResponse(senderId: String, pId: String, rData: ByteArray) {
        val chk = 1100; val tot = (rData.size + chk - 1) / chk
        val sec = globalKnowledge.activeSovereignSecret.value.ifEmpty { "DEFAULT" }
        val sovereignTime = globalKnowledge.getSovereignTime()
        val topic = getStealthTopic(VPN_RELAY_RES, sec, sovereignTime)
        for (i in 0 until tot) {
            val base64 = Base64.encodeToString(rData.copyOfRange(i * chk, minOf((i + 1) * chk, rData.size)), Base64.NO_WRAP)
            val enc = shadowMesh.get().encrypt("VPN_RES|$pId|$i|$tot|$base64", sec)
            if (isConnected()) publishSignal(topic, enc) else p2pEngine.get().broadcastMessage(enc)
        }
    }

    fun tunnelVpnPacket(packet: ByteArray) {
        val pId = UUID.randomUUID().toString().take(6); val chk = 1100; val tot = (packet.size + chk - 1) / chk
        val sec = globalKnowledge.activeSovereignSecret.value.ifEmpty { "DEFAULT" }
        val sovereignTime = globalKnowledge.getSovereignTime()
        val topic = getStealthTopic(VPN_RELAY_REQ, sec, sovereignTime)
        for (i in 0 until tot) {
            val base64 = Base64.encodeToString(packet.copyOfRange(i * chk, minOf((i + 1) * chk, packet.size)), Base64.NO_WRAP)
            val enc = shadowMesh.get().encrypt("VPN_REQ|$pId|$i|$tot|$base64", sec)
            if (isConnected()) publishSignal(topic, enc) else p2pEngine.get().broadcastMessage(enc)
        }
    }

    fun publishSignal(topic: String, payload: String) {
        try {
            if (isConnected()) {
                val message = MqttMessage(payload.toByteArray()).apply { qos = 1 }
                mqttClient?.publish(topic, message)
            } else {
                // Caller already selects local P2P; no implicit optical flash.
            }
        } catch (e: Exception) {
            Timber.e("STEALTH_GRID: Failed to publish signal to $topic")
        }
    }

    fun getGroupTopic(groupId: String?): String {
        val groups = globalKnowledge.sovereignGroups.value
        val group = groups.find { it.groupId == groupId }
        val sovereignTime = globalKnowledge.getSovereignTime()
        return if (group != null) getStealthTopic("GRP_MSG_${group.groupId}", group.sharedSecret, sovereignTime)
        else getStealthTopic(TOPIC_GENERAL, globalKnowledge.activeSovereignSecret.value.ifEmpty { "DEFAULT" }, sovereignTime)
    }

    private fun getRotationJitter(): Long {
        return (shadowMesh.get().getMyNodeId().hashCode().let { if (it < 0) -it else it } % 30000).toLong()
    }

    private fun startNodeWatchdog() = scope.launch {
        while (isActive) {
            globalKnowledge.iotNodes.value.forEach { (id, node) -> if (node.status == "OFFLINE") publishSignal("q_mesh/v8/reroute", "SOURCE:$id|TARGET:AUTONOMOUS_MESH") }
            delay(15000)
        }
    }

    private fun monitorAndPublish() = scope.launch {
        globalKnowledge.neuralLoad.collectLatest { if (it > 0.90f) publishSignal("q_mesh/v8/alert", "MODE:HIGH_LOAD") }
    }
}
