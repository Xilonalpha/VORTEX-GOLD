package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * STARLINK SERVICE v3.1 - HYBRID ROUTING CORE.
 * MISSION: Manage Satellite Link without breaking Local P2P Mesh.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class StarlinkService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository
) {
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    private val _isSatelliteActive = MutableStateFlow(false)
    val isSatelliteActive = _isSatelliteActive.asStateFlow()

    private var satelliteNetwork: Network? = null

    init {
        // AUTO-START: Inițiem scanarea constelației la pornire
        // CE alpha: no automatic satellite discovery or transport.
    }

    private fun startSatelliteMonitoring() {
        scope.launch {
            connectToStarlink()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = connectivityManager.getNetworkCapabilities(network)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE) == true) {
                satelliteNetwork = network
                _isSatelliteActive.value = true
                globalKnowledge.logEvent("STARLINK", "Satellite Transport Available: Ready for High-Orbit Injection", 5)
            }
        }

        override fun onLost(network: Network) {
            if (network == satelliteNetwork) {
                satelliteNetwork = null
                _isSatelliteActive.value = false
                globalKnowledge.logEvent("STARLINK", "Satellite Link Lost: Reverting to Terrestrial Mesh", 3)
            }
        }
    }

    private fun connectToStarlink() {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_SATELLITE)
            // Am eliminat obligativitatea NET_CAPABILITY_INTERNET pentru a detecta și link-urile SOS/MMS satelit
            .build()

        try {
            connectivityManager.registerNetworkCallback(request, networkCallback)
            globalKnowledge.logEvent("STARLINK", "Scanning Constellation Handshake (API 35)...", 4)
        } catch (e: Exception) {
            globalKnowledge.logEvent("STARLINK", "Hardware access error: ${e.message}", 1)
        }
    }
    
    fun getSatelliteNetwork(): Network? = satelliteNetwork
}
