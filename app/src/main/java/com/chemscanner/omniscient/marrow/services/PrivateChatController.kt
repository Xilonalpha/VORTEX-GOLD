package com.chemscanner.omniscient.marrow.services

import android.os.SystemClock
import com.chemscanner.omniscient.security.PrivateLanAddress
import com.chemscanner.omniscient.security.PrivateSession
import dagger.Lazy
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

/** One explicit foreground LAN conversation. No persistence or group fallback. */
@Singleton
class PrivateChatController @Inject constructor(
    private val mesh: Lazy<ShadowMeshService>,
    private val engine: Lazy<SovereignP2PEngine>
) {
    enum class Phase { IDLE, WAITING, HANDSHAKE, CONNECTED }
    data class State(val phase: Phase = Phase.IDLE, val detail: String = "Not connected",
                     val lines: List<String> = emptyList(), val busy: Boolean = false,
                     val written: Long = 0)
    private class Link(val owner: Any, val peer: String, val fingerprint: String, val client: Boolean) {
        var socket: Socket? = null
        var session: PrivateSession? = null
        var output: DataOutputStream? = null
        var phase = if (client) Phase.HANDSHAKE else Phase.WAITING
        var phaseAt = SystemClock.elapsedRealtime()
        var writeAt = 0L
        var watch: Job? = null
    }
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private var owner: Any? = null
    private var active: Link? = null

    fun attach(token: Any): Unit = synchronized(lock) {
        active?.let { finishLocked(it, "Previous conversation closed", true) }
        owner = token
        mutable.value = State()
    }
    fun detach(token: Any): Unit = synchronized(lock) {
        if (owner === token) {
            active?.let { finishLocked(it, "Conversation closed", true) }
            owner = null
            mutable.value = State()
        }
    }

    private fun authorized(link: Link): Boolean = runCatching {
        engine.get().engineRunning() && mesh.get().privatePeerFingerprint(link.peer) == link.fingerprint
    }.getOrDefault(false)

    fun start(token: Any, peer: String, ip: String?): Boolean {
        if (ip != null && runCatching { PrivateLanAddress.parse(ip) }.isFailure) return false
        val fingerprint = runCatching { mesh.get().privatePeerFingerprint(peer) }.getOrNull() ?: return false
        if (!engine.get().engineRunning()) return false
        val link = synchronized(lock) {
            if (owner !== token || active != null) return false
            Link(token, peer, fingerprint, ip != null).also {
                if (ip != null) it.socket = Socket()
                active = it
                mutable.value = State(it.phase, if (ip == null) "Waiting for selected pinned contact (60 seconds)" else "Authenticating contact…")
            }
        }
        link.watch = scope.launch {
            while (isActive) {
                delay(1000)
                if (!authorized(link)) { finish(link, "Contact pin or mesh unavailable"); break }
                val expired = synchronized(lock) {
                    if (active !== link) return@launch
                    val age = SystemClock.elapsedRealtime() - link.phaseAt
                    (link.phase == Phase.WAITING && age >= 60_000) ||
                        (link.phase == Phase.HANDSHAKE && age >= 20_000) ||
                        (link.phase == Phase.CONNECTED && age >= 900_000) ||
                        (link.writeAt != 0L && SystemClock.elapsedRealtime() - link.writeAt >= 10_000)
                }
                if (expired) { finish(link, "Session or operation timed out; reconnect explicitly"); break }
            }
        }
        if (ip != null) {
            val socket = checkNotNull(link.socket)
            scope.launch {
                try { engine.get().privateConnect(ip, socket) { s, input, output -> exchange(link, s, input, output) } }
                catch (_: Exception) { finish(link, "Connection/authentication failed") }
                finally { runCatching { socket.close() }; finish(link, "Connection closed") }
            }
        }
        return true
    }

    /** Called only by the existing TCP accept loop on IO; rejects unless explicitly armed. */
    fun acceptIncoming(socket: Socket, input: DataInputStream) {
        val link = synchronized(lock) {
            val candidate = active
            if (candidate == null || candidate.client || candidate.phase != Phase.WAITING) return
            candidate.socket = socket
            candidate.phase = Phase.HANDSHAKE
            candidate.phaseAt = SystemClock.elapsedRealtime()
            mutable.value = State(Phase.HANDSHAKE, "Authenticating selected contact…")
            candidate
        }
        try { exchange(link, socket, input, DataOutputStream(socket.getOutputStream())) }
        catch (_: Exception) { finish(link, "Incoming connection/authentication failed") }
        finally { finish(link, "Connection closed") }
    }

    private fun exchange(link: Link, socket: Socket, input: DataInputStream, output: DataOutputStream) {
        check(authorized(link))
        socket.soTimeout = 15000
        socket.tcpNoDelay = true
        val session = mesh.get().establishPrivateSession(link.client, link.peer, link.fingerprint, input, output)
        try {
            check(authorized(link))
            synchronized(lock) {
                check(active === link && owner === link.owner && !socket.isClosed)
                link.session = session
                link.output = output
                link.phase = Phase.CONNECTED
                link.phaseAt = SystemClock.elapsedRealtime()
                mutable.value = State(Phase.CONNECTED, "Mutual identity and keys confirmed · fresh session")
            }
            socket.soTimeout = 120000
            while (true) {
                val record = PrivateSession.readRecord(input)
                check(authorized(link))
                val plain = session.open(record)
                val text = try {
                    Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(plain)).toString()
                } finally { plain.fill(0) }
                synchronized(lock) {
                    if (active !== link) return
                    appendLocked("Peer: $text")
                }
            }
        } finally {
            // Close socket before destroying chain keys to unblock concurrent writes/reads.
            runCatching { socket.close() }
            session.close()
        }
    }

    fun send(token: Any, text: String): Boolean {
        val payload = text.toByteArray(Charsets.UTF_8)
        if (text.isBlank() || payload.size !in 1..PrivateSession.MAX_TEXT) { payload.fill(0); return false }
        val link = synchronized(lock) {
            val current = active
            if (owner !== token || current == null || current.phase != Phase.CONNECTED || current.writeAt != 0L) {
                payload.fill(0); return false
            }
            current.writeAt = SystemClock.elapsedRealtime().coerceAtLeast(1L)
            mutable.value = mutable.value.copy(busy = true)
            current
        }
        scope.launch {
            try {
                check(authorized(link))
                val (session, output) = synchronized(lock) {
                    check(active === link)
                    checkNotNull(link.session) to checkNotNull(link.output)
                }
                val record = session.seal(payload)
                check(authorized(link))
                synchronized(lock) { check(active === link) }
                PrivateSession.writeRecord(output, record)
                synchronized(lock) {
                    if (active === link) {
                        appendLocked("You (socket write): $text")
                        link.writeAt = 0
                        mutable.value = mutable.value.copy(busy = false, written = mutable.value.written + 1)
                    }
                }
            } catch (_: Exception) { finish(link, "Send failed; delivery unknown; session closed") }
            finally { payload.fill(0) }
        }
        return true
    }

    fun stop(token: Any): Unit = synchronized(lock) {
        if (owner === token) active?.let { finishLocked(it, "Disconnected", false) }
    }
    private fun appendLocked(text: String) {
        mutable.value = mutable.value.copy(lines = (mutable.value.lines + text).takeLast(50))
    }
    private fun finish(link: Link, reason: String): Unit = synchronized(lock) {
        if (active === link) finishLocked(link, reason, false)
    }
    private fun finishLocked(link: Link, reason: String, clear: Boolean) {
        active = null
        runCatching { link.socket?.close() }
        link.watch?.cancel()
        // The I/O exchange owns session.close(); closing the socket unblocks its finally.
        mutable.value = State(detail = reason, lines = if (clear) emptyList() else mutable.value.lines,
            written = mutable.value.written)
    }
}
