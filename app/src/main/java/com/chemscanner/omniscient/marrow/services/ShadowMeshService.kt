@file:Suppress("DEPRECATION")
package com.chemscanner.omniscient.marrow.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.chemscanner.omniscient.MainActivity
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.marrow.repository.ShadowMeshStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import org.json.JSONObject
import timber.log.Timber
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.security.PqEnvelope
import com.chemscanner.omniscient.security.ChunkAssembler
import com.chemscanner.omniscient.security.SecretStore
import com.chemscanner.omniscient.security.ContactTrust
import com.chemscanner.omniscient.security.PrivateSession
import java.io.DataInputStream
import java.io.DataOutputStream
import com.chemscanner.omniscient.transport.BleDeliveryReceipt
import com.chemscanner.omniscient.transport.WifiDirectWire
import com.chemscanner.omniscient.transport.AcousticFrames
import com.chemscanner.omniscient.transport.ExplicitTransportRouter
import android.os.SystemClock
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import dagger.Lazy
import org.bouncycastle.pqc.crypto.crystals.dilithium.*

/**
 * SHADOW MESH PROTOCOL v26.0 – XILON OMEGA (ULTIMATE SECURITY)
 * MISSION: Absolute Global Dominance in Data Integrity & Privacy.
 * AUTHORITY: ARCHITECT XILON.
 *
 * CHANGES:
 * - OMEGA SHUFFLE: Entropy is now derived from the Secret Session Key (PFS).
 * - Multi-Layer Validation: Signature and PQ XOR reversal moved inside the derivation loop.
 * - Non-Linear Recursive Shuffling with Secret Entropy.
 */
