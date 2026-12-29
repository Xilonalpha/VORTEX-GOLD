package com.chemscanner.omniscient.marrow.services

import android.net.InetAddresses
import android.os.Build
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.security.WireGuard
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

/** Explicit native satellite IP route to a reachable VORTEX peer, using the existing TCP wire format. */
@Singleton
class StarlinkMeshService @Inject constructor(
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val starlinkService: StarlinkService
) {
    val isMeshActive = starlinkService.isSatelliteActive
    val status = starlinkService.status
    private val _peer = MutableStateFlow<String?>(null)
    val peer = _peer.asStateFlow()
    private val _lastResult = MutableStateFlow("No satellite send attempted")
    val lastResult = _lastResult.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: Socket? = null
    private var generation = 0L

    @Synchronized fun configurePeer(address: String): Boolean {
        if (Build.VERSION.SDK_INT < 35 || !InetAddresses.isNumericAddress(address.trim())) return false
        disable()
        _peer.value = address.trim()
        _lastResult.value = "Peer configured; reachability not established"
        return true
    }

    @Synchronized fun disable() {
        generation++
        _peer.value = null
        _lastResult.value = "Satellite route disabled"
        runCatching { socket?.close() }
        socket = null
    }

    suspend fun sendViaSatellite(payload: String, expectedPeer: String): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35) return@withContext false
        val bytes = payload.toByteArray(Charsets.UTF_8)
        if (bytes.size !in 1..WireGuard.MAX_FRAME) return@withContext false
        val network = starlinkService.getSatelliteNetwork()
        if (network == null) {
            _lastResult.value = "No usable satellite network; nothing sent"
            return@withContext false
        }
        val link: Triple<Socket, String, Long> = synchronized(this@StarlinkMeshService) {
            val address = _peer.value?.takeIf { it == expectedPeer } ?: return@withContext false
            if (socket != null) {
                _lastResult.value = "Satellite transfer busy"
                return@withContext false
            }
            val s = try { network.socketFactory.createSocket() } catch (_: Exception) {
                _lastResult.value = "Cannot create satellite-bound socket"
                return@withContext false
            }
            socket = s
            Triple(s, address, generation)
        }
        val (s, address, epoch) = link
        val timer = scope.launch { delay(15000); runCatching { s.close() } }
        try {
            s.use {
                it.connect(InetSocketAddress(InetAddresses.parseNumericAddress(address), 9992), 7000)
                val output = DataOutputStream(it.getOutputStream())
                output.writeUTF("MESH_MSG")
                output.writeInt(bytes.size)
                output.write(bytes)
                output.flush()
            }
            synchronized(this@StarlinkMeshService) {
                if (generation != epoch) return@withContext false
                _lastResult.value = "Satellite-bound TCP write completed; no delivery acknowledgement"
                globalKnowledge.logEvent("SATELLITE", _lastResult.value, 3)
            }
            true
        } catch (_: Exception) {
            synchronized(this@StarlinkMeshService) {
                if (generation == epoch) {
                    _lastResult.value = "Satellite TCP write failed or cancelled"
                    globalKnowledge.logEvent("SATELLITE", _lastResult.value, 2)
                }
            }
            false
        } finally {
            timer.cancel()
            synchronized(this@StarlinkMeshService) { if (socket === s) socket = null }
        }
    }
}

