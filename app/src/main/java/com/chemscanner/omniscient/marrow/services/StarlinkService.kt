package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Observes Android's visible networks, not satellites or constellation telemetry. */
@Singleton
class StarlinkService @Inject constructor(@ApplicationContext context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    data class Status(val description: String, val usable: Network? = null)
    private val _status = MutableStateFlow(Status("Not checked"))
    val status = _status.asStateFlow()
    private val _isSatelliteActive = MutableStateFlow(false)
    val isSatelliteActive = _isSatelliteActive.asStateFlow()

    init {
        scope.launch {
            while (isActive) {
                val current = inspect()
                _status.value = current
                _isSatelliteActive.value = current.usable != null
                delay(2500)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun inspect(): Status {
        if (Build.VERSION.SDK_INT < 35) return Status("Native satellite detection requires Android 15+")
        return try {
            val candidates = cm.allNetworks.mapNotNull { n ->
                cm.getNetworkCapabilities(n)?.takeIf { it.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE) }?.let { n to it }
            }
            val usable = candidates.firstOrNull { (_, c) ->
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }?.first
            when {
                usable != null -> Status("Android reports a validated, unrestricted satellite Internet network", usable)
                candidates.isNotEmpty() -> Status("Satellite transport detected, but general Internet is unavailable or unvalidated")
                else -> Status("No visible native satellite network. Starlink Wi-Fi appears as ordinary Wi-Fi.")
            }
        } catch (_: Exception) { Status("Unable to query network capabilities") }
    }

    fun getSatelliteNetwork(): Network? = inspect().usable
}

