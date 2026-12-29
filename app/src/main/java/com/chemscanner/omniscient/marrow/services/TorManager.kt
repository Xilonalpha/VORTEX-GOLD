package com.chemscanner.omniscient.marrow.services

import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** No bundled Tor client or authenticated proxy is configured in CE.
 * Unprotected external broadcasts cannot establish anonymous routing. */
@Singleton
class TorManager @Inject constructor(private val globalKnowledge: GlobalKnowledgeRepository) {
    private val _isTorReady = MutableStateFlow(false)
    val isTorReady: StateFlow<Boolean> = _isTorReady
    fun startTor() {
        globalKnowledge.logEvent("TOR_CORE", "Tor routing unavailable: no verified Tor integration configured", 2)
    }
    fun stopTor() { _isTorReady.value = false }
}
