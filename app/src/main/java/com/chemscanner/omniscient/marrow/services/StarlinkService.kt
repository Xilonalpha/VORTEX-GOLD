package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.chemscanner.omniscient.transport.NtnNetwork
import com.chemscanner.omniscient.transport.NtnPolicy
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

    @Volatile private var satelliteNetwork: Network? = null

    init {
        // AUTO-START: Inițiem scanarea constelației la pornire
        startSatelliteMonitoring()
    }

    private fun startSatelliteMonitoring() {
        scope.launch {
            connectToStarlink()
        }
    }

    private fun refresh(){
        val actual=NtnNetwork.snapshot(context).firstOrNull{it.kind==NtnPolicy.Kind.SATELLITE}
        satelliteNetwork=actual?.network
        _isSatelliteActive.value=actual!=null
    }
    private val networkCallback=object:ConnectivityManager.NetworkCallback(){
        override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities){refresh()}
        override fun onLost(network:Network){refresh()}
    }
    private fun connectToStarlink(){
        refresh()
        runCatching{connectivityManager.registerNetworkCallback(NtnNetwork.request(),networkCallback)}
            .onFailure{globalKnowledge.logEvent("STARLINK","Android network monitoring unavailable",3)}
    }
    fun getSatelliteNetwork():Network?=satelliteNetwork
}
