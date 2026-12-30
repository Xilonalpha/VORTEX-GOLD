package com.chemscanner.omniscient.marrow.services

import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.marrow.repository.SatelliteOrbit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber
import dagger.Lazy
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.MulticastSocket
import kotlin.random.Random

/**
 * STARLINK MESH SERVICE v17.1 - PERSISTENCE UPDATE
 * MISSION: Constellation tracking and peer relay synchronization.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class StarlinkMeshService @Inject constructor(
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val starlinkService: Lazy<StarlinkService>,
    private val iotBridge: Lazy<QuantumIotBridge>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _isMeshActive = MutableStateFlow(false)
    val isMeshActive = _isMeshActive.asStateFlow()
    
    private var shadowMeshRef: ShadowMeshService? = null
    private var orbitalListeningJob: Job? = null
    private var telemetryJob: Job? = null

    companion object {
        private const val SATELLITE_MESH_PORT = 9995
        private const val ORBITAL_MULTICAST_GROUP = "224.0.0.252"
        private const val SIGNAL_SMOOTHING_DELAY = 3000L // 3 secunde stabilitate
    }

    init {
        startConstellationWatch()
        startActiveTelemetry() 
    }

    fun setShadowMeshReference(ref: ShadowMeshService) {
        this.shadowMeshRef = ref
    }

    private fun startActiveTelemetry() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            while (isActive) {
                // Android supplies network availability, not orbital ephemerides.
                globalKnowledge.updateOrbits(emptyList())
                delay(20000) 
            }
        }
    }

    private fun startConstellationWatch() {
        scope.launch {
            starlinkService.get().isSatelliteActive.collect { active ->
                if (active) {
                    if (!_isMeshActive.value) {
                        updateMeshStatus(true)
                        // Legacy listener is retained for source compatibility, not auto-started.
                        // Explicit SATELLITE_MULTICAST adapter owns legacy experimental routing.
                    }
                } else {
                    // SMOOTHING: Așteptăm 3 secunde înainte de a stinge icoana (pentru a tolera micro-întreruperi)
                    delay(SIGNAL_SMOOTHING_DELAY)
                    if (!starlinkService.get().isSatelliteActive.value && _isMeshActive.value) {
                        updateMeshStatus(false)
                        stopOrbitalListener()
                    }
                }
            }
        }
    }

    private fun startOrbitalListener() {
        orbitalListeningJob?.cancel()
        orbitalListeningJob = scope.launch {
            val satNetwork = starlinkService.get().getSatelliteNetwork() ?: return@launch
            try {
                val group = InetAddress.getByName(ORBITAL_MULTICAST_GROUP)
                val socket = MulticastSocket(SATELLITE_MESH_PORT).apply { soTimeout = 1000 }
                satNetwork.bindSocket(socket)
                socket.joinGroup(group)
                socket.use {
                val buffer = ByteArray(65507)
                while (isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: java.net.SocketTimeoutException) { continue }
                    shadowMeshRef?.decryptAndHandle(String(packet.data, 0, packet.length), ShadowMeshService.MessageSource.SATELLITE)
                }
                }
            } catch (e: Exception) { 
                Timber.e(e)
                // Dacă socket-ul moare, așteptăm puțin și reîncercăm dacă rețeaua e încă activă
                delay(2000)
            }
        }
    }

    private fun stopOrbitalListener() {
        orbitalListeningJob?.cancel()
        orbitalListeningJob = null
    }

    fun updateMeshStatus(isActive: Boolean) {
        _isMeshActive.value = isActive
        globalKnowledge.logEvent("STARLINK", if (isActive) "SATELLITE NETWORK AVAILABLE" else "LINK SEVERED", if (isActive) 5 else 3)
    }

    fun sendViaSatellite(payload: String, priority: Int) {
        val satNetwork = starlinkService.get().getSatelliteNetwork() ?: return
        // Historical multicast transmission is not invoked by the NTN chat path.
        scope.launch {
            try {
                // No terrestrial MQTT fallback for satellite-only operation.
                withContext(Dispatchers.IO) {
                    val bytes=payload.toByteArray(Charsets.UTF_8)
                    require(bytes.size<=65507)
                    DatagramSocket().use{socket->
                        satNetwork.bindSocket(socket)
                        val group = InetAddress.getByName(ORBITAL_MULTICAST_GROUP)
                        socket.send(DatagramPacket(bytes, bytes.size, group, SATELLITE_MESH_PORT))
                    }
                }
                globalKnowledge.logEvent("ORBITAL_TX", "Satellite datagram submitted; receipt unknown (P:$priority)", 5)
            } catch (e: Exception) { Timber.e(e) }
        }
    }
}
