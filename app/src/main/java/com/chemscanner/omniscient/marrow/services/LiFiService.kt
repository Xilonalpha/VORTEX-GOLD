package com.chemscanner.omniscient.marrow.services

import android.os.SystemClock
import com.chemscanner.omniscient.optical.OpticalFrames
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
    data class Transfer(val frames: List<String>, val deadlineElapsed: Long)
    private val _isLinkActive = MutableStateFlow(false)
    val isLinkActive = _isLinkActive.asStateFlow()
    private val _outgoing = MutableStateFlow<Transfer?>(null)
    val outgoing = _outgoing.asStateFlow()

    @Synchronized fun toggleOpticalLink(active: Boolean) {
        _isLinkActive.value = active
        if (!active) _outgoing.value = null
    }
    @Synchronized fun clearOutgoing() { _outgoing.value = null }

    @Synchronized fun transmitData(payload: String): Boolean {
        if (!_isLinkActive.value) return false
        if (_outgoing.value?.let { it.deadlineElapsed > SystemClock.elapsedRealtime() } == true) {
            globalKnowledge.logEvent("LIFI", "Finish or cancel the current optical transfer first", 2)
            return false
        }
        return try {
            _outgoing.value = Transfer(OpticalFrames.encode(payload), SystemClock.elapsedRealtime() + OpticalFrames.TIMEOUT_MS)
            globalKnowledge.logEvent("LIFI", "Optical pages ready; delivery not confirmed", 3)
            true
        } catch (_: IllegalArgumentException) {
            globalKnowledge.logEvent("LIFI", "Optical envelope rejected", 2)
            false
        }
    }

    fun receiveEnvelope(payload: String, onResult: (Boolean) -> Unit) {
        if (_isLinkActive.value) shadowMesh.get().decryptAndHandle(payload, ShadowMeshService.MessageSource.OPTICAL, onResult = onResult)
        else onResult(false)
    }
}
