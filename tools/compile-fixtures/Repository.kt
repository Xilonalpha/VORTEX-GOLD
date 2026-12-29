package com.chemscanner.omniscient.marrow.repository
import kotlinx.coroutines.flow.StateFlow
// COMPILE-ONLY fixture; not included in Android app nor executed.
data class ShadowMeshStatus(val nodes: Int, val mode: String, val isDarkRelayActive: Boolean)
data class SovereignGroup(val groupId: String, val sharedSecret: String)
class GlobalKnowledgeRepository {
    val activeSovereignSecret: StateFlow<String> get() = error("compile fixture")
    val masterSovereignSecret: StateFlow<String> get() = error("compile fixture")
    val sovereignGroups: StateFlow<List<SovereignGroup>> get() = error("compile fixture")
    fun logEvent(module: String, description: String, importance: Int = 1, groupId: String? = null, senderId: String? = null): Unit = error("compile fixture")
    fun updateShadowMesh(status: ShadowMeshStatus): Unit = error("compile fixture")
    fun checkInitialLicenseState(): Boolean = error("compile fixture")
}