@Singleton
class ShadowMeshService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val blockchainNotary: BlockchainNotaryService,
    private val starlinkService: Lazy<StarlinkService>,
    private val starlinkMesh: Lazy<StarlinkMeshService>,
    private val torManager: Lazy<TorManager>,
    private val lifiService: Lazy<LiFiService>,
    private val heliosSync: Lazy<HeliosSyncService>,
    private val iotBridge: Lazy<QuantumIotBridge>,
    private val p2pEngine: Lazy<SovereignP2PEngine>,
    private val voiceEngine: Lazy<SovereignVoiceEngine>
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var isGhostModeActive = false
    private var identityHeartbeatJob: Job? = null
    private val replay = WireGuard.ReplayCache(32768)
    private val inboundSlots = Semaphore(4)
    private val transferSlots = Semaphore(2)
    private val liveVoiceSlots = Semaphore(2)
    private val textSlots = Semaphore(4)
    private val sessionEpoch = AtomicLong(0)

    private lateinit var myNodeId: String


    private var myDilithiumPrivateKey: DilithiumPrivateKeyParameters? = null
    private var myDilithiumPublicKey: DilithiumPublicKeyParameters? = null
    private val peerPublicKeys = ConcurrentHashMap<String, DilithiumPublicKeyParameters>()

    private val fileTransferBuffer = ChunkAssembler(4, 600_000)
    private val voiceTransferBuffer = ChunkAssembler(4, 600_000)
    private val random = SecureRandom()

    companion object {
        private const val HEARTBEAT_PREFIX = "WKS_STAT|"
        private const val PROTOCOL_MAGIC = 0x53.toByte()
        private const val MSG_NOTIF_CHANNEL = "SOVEREIGN_MSG_ALERTS"
        private const val STABLE_PADDING_SIZE = 8192
        private const val CHUNK_SIZE = 1024
    }

    enum class MessageSource { LOCAL_MESH, SATELLITE, GRID_MQTT, OPTICAL, BLE, WIFI_DIRECT, ACOUSTIC }

    init {
        try { loadIdentity() } catch (_: Exception) {
            myNodeId = "IDENTITY_UNAVAILABLE"
            Timber.e("VORTEX identity unavailable; mesh disabled")
        }
        createNotificationChannel()


        globalKnowledge.updateShadowMesh(ShadowMeshStatus(0, "VORTEX-CE-EXPERIMENTAL", false))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(
                MSG_NOTIF_CHANNEL, "Sovereign PQ Alerts", NotificationManager.IMPORTANCE_HIGH
            ))
        }
    }

    private fun sendIncomingNotification(sender: String, message: String) {
        val intent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, MSG_NOTIF_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("VORTEX GOLD message")
            .setContentText("Source: ${sender.take(8)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText("New VORTEX message"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(System.currentTimeMillis().toInt(), notification)
    }

    private fun loadIdentity() {
        val store = SecretStore(context)
        val saved = store.getStrict("pq_identity")
        val pair = if (saved != null) {
            val encoded = Base64.decode(saved, Base64.NO_WRAP)
            try { PqEnvelope.restoreIdentity(encoded) } finally { encoded.fill(0) }
        } else {
            PqEnvelope.newIdentity(random).also {
                val encoded = PqEnvelope.encodeIdentity(it)
                try { store.put("pq_identity", Base64.encodeToString(encoded, Base64.NO_WRAP)) }
                finally { encoded.fill(0) }
            }
        }
        myDilithiumPublicKey = pair.public as DilithiumPublicKeyParameters
        myDilithiumPrivateKey = pair.private as DilithiumPrivateKeyParameters
        myNodeId = WireGuard.nodeId(myDilithiumPublicKey!!.encoded)
        blockchainNotary.registerNodeIdentity(myNodeId, Base64.encodeToString(myDilithiumPublicKey!!.encoded, Base64.NO_WRAP))
    }

    fun getMyNodeId(): String = myNodeId

    // Read the sealed state on demand; no stale in-memory trust after local purge.
    private val trustLock = Any()
    private fun readTrust(): ContactTrust = SecretStore(context).getStrict("contact_trust_v1")
        ?.let { ContactTrust.decode(it) } ?: ContactTrust.empty()

    fun identityCard(): String? = myDilithiumPublicKey?.let { ContactTrust.card(it.encoded) }
    fun contactTrust(): ContactTrust = synchronized(trustLock) { readTrust() }
    fun pinContact(card: String): ContactTrust = synchronized(trustLock) {
        require(card != identityCard()) { "Cannot pin your own identity" }
        val next = readTrust().pin(card)
        SecretStore(context).put("contact_trust_v1", next.encode())
        next
    }
    fun removeContact(id: String): ContactTrust = synchronized(trustLock) {
        val next = readTrust().remove(id)
        SecretStore(context).put("contact_trust_v1", next.encode())
        next
    }
    fun setVerifiedOnly(enabled: Boolean): ContactTrust = synchronized(trustLock) {
        val next = readTrust().withStrict(enabled)
        SecretStore(context).put("contact_trust_v1", next.encode())
        next
    }
    // The private route always requires a full pin, independent of CE compatibility mode.
    fun privatePeerFingerprint(id: String): String? =
        if (isGhostModeActive) synchronized(trustLock) { readTrust().contacts()[id] } else null

    fun establishPrivateSession(client: Boolean, id: String, fingerprint: String,
                                input: DataInputStream, output: DataOutputStream): PrivateSession {
        check(privatePeerFingerprint(id) == fingerprint)
        val pk = checkNotNull(myDilithiumPublicKey)
        val sk = checkNotNull(myDilithiumPrivateKey)
        val established = PrivateSession.handshake(client, input, output, pk, sk, fingerprint, random)
        try {
            check(privatePeerFingerprint(id) == fingerprint)
            return established
        } catch (e: Exception) { established.close(); throw e }
    }

    private fun acceptsContact(id: String, pk: ByteArray): Boolean = synchronized(trustLock) {
        readTrust().allows(id, pk)
    }

    @Synchronized fun activateShadowMesh(reason: String) {
        if (isGhostModeActive || myDilithiumPrivateKey == null || myDilithiumPublicKey == null || !globalKnowledge.checkInitialLicenseState()) return
        isGhostModeActive = true
        sessionEpoch.incrementAndGet()
        globalKnowledge.updateShadowMesh(ShadowMeshStatus(0, "VORTEX-CE-EXPERIMENTAL", true))
        p2pEngine.get().startEngine()
        startIdentityHeartbeat()
        globalKnowledge.logEvent("SHADOW_MESH", "OMEGA Protocol Engaged: $reason", 5)
        scope.launch { delay(1500); broadcastMyIdentity() }
    }

    @Synchronized fun deactivateShadowMesh() {
        isGhostModeActive = false
        sessionEpoch.incrementAndGet()
        identityHeartbeatJob?.cancel()
        p2pEngine.get().stopEngine()
        voiceEngine.get().stopShadowVoiceLink()
        voiceEngine.get().cancelRecording()
        lifiService.get().toggleOpticalLink(false)
        starlinkMesh.get().disable()
        torManager.get().stopTor()
        globalKnowledge.updateShadowMesh(ShadowMeshStatus(0, "OFFLINE", false))
        peerPublicKeys.clear()
        replay.clear()
        fileTransferBuffer.clear()
        voiceTransferBuffer.clear()
        globalKnowledge.logEvent("SECURITY", "Mesh stopped; volatile queues cleared", 5)
    }

    private fun startIdentityHeartbeat() {
        identityHeartbeatJob?.cancel()
        identityHeartbeatJob = scope.launch {
            while (isGhostModeActive) {
                if (!p2pEngine.get().engineRunning()) { deactivateShadowMesh(); break }
                broadcastMyIdentity()
                fileTransferBuffer.expire(SystemClock.elapsedRealtime())
                voiceTransferBuffer.expire(SystemClock.elapsedRealtime())
                globalKnowledge.updateShadowMesh(ShadowMeshStatus(p2pEngine.get().peerCount(), "VORTEX-CE-EXPERIMENTAL", true))
                delay(45000)
            }
        }
    }

    fun sendSovereignMessage(text: String, secret: String, useLiFi: Boolean = false, useHelios: Boolean = false, groupId: String? = null, onSubmitted: ((Boolean) -> Unit)? = null) {
        if (!isGhostModeActive || !WireGuard.validSecret(secret) || text.isBlank() || text.length > 16000 || !textSlots.tryAcquire()) { onSubmitted?.invoke(false); return }
        val epoch = sessionEpoch.get()
        val selectedSatellitePeer = starlinkMesh.get().peer.value
        val selectedOnion = torManager.get().route.value
        // Reject stale UI route selection; never silently fall back to local.
        val selectedRoute = ExplicitTransportRouter.select(useLiFi, selectedSatellitePeer != null, selectedOnion != null)
        if (useLiFi != lifiService.get().isLinkActive.value ||
            selectedRoute == ExplicitTransportRouter.Route.CONFLICT) {
            textSlots.release(); onSubmitted?.invoke(false); return
        }
        scope.launch {
            var submitted = false
            try {
                if (!isGhostModeActive || sessionEpoch.get() != epoch) return@launch
                val targetId = groupId ?: "GLOBAL"
                val encrypted = encrypt("G_MSG|$targetId|$text", secret)
                if (encrypted == "ERROR_ENCRYPTING") { globalKnowledge.logEvent("SYSTEM", "Encryption rejected", 3); return@launch }
                if (!isGhostModeActive || sessionEpoch.get() != epoch) return@launch
                if (useLiFi != lifiService.get().isLinkActive.value ||
                    selectedSatellitePeer != starlinkMesh.get().peer.value ||
                    selectedOnion !== torManager.get().route.value) return@launch
                submitted = when (selectedRoute) {
                    ExplicitTransportRouter.Route.OPTICAL -> lifiService.get().transmitData(encrypted, secret)
                    ExplicitTransportRouter.Route.SATELLITE -> selectedSatellitePeer?.let { starlinkMesh.get().sendViaSatellite(encrypted, it) } ?: false
                    ExplicitTransportRouter.Route.ONION -> selectedOnion?.let { torManager.get().send(encrypted, it) } ?: false
                    ExplicitTransportRouter.Route.CONFLICT -> false
                    ExplicitTransportRouter.Route.LOCAL_MESH -> {
                        val writes = p2pEngine.get().broadcastMessageAwait(encrypted)
                        globalKnowledge.logEvent("SYSTEM", "Local socket writes: $writes (not delivery confirmation)", 3)
                        writes > 0
                    }
                }
                if (submitted) globalKnowledge.logEvent("MESH_SEND", text, 2, targetId, myNodeId)
                else globalKnowledge.logEvent("SYSTEM", "Message not submitted; selected transport unavailable or busy", 2)
            } catch (e: Exception) {
                Timber.w(e, "Message submission failed")
            } finally { textSlots.release(); onSubmitted?.invoke(submitted) }
        }
    }

    fun localMediaAllowed(): Boolean = ExplicitTransportRouter.mediaAllowed(isGhostModeActive,
        lifiService.get().isLinkActive.value, starlinkMesh.get().peer.value != null, torManager.get().route.value != null)

    fun sendSovereignFile(uri: Uri, secret: String, groupId: String?, onProgress: (Float) -> Unit) {
        if (!localMediaAllowed() || !WireGuard.validSecret(secret) || !transferSlots.tryAcquire()) return
        val epoch = sessionEpoch.get()
        scope.launch {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { WireGuard.readLimited(it, WireGuard.MAX_FILE) } ?: return@launch
                val fileId = "FILE_${UUID.randomUUID()}"
                val fileName = (uri.lastPathSegment ?: "unknown").substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100).trim().let { runCatching { WireGuard.safeFilename(it) }.getOrDefault("attachment.bin") }
                require(bytes.isNotEmpty())
                val totalChunks = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
                for (i in 0 until totalChunks) {
                    if (!localMediaAllowed() || sessionEpoch.get() != epoch) return@launch
                    val start = i * CHUNK_SIZE
                    val chunkData = bytes.sliceArray(start until minOf(start + CHUNK_SIZE, bytes.size))
                    val payload = "$fileId|$fileName|$i|$totalChunks|CHK|${Base64.encodeToString(chunkData, Base64.NO_WRAP)}"
                    val encrypted = encrypt("RAW_CHUNK:${groupId ?: "GLOBAL"}|$payload", secret)
                    if (encrypted == "ERROR_ENCRYPTING" || p2pEngine.get().broadcastMessageAwait(encrypted) == 0) {
                        globalKnowledge.logEvent("MESH_SEND", "Transfer interrupted: no socket write", 3)
                        return@launch
                    }
                    onProgress((i + 1).toFloat() / totalChunks)
                }
            } catch (e: Exception) { Timber.e(e) } finally { transferSlots.release() }
        }
    }

    fun sendSovereignVoice(file: File, secret: String, groupId: String?) {
        if (!localMediaAllowed() || !WireGuard.validSecret(secret) || !transferSlots.tryAcquire()) { discardVoiceTemp(file); return }
        val epoch = sessionEpoch.get()
        scope.launch {
            try {
                val bytes = file.inputStream().use { WireGuard.readLimited(it, WireGuard.MAX_FILE) }
                val voiceId = "VOICE_${UUID.randomUUID()}"
                require(bytes.isNotEmpty())
                val totalChunks = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
                for (i in 0 until totalChunks) {
                    if (!localMediaAllowed() || sessionEpoch.get() != epoch) return@launch
                    val start = i * CHUNK_SIZE
                    val chunkData = bytes.sliceArray(start until minOf(start + CHUNK_SIZE, bytes.size))
                    val payload = "$voiceId|voice.m4a|$i|$totalChunks|V_CHK|${Base64.encodeToString(chunkData, Base64.NO_WRAP)}"
                    val encrypted = encrypt("VOICE_FRAG:${groupId ?: "GLOBAL"}|$payload", secret)
                    if (encrypted == "ERROR_ENCRYPTING" || p2pEngine.get().broadcastMessageAwait(encrypted) == 0) {
                        globalKnowledge.logEvent("MESH_SEND", "Transfer interrupted: no socket write", 3)
                        return@launch
                    }
                }
            } catch (e: Exception) { Timber.e(e) } finally { transferSlots.release(); discardVoiceTemp(file) }
        }
    }

    private fun discardVoiceTemp(file: File) {
        if (file.parentFile == context.cacheDir && file.name.startsWith("vortex_voice_")) file.delete()
    }

    fun sendVoiceStreamChunk(pcmChunk: ByteArray, secret: String, groupId: String?) {
        if (!localMediaAllowed() || pcmChunk.size !in 2..16384 || !liveVoiceSlots.tryAcquire()) return
        val epoch = sessionEpoch.get()
        scope.launch {
            try {
                if (!localMediaAllowed() || sessionEpoch.get() != epoch) return@launch
                val payload = "VOICE_CHUNK|${groupId ?: "GLOBAL"}|${Base64.encodeToString(pcmChunk, Base64.NO_WRAP)}"
                val encrypted = encrypt(payload, secret)
                if (encrypted != "ERROR_ENCRYPTING") {
                    p2pEngine.get().broadcastMessage(encrypted)
                }
            } catch (e: Exception) { Timber.e(e) } finally { liveVoiceSlots.release() }
        }
    }

    fun playLastVoice() = voiceEngine.get().playLastVoice()

    fun decryptAndHandle(payload: String, source: MessageSource = MessageSource.LOCAL_MESH, senderIp: String? = null, onResult: ((Boolean) -> Unit)? = null, onOpticalReceipt: ((String?) -> Unit)? = null, onBleReceipt: ((ByteArray?) -> Unit)? = null, onDirectReceipt: ((ByteArray?) -> Unit)? = null, directSecret: String? = null, directRoute: String? = null, onAcousticReceipt: ((ByteArray?) -> Unit)? = null) {
        if (!isGhostModeActive || payload.length > WireGuard.MAX_FRAME || !inboundSlots.tryAcquire()) { onResult?.invoke(false); onOpticalReceipt?.invoke(null); onBleReceipt?.invoke(null); onDirectReceipt?.invoke(null); onAcousticReceipt?.invoke(null); return }
        val epoch = sessionEpoch.get()
        scope.launch {
            var accepted = false
            var opticalReceipt: String? = null
            var bleReceipt: ByteArray? = null
            var directReceipt: ByteArray? = null
            var acousticReceipt: ByteArray? = null
            try {
                val json = JSONObject(payload)
                require(json.getString("type") == "vortex-ce-v2")
                val raw = Base64.decode(json.getString("payload"), Base64.NO_WRAP)
                require(raw.size <= WireGuard.MAX_FRAME)
                if (source == MessageSource.ACOUSTIC) require(raw.size <= AcousticFrames.MAX_DATA)
                val now = System.currentTimeMillis()
                val packet = PqEnvelope.verify(raw, now)
                val id = packet.nodeId
                if (id == myNodeId) return@launch
                val pk = packet.publicKey()
                if (!acceptsContact(id, pk)) return@launch
                val pub = DilithiumPublicKeyParameters(DilithiumParameters.dilithium5, pk)
                val secrets = linkedSetOf(globalKnowledge.activeSovereignSecret.value, globalKnowledge.masterSovereignSecret.value)
                secrets.addAll(globalKnowledge.sovereignGroups.value.map { it.sharedSecret }.take(16))
                for (secret in secrets) {
                    if ((source == MessageSource.WIFI_DIRECT || source == MessageSource.ACOUSTIC) && secret != directSecret) continue
                    val root = WireGuard.secret(secret) ?: continue
                    val plain = try {
                        runCatching { String(packet.open(root), Charsets.UTF_8) }.getOrNull()
                    } finally { root.fill(0) }
                    if (plain == null) continue
                    if (!isGhostModeActive || sessionEpoch.get() != epoch || !acceptsContact(id, pk)) return@launch
                    if ((source == MessageSource.BLE || source == MessageSource.WIFI_DIRECT || source == MessageSource.ACOUSTIC) && !plain.startsWith("G_MSG|")) return@launch
                    if ((source == MessageSource.WIFI_DIRECT || source == MessageSource.ACOUSTIC) && plain.split("|", limit = 3).getOrNull(1) != directRoute) return@launch
                    if (!replay.accept(hashPayload(Base64.encodeToString(packet.signedBytes(), Base64.NO_WRAP)), now)) return@launch
                    if (peerPublicKeys.size >= 128 && !peerPublicKeys.containsKey(id)) return@launch
                    peerPublicKeys[id] = pub
                    blockchainNotary.registerNodeIdentity(id, Base64.encodeToString(pk, Base64.NO_WRAP))
                    p2pEngine.get().updatePeerActivity(id, senderIp)
                    when {
                        plain.startsWith(HEARTBEAT_PREFIX) -> Unit
                        plain.startsWith("G_MSG|") -> {
                            val parts = plain.split("|", limit = 3)
                            if (parts.size == 3) {
                                if (authorizedRoute(parts[1], secret)) {
                                    globalKnowledge.logEvent("DECRYPTOR", parts[2], 5, parts[1], id)
                                    accepted = true
                                    if (source == MessageSource.OPTICAL && onOpticalReceipt != null) {
                                        WireGuard.secret(secret)?.let { root ->
                                            try { opticalReceipt = com.chemscanner.omniscient.optical.OpticalReceipt.create(root, payload) }
                                            finally { root.fill(0) }
                                        }
                                    }
                                    if (source == MessageSource.BLE && onBleReceipt != null) {
                                        WireGuard.secret(secret)?.let { root ->
                                            try { bleReceipt = BleDeliveryReceipt.create(root, payload) }
                                            finally { root.fill(0) }
                                        }
                                    }
                                    if (source == MessageSource.WIFI_DIRECT && onDirectReceipt != null) {
                                        WireGuard.secret(secret)?.let { root ->
                                            try { directReceipt = WifiDirectWire.receipt(root, payload) }
                                            finally { root.fill(0) }
                                        }
                                    }
                                    if (source == MessageSource.ACOUSTIC && onAcousticReceipt != null) {
                                        WireGuard.secret(secret)?.let { root ->
                                            try { acousticReceipt = AcousticFrames.receipt(root, raw) }
                                            finally { root.fill(0) }
                                        }
                                    }
                                    sendIncomingNotification(id, parts[2])
                                }
                            }
                        }
                        plain.startsWith("RAW_CHUNK:") -> routed(plain.substringAfter("RAW_CHUNK:"), secret) { route, data -> handleFileChunk(data, id, route) }
                        plain.startsWith("VOICE_FRAG:") -> routed(plain.substringAfter("VOICE_FRAG:"), secret) { route, data -> handleVoiceChunk(data, id, route) }
                        plain.startsWith("VOICE_CHUNK|") -> routed(plain.substringAfter("VOICE_CHUNK|"), secret) { route, data -> handleVoiceLive(data, id, route) }
                    }
                    // No unauthenticated cross-network forwarding.
                    break
                }
            } catch (_: Exception) { Timber.w("VORTEX: rejected packet") }
            finally { inboundSlots.release(); onResult?.invoke(accepted); onOpticalReceipt?.invoke(opticalReceipt); onBleReceipt?.invoke(bleReceipt); onDirectReceipt?.invoke(directReceipt); onAcousticReceipt?.invoke(acousticReceipt) }
        }
    }

    private fun authorizedRoute(route: String, secret: String): Boolean {
        if (route == "GLOBAL" || route == myNodeId) return secret == globalKnowledge.masterSovereignSecret.value
        return globalKnowledge.sovereignGroups.value.any { it.groupId == route && it.sharedSecret == secret }
    }

    private fun routed(payload: String, secret: String, consume: (String, String) -> Unit) {
        val fields = payload.split("|", limit = 2)
        if (fields.size == 2 && authorizedRoute(fields[0], secret)) consume(fields[0], fields[1])
    }

    @Synchronized private fun handleFileChunk(chunkInfo: String, senderId: String, route: String) {
        runCatching {
            val p = chunkInfo.split("|", limit = 6)
            require(p.size == 6 && p[4] == "CHK" && p[0].startsWith("FILE_") && p[5].length <= 1400)
            val name = WireGuard.safeFilename(p[1])
            val assembled = fileTransferBuffer.add(senderId, route, p[0], name, p[2].toInt(), p[3].toInt(),
                Base64.decode(p[5], Base64.NO_WRAP), SystemClock.elapsedRealtime()) ?: return
            val dir = File(context.filesDir, "SovereignDownloads").apply { mkdirs() }
            // Limit aggregate persistent storage too. No silent overwrite of existing files.
            require((dir.listFiles()?.sumOf { it.length() } ?: 0L) + assembled.size <= 64L * 1024 * 1024)
            val temp = File.createTempFile("incoming_", ".part", dir)
            val dest = File(dir, "${UUID.randomUUID()}_$name")
            try {
                FileOutputStream(temp).use { it.write(assembled); it.fd.sync() }
                check(temp.renameTo(dest))
            } finally { temp.delete() }
            globalKnowledge.logEvent("FILE_RECV", "File received: $name", 5)
        }.onFailure { Timber.w("VORTEX: file assembly rejected") }
    }

    @Synchronized private fun handleVoiceChunk(chunkInfo: String, senderId: String, route: String) {
        runCatching {
            val p = chunkInfo.split("|", limit = 6)
            require(p.size == 6 && p[4] == "V_CHK" && p[0].startsWith("VOICE_") && p[1] == "voice.m4a" && p[5].length <= 1400)
            val assembled = voiceTransferBuffer.add(senderId, route, p[0], p[1], p[2].toInt(), p[3].toInt(),
                Base64.decode(p[5], Base64.NO_WRAP), SystemClock.elapsedRealtime()) ?: return
            val temp = File.createTempFile("voice_", ".part", context.cacheDir)
            try {
                FileOutputStream(temp).use { it.write(assembled); it.fd.sync() }
                check(temp.renameTo(File(context.cacheDir, "last_voice_recv.m4a")))
            } finally { temp.delete() }
            globalKnowledge.logEvent("VOICE_RECV", "Voice message assembled", 5)
        }.onFailure { Timber.w("VORTEX: voice assembly rejected") }
    }

    private fun handleVoiceLive(encoded: String, senderId: String, route: String) {
        try {
            if (!voiceEngine.get().acceptsVoiceRoute(route) || encoded.length > 24000) return
            val pcmData = Base64.decode(encoded, Base64.NO_WRAP)
            if (pcmData.size !in 2..16384 || pcmData.size % 2 != 0) return
            voiceEngine.get().receiveVoiceStreamChunk(senderId, pcmData)
        } catch (ignored: Exception) {}
    }

    fun getIdentityPacket(): String? {
        val secret = globalKnowledge.activeSovereignSecret.value
        return encrypt(HEARTBEAT_PREFIX, secret).takeUnless { it == "ERROR_ENCRYPTING" }
    }

    fun broadcastMyIdentity() {
        scope.launch { getIdentityPacket()?.let { p2pEngine.get().broadcastMessage(it) } }
    }

    fun encrypt(payload: String, secret: String): String {
        val root = WireGuard.secret(secret) ?: return "ERROR_ENCRYPTING"
        return try {
            val frame = PqEnvelope.seal(payload.toByteArray(Charsets.UTF_8), root,
                myDilithiumPublicKey!!, myDilithiumPrivateKey!!, System.currentTimeMillis(), random)
            val encoded = JSONObject().put("type", "vortex-ce-v2").put("payload", Base64.encodeToString(frame, Base64.NO_WRAP)).toString()
            require(encoded.length <= WireGuard.MAX_FRAME)
            encoded
        } catch (_: Exception) { "ERROR_ENCRYPTING" }
        finally { root.fill(0) }
    }

    private fun hashPayload(p: String) = MessageDigest.getInstance("SHA-256").digest(p.toByteArray()).joinToString("") { "%02x".format(it) }

}








