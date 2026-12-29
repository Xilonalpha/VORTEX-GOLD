package com.chemscanner.omniscient.marrow.repository

import android.content.Context
import com.chemscanner.omniscient.BuildConfig
import com.chemscanner.omniscient.security.SecretStore
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.security.SignedLicense
import androidx.core.content.edit
import com.chemscanner.omniscient.marrow.data.dao.SystemEventDao
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * GLOBAL KNOWLEDGE REPOSITORY v6.1 - STABLE SECRET SYNC
 * MISSION: Absolute isolation between Master and Group Secrets.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class GlobalKnowledgeRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val systemEventDao: SystemEventDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val prefs = context.getSharedPreferences("SOVEREIGN_CORE_PREFS", Context.MODE_PRIVATE)

    private val secretStore = SecretStore(context)

    private val _events = MutableStateFlow<List<SystemEvent>>(emptyList())
    val events = _events.asStateFlow()

    // MISSION CONTROL: Secret Management
    private val _masterSovereignSecret = MutableStateFlow(secretStore.get("master_secret") ?: "")
    val masterSovereignSecret = _masterSovereignSecret.asStateFlow()

    private val _activeSovereignSecret = MutableStateFlow(_masterSovereignSecret.value)
    val activeSovereignSecret = _activeSovereignSecret.asStateFlow()

    private val _neuralLoad = MutableStateFlow(0.0f)
    val neuralLoad = _neuralLoad.asStateFlow()

    private val _iotNodes = MutableStateFlow<Map<String, IoTNode>>(emptyMap())
    val iotNodes = _iotNodes.asStateFlow()

    private val _orbits = MutableStateFlow<List<SatelliteOrbit>>(emptyList())
    val orbits = _orbits.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<SystemEvent>>(emptyList())
    val chatMessages = _chatMessages.asStateFlow()

    private val _shadowMeshStatus = MutableStateFlow(ShadowMeshStatus())
    val shadowMeshStatus = _shadowMeshStatus.asStateFlow()

    private val _omegaState = MutableStateFlow(OmegaState())
    val omegaState = _omegaState.asStateFlow()

    private val _lastRelayResponse = MutableStateFlow<String?>(null)
    val lastRelayResponse = _lastRelayResponse.asStateFlow()

    private val _sovereignGroups = MutableStateFlow(loadGroups())
    val sovereignGroups = _sovereignGroups.asStateFlow()

    private val _activeGroupId = MutableStateFlow<String?>(null)
    val activeGroupId = _activeGroupId.asStateFlow()

    private val _isLicensed = MutableStateFlow(checkInitialLicenseState())
    val isLicensed = _isLicensed.asStateFlow()

    private val _licenseType = MutableStateFlow(if (BuildConfig.DEBUG) "DEMO" else if (checkInitialLicenseState()) "PREMIUM" else "NONE")
    val licenseType = _licenseType.asStateFlow()

    private val _atomicOffset = MutableStateFlow(0L)
    val atomicOffset = _atomicOffset.asStateFlow()

    // Remote packets must never set the local security clock.
    fun updateAtomicOffset(newOffset: Long) = Unit
    fun getSovereignTime(): Long = System.currentTimeMillis()
    fun checkInitialLicenseState(): Boolean = BuildConfig.DEBUG ||
        SignedLicense.verify(getActiveLicenseCode(), BuildConfig.LICENSE_ISSUER_PUBLIC_KEY, System.currentTimeMillis() / 1000)

    private fun loadGroups(): List<SovereignGroup> {
        val json = secretStore.get("saved_groups") ?: return emptyList()
        return try {
            val type = object : TypeToken<List<SovereignGroup>>() {}.type
            gson.fromJson(json, type)
        } catch (_: Exception) { emptyList() }
    }

    private fun saveGroups(groups: List<SovereignGroup>) {
        secretStore.put("saved_groups", gson.toJson(groups))
    }

    fun verifyLicense(code: String): Boolean {
        val token = code.trim()
        if (!SignedLicense.verify(token, BuildConfig.LICENSE_ISSUER_PUBLIC_KEY, System.currentTimeMillis() / 1000)) return false
        if (runCatching { secretStore.put("active_code", token) }.isFailure) return false
        _isLicensed.value = true
        _licenseType.value = "PREMIUM"
        return true
    }

    fun getActiveLicenseCode(): String = secretStore.get("active_code") ?: ""

    fun revokeLicense() {
        scope.launch {
            secretStore.put("active_code", "")
            _isLicensed.value = false
            _licenseType.value = "NONE"
            prefs.edit().apply {
                putBoolean("core_licensed", false)
                remove("active_code")
                remove("license_type")
            }.apply()
            logEvent("SECURITY", "LICENSE REVOKED", 5)
        }
    }

    fun setRelayResponse(r: String?) { 
        _lastRelayResponse.value = r 
        if (r != null) {
            logEvent("QUANTUM_AI", "Relay Signal: $r", 5)
        }
    }
    
    fun setActiveGroup(groupId: String?) {
        _activeGroupId.value = groupId
        val group = _sovereignGroups.value.find { it.groupId == groupId }
        if (group != null) {
            _activeSovereignSecret.value = group.sharedSecret
        } else {
            // Când trecem pe un Peer sau Global Mesh, REVERT la Master Secret introdus manual
            _activeSovereignSecret.value = _masterSovereignSecret.value
        }
    }

    fun createGroup(name: String, secret: String) {
        if (!WireGuard.validSecret(secret) || _sovereignGroups.value.size >= 16) return
        val invite = UUID.randomUUID().toString().replace("-", "").take(16).uppercase()
        val newGroup = SovereignGroup(
            groupId = "GRP_INV_$invite",
            inviteCode = invite,
            groupName = name,
            sharedSecret = secret
        )
        val updatedList = _sovereignGroups.value + newGroup
        if (runCatching { saveGroups(updatedList) }.isFailure) return
        _sovereignGroups.value = updatedList
        setActiveGroup(newGroup.groupId)
        logEvent("SYSTEM", "New Sovereign Node: $name", 5)
    }

    fun joinGroupViaInvite(inviteCode: String, secret: String): Boolean {
        if (!inviteCode.matches(Regex("[A-F0-9]{16}")) || !WireGuard.validSecret(secret) || _sovereignGroups.value.size >= 16) return false
        
        if (_sovereignGroups.value.any { it.inviteCode == inviteCode }) return true
        val newGroup = SovereignGroup(
            groupId = "GRP_INV_$inviteCode",
            groupName = "Linked Group $inviteCode",
            sharedSecret = secret,
            inviteCode = inviteCode
        )
        val updatedList = _sovereignGroups.value + newGroup
        if (runCatching { saveGroups(updatedList) }.isFailure) return false
        _sovereignGroups.value = updatedList
        setActiveGroup(newGroup.groupId)
        logEvent("SYSTEM", "Handshake Established: $inviteCode", 5)
        return true
    }

    fun generateInviteCode(groupId: String): String {
        return _sovereignGroups.value.find { it.groupId == groupId }?.inviteCode ?: ""
    }

    fun logEvent(module: String, description: String, importance: Int = 1, groupId: String? = null, senderId: String? = null) {
        val event = SystemEvent(
            module = module,
            description = description,
            importance = importance,
            timestamp = System.currentTimeMillis(),
            groupId = groupId,
            senderId = senderId
        )
        scope.launch {
            _events.update { (it + event).takeLast(500) }
            
            val visibleModules = listOf(
                "DECRYPTOR", "MESH_SEND", "SYSTEM", "FILE_TRANSFER", 
                "VOICE_RECV", "VOICE_SEND", "FILE_RECV", "FILE_SEND", 
                "QUANTUM_AI", "SATCOM", "TIME_SYNC", "SHADOW_MESH", 
                "SECURITY", "STEALTH_GRID"
            )
            
            if (visibleModules.contains(module)) {
                _chatMessages.update { (it + event).takeLast(200) }
            }

            if (!listOf("DECRYPTOR", "MESH_SEND", "QUANTUM_AI").contains(module)) {
                try { systemEventDao.insert(event) } catch (_: Exception) {}
            }
        }
    }

    fun updateShadowMesh(status: ShadowMeshStatus) { _shadowMeshStatus.value = status }
    
    fun updateSovereignSecret(secret: String) { 
        // FIX: Actualizăm Master Secret doar dacă NU suntem într-un grup (ca să nu suprascriem parola ta cu a grupului)
        if (_activeGroupId.value == null || !_activeGroupId.value!!.startsWith("GRP_")) {
            if (secret.isNotEmpty() && !WireGuard.validSecret(secret)) return
            if (runCatching { secretStore.put("master_secret", secret) }.isFailure) return
            _masterSovereignSecret.value = secret
            _activeSovereignSecret.value = secret
        }
    }

    fun getRemainingTrialDays(): Long = 0L

    fun updateNeuralLoad(load: Float) { _neuralLoad.value = load }

    fun purgeShadowHistory() {
        scope.launch {
            _chatMessages.value = emptyList()
            _events.update { it.filter { e -> !listOf("DECRYPTOR", "MESH_SEND", "QUANTUM_AI").contains(e.module) } }
        }
    }

    fun purgeAllSovereignData() {
        scope.launch {
            logEvent("SECURITY", "NUCLEAR WIPE IN PROGRESS", 5)
            systemEventDao.deleteAll()
            secretStore.clear()
            prefs.edit().clear().apply()
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    fun updateOrbits(newOrbits: List<SatelliteOrbit>) { 
        _orbits.value = newOrbits 
        if (newOrbits.isNotEmpty()) {
            logEvent("SATCOM", "Orbital Mesh Tracking: ${newOrbits.size} Active", 4)
        }
    }
}
