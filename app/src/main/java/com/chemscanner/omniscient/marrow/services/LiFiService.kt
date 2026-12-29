package com.chemscanner.omniscient.marrow.services

import android.os.SystemClock
import com.chemscanner.omniscient.optical.OpticalFrames
import com.chemscanner.omniscient.optical.OpticalReceipt
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.Lazy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Real optical transport using QR symbols on the display and a camera, no torch strobing. */
@Singleton
class LiFiService @Inject constructor(
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val shadowMesh: Lazy<ShadowMeshService>
) {
    class Transfer(val frames: List<String>, val deadlineElapsed: Long, internal val expectedReceipt: String) {
        @Volatile var confirmed = false
            internal set
    }
    private val _isLinkActive = MutableStateFlow(false)
    val isLinkActive = _isLinkActive.asStateFlow()
    private val _outgoing = MutableStateFlow<Transfer?>(null)
    val outgoing = _outgoing.asStateFlow()

    private val _legacyPages = MutableStateFlow(false)
    val legacyPages = _legacyPages.asStateFlow()
    @Synchronized fun setLegacyPages(legacy: Boolean) { _legacyPages.value = legacy }

    @Synchronized fun toggleOpticalLink(active: Boolean) {
        _isLinkActive.value = active
        if (!active) _outgoing.value = null
    }
    @Synchronized fun clearOutgoing() { _outgoing.value = null }

    @Synchronized fun transmitData(payload: String, secret: String): Boolean {
        if (!_isLinkActive.value) return false
        if (_outgoing.value?.let { it.deadlineElapsed > SystemClock.elapsedRealtime() } == true) {
            globalKnowledge.logEvent("LIFI", "Finish or cancel the current optical transfer first", 2)
            return false
        }
        return try {
            val root = WireGuard.secret(secret) ?: return false
            val receipt = try { OpticalReceipt.create(root, payload) } finally { root.fill(0) }
            _outgoing.value = Transfer(if (_legacyPages.value) OpticalFrames.encodeLegacy(payload) else OpticalFrames.encode(payload), SystemClock.elapsedRealtime() + OpticalFrames.TIMEOUT_MS, receipt)
            globalKnowledge.logEvent("LIFI", "Optical pages ready; delivery not confirmed", 3)
            true
        } catch (_: IllegalArgumentException) {
            globalKnowledge.logEvent("LIFI", "Optical envelope rejected", 2)
            false
        }
    }

    @Synchronized fun confirmReceipt(candidate: String): Boolean {
        val transfer = _outgoing.value ?: return false
        if (!_isLinkActive.value || SystemClock.elapsedRealtime() >= transfer.deadlineElapsed ||
            !OpticalReceipt.matches(transfer.expectedReceipt, candidate)) return false
        transfer.confirmed = true
        globalKnowledge.logEvent("LIFI", "Shared-key optical receipt verified; not a per-peer identity proof", 3)
        return true
    }

    fun receiveEnvelope(payload: String, onResult: (String?) -> Unit) {
        if (_isLinkActive.value) shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.OPTICAL, onOpticalReceipt = onResult)
        else onResult(null)
    }
}


