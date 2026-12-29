package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * BLOCKCHAIN NOTARY SERVICE v2.0 (WEB OF TRUST).
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class BlockchainNotaryService @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val identityRegistry = ConcurrentHashMap<String, String>()
    private val lastSeenRegistry = ConcurrentHashMap<String, Long>()
    private val wotRegistry = ConcurrentHashMap<String, MutableSet<Attestation>>()
    
    private val _activePeers = MutableStateFlow<List<String>>(emptyList())
    val activePeers = _activePeers.asStateFlow()

    private val prefs = context.getSharedPreferences("SOVEREIGN_ID_REGISTRY", Context.MODE_PRIVATE)
    private val gson = Gson()

    data class Attestation(
        val voucherNodeId: String,
        val signature: String,
        val timestamp: Long = System.currentTimeMillis()
    )

    init {
        loadRegistryFromStorage()
    }

    private fun loadRegistryFromStorage() {
        prefs.all.forEach { (key, value) ->
            if (value is String) {
                if (key.startsWith("WOT_")) {
                    val nodeId = key.substring(4)
                    val type = object : TypeToken<MutableSet<Attestation>>() {}.type
                    val attestations: MutableSet<Attestation> = gson.fromJson(value, type)
                    wotRegistry[nodeId] = attestations
                } else if (key != "NETWORK_MASTER_KYBER_PUB") {
                    identityRegistry[key] = value
                }
            }
        }
    }

    fun registerNodeIdentity(nodeId: String, publicKeyBase64: String) {
        val current = identityRegistry[nodeId]
        if (current != null && current != publicKeyBase64) return
        if (current == null && identityRegistry.size >= 128) return
        val isNew = current == null
        identityRegistry[nodeId] = publicKeyBase64
        lastSeenRegistry[nodeId] = System.currentTimeMillis()
        if (isNew) {
            prefs.edit().putString(nodeId, publicKeyBase64).apply()
        }
        updateActivePeers()
        Timber.i("BLOCKCHAIN_PKI: Nod $nodeId detectat.")
    }

    fun notarizeEvent(event: String) {
        Timber.i("BLOCKCHAIN: Local event (not blockchain proof): $event")
    }

    fun notarizeDiscovery(type: String, payload: String) {
        Timber.i("BLOCKCHAIN_NOTARY: Local record (not blockchain proof): $type")
    }

    private fun updateActivePeers() {
        val now = System.currentTimeMillis()
        val active = lastSeenRegistry.filter { now - it.value < 600000 }.keys.toList()
        _activePeers.value = active
    }

    fun getPublicKeyForNode(nodeId: String): String? = identityRegistry[nodeId]
    fun getAllIdentities(): Map<String, String> = identityRegistry.toMap()
}
