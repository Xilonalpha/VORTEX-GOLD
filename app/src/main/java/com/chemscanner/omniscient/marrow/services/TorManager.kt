package com.chemscanner.omniscient.marrow.services

import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.transport.OnionSocksTransport
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

/** Explicit onion route via a user-operated local Tor SOCKS5 proxy (e.g. Orbot).
 * The proxy's identity is not attested by SOCKS5; no claim of device anonymity. */
@Singleton
class TorManager @Inject constructor(private val globalKnowledge: GlobalKnowledgeRepository) {
    data class Route(val onion: String, val proxyPort: Int)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _route = MutableStateFlow<Route?>(null)
    val route = _route.asStateFlow()
    private val _status = MutableStateFlow("Onion route not selected")
    val status = _status.asStateFlow()
    private val _isTorReady = MutableStateFlow(false)
    val isTorReady = _isTorReady.asStateFlow()
    private var socket: Socket? = null
    private var generation = 0L

    @Synchronized fun configure(host: String, port: Int): Boolean {
        if (port !in 1..65535) return false
        val onion = runCatching { OnionSocksTransport.normalizeOnion(host) }.getOrNull() ?: return false
        stopTor()
        _route.value = Route(onion, port)
        _status.value = "Onion route selected; proxy and peer not tested"
        return true
    }

    /** User-requested connection test. Does not send a chat message. */
    fun startTor() {
        val selected = _route.value ?: return
        scope.launch { exchange(selected, null) }
    }

    @Synchronized fun stopTor() {
        generation++
        _route.value = null
        _isTorReady.value = false
        _status.value = "Onion route disabled"
        runCatching { socket?.close() }
        socket = null
    }

    suspend fun send(payload: String, selected: Route): Boolean = exchange(selected, payload)

    private suspend fun exchange(selected: Route, payload: String?): Boolean = withContext(Dispatchers.IO) {
        val link = synchronized(this@TorManager) {
            if (_route.value !== selected || socket != null) return@withContext false
            val s = Socket()
            socket = s
            _isTorReady.value = false
            _status.value = "Connecting to configured local SOCKS5 proxy"
            s to generation
        }
        val (s, epoch) = link
        val timer = scope.launch { delay(30000); runCatching { s.close() } }
        try {
            s.use {
                OnionSocksTransport.connect(it, selected.proxyPort, selected.onion, 15000)
                synchronized(this@TorManager) { if (generation != epoch) return@withContext false }
                if (payload != null) OnionSocksTransport.writeMeshFrame(it, payload)
            }
            synchronized(this@TorManager) {
                if (generation != epoch) return@withContext false
                _isTorReady.value = true
                _status.value = if (payload == null) "SOCKS5 CONNECT accepted (proxy identity not attested)" else "Onion proxy TCP write completed; delivery unconfirmed"
                globalKnowledge.logEvent("TOR_CORE", _status.value, 3)
            }
            true
        } catch (_: Exception) {
            synchronized(this@TorManager) {
                if (generation == epoch) {
                    _isTorReady.value = false
                    _status.value = "Proxy or onion peer unavailable; no direct fallback"
                    globalKnowledge.logEvent("TOR_CORE", _status.value, 2)
                }
            }
            false
        } finally {
            timer.cancel()
            synchronized(this@TorManager) { if (socket === s) socket = null }
        }
    }
}
