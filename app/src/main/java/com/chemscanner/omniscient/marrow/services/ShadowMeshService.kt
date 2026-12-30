@file:Suppress("DEPRECATION")
package com.chemscanner.omniscient.marrow.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.security.IndividualRatchet
import com.chemscanner.omniscient.security.OriginalOmegaCodec
import com.chemscanner.omniscient.security.NearbyFrames
import com.chemscanner.omniscient.security.NearbyReceipt
import com.chemscanner.omniscient.security.RelayPacket
import com.chemscanner.omniscient.transport.RelayLocalStore
import com.chemscanner.omniscient.security.NearbyTransfers
import com.chemscanner.omniscient.transport.NearbyTransportHub
import com.chemscanner.omniscient.transport.NearbyRoute
import com.chemscanner.omniscient.transport.NtnStore
import com.chemscanner.omniscient.transport.NtnPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.withLock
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
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Security
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import dagger.Lazy
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.pqc.crypto.crystals.dilithium.*
import org.bouncycastle.pqc.crypto.mlkem.*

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
    private val lifiService: Lazy<LiFiService>,
    private val heliosSync: Lazy<HeliosSyncService>,
    private val iotBridge: Lazy<QuantumIotBridge>,
    private val p2pEngine: Lazy<SovereignP2PEngine>,
    private val voiceEngine: Lazy<SovereignVoiceEngine>,
    private val calls: Lazy<DirectCallService>
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var isGhostModeActive = false
    private var identityHeartbeatJob: Job? = null
    private val messageDeduplicator = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val authenticatedReplay = WireGuard.ReplayCache(16384)
    private data class Incoming(val packets: List<String>, val senderIp: String?, val batch: ByteArray? = null,
        val receipt: CompletableDeferred<ByteArray?>? = null)
    private data class Accepted(val sender: String,val secret: String)
    private data class SavedReceipt(val tag: ByteArray,val time: Long)
    private val receiptCache = LinkedHashMap<String,SavedReceipt>()
    private val transferReceiver = NearbyTransfers()
    private val incomingQueue = Channel<Incoming>(32)
    private val ntnStore=NtnStore(context)
    private val _ntnQueued=MutableStateFlow(0)
    val ntnQueued=_ntnQueued.asStateFlow()
    private fun ntnRoom():Pair<String,String>{
        val group=globalKnowledge.activeGroupId.value
        if(group!=null&&!group.startsWith("GRP_"))return "GLOBAL" to if(nearby.status.value.route==NearbyRoute.AUTO_LOCAL)globalKnowledge.masterSovereignSecret.value else ""
        return (group?:"GLOBAL") to globalKnowledge.activeSovereignSecret.value
    }
    private fun isNtn(route:NearbyRoute)=route==NearbyRoute.SATELLITE||route==NearbyRoute.INTERNET_TEST
    private fun isQueued(route:NearbyRoute)=isNtn(route)||route==NearbyRoute.AUTO_LOCAL
    private val _omniQueued=MutableStateFlow(0)
    val omniQueued=_omniQueued.asStateFlow()
    val nearby:NearbyTransportHub = NearbyTransportHub(context,::ntnRoom) { batch ->
        if (!isGhostModeActive) null else try {
            val frames = NearbyFrames.decode(batch)
            val reply = CompletableDeferred<ByteArray?>()
            if(!incomingQueue.trySend(Incoming(frames.map { it.toString(Charsets.UTF_8) }, null, batch, reply)).isSuccess) null
            else withTimeoutOrNull(18000){reply.await()}
        } catch(e: CancellationException){throw e}
        catch(_:Exception){null}
    }
    private val relayLock=Any()
    private var relayStore:RelayLocalStore?=null
    private val relayShown=LinkedHashSet<String>()
    private val _relayQueued=MutableStateFlow(0)
    val relayQueued=_relayQueued.asStateFlow()
    private val _relayContacts=MutableStateFlow<List<String>>(emptyList())
    val relayContacts=_relayContacts.asStateFlow()
    private val _relayExhausted=MutableStateFlow(0)
    val relayExhausted=_relayExhausted.asStateFlow()
    private fun relayRoom(secret:String):Boolean {
        return isGhostModeActive&&nearby.status.value.route==NearbyRoute.AUTO_LOCAL&&
            globalKnowledge.activeGroupId.value?.startsWith("GRP_")!=true&&
            secret.length>=16&&secret==globalKnowledge.masterSovereignSecret.value
    }
    private fun relay(secret:String,now:Long):RelayLocalStore {
        check(relayRoom(secret))
        return relayStore?.takeIf{it.matches(secret)} ?: RelayLocalStore(context,secret,now).also{relayStore=it}
    }
    private fun showRelay(store:RelayLocalStore,now:Long){
        val entries=store.ledger.entries(now)
        _relayQueued.value=entries.count{it.packet.kind==RelayPacket.DATA&&it.packet.from==myNodeId&&!it.delivered}
        _relayContacts.value=entries.filter{it.packet.kind==RelayPacket.CARD&&it.packet.from!=myNodeId}.map{it.packet.from}.distinct().sorted()
        _relayExhausted.value=entries.count{it.packet.kind==RelayPacket.DATA&&it.packet.from==myNodeId&&!it.delivered&&it.attempts>=com.chemscanner.omniscient.transport.RelayLedger.MAX_TX}
        val liveIds=entries.map{it.packet.id()}.toSet()
        relayShown.retainAll(liveIds)
        for(e in entries){
            val p=e.packet
            if(p.kind==RelayPacket.DATA&&e.delivered&&e.text.isNotEmpty()&&relayShown.add(p.id())){
                if(p.from==myNodeId)globalKnowledge.logEvent("MESH_SEND_SIGNED",e.text,2,p.to,myNodeId)
                else if(p.to==myNodeId){globalKnowledge.logEvent("DECRYPTOR",e.text,5,myNodeId,p.from);sendIncomingNotification(p.from,e.text)}
            }
        }
    }
    fun enqueueRelayText(text:String,peer:String,secret:String,done:(Boolean)->Unit){
        scope.launch{
            val ok=runCatching{synchronized(relayLock){
                if(!relayRoom(secret)||text.isBlank()||text.toByteArray(Charsets.UTF_8).size>RelayPacket.MAX_TEXT)return@synchronized false
                val now=System.currentTimeMillis();val store=relay(secret,now)
                val card=store.ledger.card(peer,now)?:return@synchronized false
                val packet=RelayPacket.data(store.room,now,requireNotNull(myDilithiumPublicKey),requireNotNull(myDilithiumPrivateKey),card,text.toByteArray(Charsets.UTF_8))
                store.ledger.admit(packet,text,null,now).also{showRelay(store,now)}
            }}.getOrDefault(false)
            withContext(Dispatchers.Main){done(ok)}
        }
    }
    private fun receiveRelay(encoded:String,secret:String):Boolean=synchronized(relayLock){
        if(!relayRoom(secret)||encoded.length>RelayPacket.MAX_PACKET*2)return@synchronized false
        val now=System.currentTimeMillis();val store=relay(secret,now)
        val p=RelayPacket.parse(Base64.decode(encoded,Base64.NO_WRAP),store.room,now)
        if(store.ledger.contains(p,now))return@synchronized true
        if(p.from==myNodeId)return@synchronized false
        val result=if(p.kind==RelayPacket.DATA&&p.to==myNodeId){
            val text=p.open(myNodeId,store.key).toString(Charsets.UTF_8)
            if(text.isBlank())return@synchronized false
            val ack=RelayPacket.ack(p,now,requireNotNull(myDilithiumPublicKey),requireNotNull(myDilithiumPrivateKey))
            store.ledger.admit(p,text,ack,now)
        }else store.ledger.admit(p,"",null,now)
        if(result)showRelay(store,now)
        result
    }
    private suspend fun relayDrainLoop(){
        while(currentCoroutineContext().isActive){
            try{
                val secret=globalKnowledge.masterSovereignSecret.value
                if(relayRoom(secret)){
                    val packet=synchronized(relayLock){
                        val now=System.currentTimeMillis();val store=relay(secret,now)
                        val card=store.ledger.card(myNodeId,now)
                        if(card==null||now-card.created>900000L){
                            val fresh=RelayPacket.card(store.room,now,requireNotNull(myDilithiumPublicKey),requireNotNull(myDilithiumPrivateKey),store.key.publicKey)
                            store.ledger.admit(fresh,"",null,now)
                        }
                        showRelay(store,now)
                        if(nearby.status.value.ready)store.ledger.next(now) else null
                    }
                    if(packet!=null)nearbySendLock.withLock{
                        if(relayRoom(secret))reliableSend("P75_RELAY|"+Base64.encodeToString(packet.encoded(),Base64.NO_WRAP),secret,NearbyRoute.AUTO_LOCAL)
                    }
                }else {_relayQueued.value=0;_relayExhausted.value=0;_relayContacts.value=emptyList()}
                delay(5000)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){delay(10000)}
        }
    }
    private val nearbySendLock = kotlinx.coroutines.sync.Mutex()
    private val liveVoicePending = java.util.concurrent.atomic.AtomicInteger(0)


    private lateinit var myNodeId: String

    private var networkKyberPriv: MLKEMPrivateKeyParameters? = null
    private var networkKyberPub: MLKEMPublicKeyParameters? = null

    private var myDilithiumPrivateKey: DilithiumPrivateKeyParameters? = null
    private var myDilithiumPublicKey: DilithiumPublicKeyParameters? = null
    private val peerPublicKeys = ConcurrentHashMap<String, DilithiumPublicKeyParameters>()
    private data class IndividualPeer(val publicKey:ByteArray,val sender:IndividualRatchet.Sender)
    private val individualPeers=ConcurrentHashMap<String,IndividualPeer>()
    private val individualLock=Any()
    private var individualKey:org.bouncycastle.crypto.AsymmetricCipherKeyPair?=null
    private var individualReceiver:IndividualRatchet.Receiver?=null
    private fun ensureIndividualKey():org.bouncycastle.crypto.AsymmetricCipherKeyPair=synchronized(individualLock){
        individualKey ?: IndividualRatchet.generate().also{
            individualKey=it;individualReceiver=IndividualRatchet.Receiver(myNodeId,it.getPrivate() as MLKEMPrivateKeyParameters)
        }
    }
    private fun clearIndividual(){synchronized(individualLock){
        individualPeers.values.forEach{it.sender.clear()};individualPeers.clear()
        individualReceiver?.clear();individualReceiver=null;individualKey=null
    }}
    fun individualAvailable(peer:String)=individualPeers.containsKey(peer)
    private fun advertiseIndividual(secret:String){
        if(!isGhostModeActive||nearby.status.value.route!=NearbyRoute.ORIGINAL||secret.length<4||secret!=globalKnowledge.masterSovereignSecret.value)return
        val pk=(ensureIndividualKey().getPublic() as MLKEMPublicKeyParameters).encoded
        val enc=encrypt("P6_KEY|"+Base64.encodeToString(pk,Base64.NO_WRAP),secret)
        if(enc!="ERROR_ENCRYPTING")p2pEngine.get().broadcastMessage(enc)
    }
    suspend fun sendIndividualSignal(peer:String,json:String):Boolean=withContext(Dispatchers.IO){
        try{
            val secret=globalKnowledge.masterSovereignSecret.value
            val sender=individualPeers[peer]?.sender ?:return@withContext false
            if(!isGhostModeActive||nearby.status.value.route!=NearbyRoute.ORIGINAL||secret.length<4||json.length>28000)return@withContext false
            val buffer=java.io.ByteArrayOutputStream()
            java.util.zip.GZIPOutputStream(buffer).use{it.write(json.toByteArray(Charsets.UTF_8))}
            val enc=encrypt("P6_CALL|$peer|"+Base64.encodeToString(sender.seal(buffer.toByteArray()),Base64.NO_WRAP),secret)
            if(enc=="ERROR_ENCRYPTING")false else {p2pEngine.get().broadcastMessage(enc);true}
        }catch(_:Exception){false}
    }
    fun sendIndividualText(text:String,peer:String,secret:String,done:(Boolean)->Unit){
        scope.launch {
            val ok=try{
                val sender=individualPeers[peer]?.sender
                if(!isGhostModeActive||nearby.status.value.route!=NearbyRoute.ORIGINAL||secret!=globalKnowledge.masterSovereignSecret.value||sender==null)false
                else {
                    val sealed=sender.seal(text.toByteArray(Charsets.UTF_8))
                    val enc=encrypt("P6_MSG|$peer|"+Base64.encodeToString(sealed,Base64.NO_WRAP),secret)
                    if(enc=="ERROR_ENCRYPTING")false else {
                        p2pEngine.get().broadcastMessage(enc)
                        globalKnowledge.logEvent("MESH_SEND",text,2,peer,myNodeId);true
                    }
                }
            }catch(_:Exception){false}
            withContext(Dispatchers.Main){done(ok)}
        }
    }

    private val fileTransferBuffer = ConcurrentHashMap<String, MutableMap<Int, ByteArray>>()
    private val voiceTransferBuffer = ConcurrentHashMap<String, MutableMap<Int, ByteArray>>()
    private val random = SecureRandom()

    companion object {
        private const val HEARTBEAT_PREFIX = "WKS_STAT|"
        private const val PROTOCOL_MAGIC = 0x53.toByte()
        private const val MSG_NOTIF_CHANNEL = "SOVEREIGN_MSG_ALERTS"
        private const val STABLE_PADDING_SIZE = 8192
        private const val CHUNK_SIZE = 1024
    }

    enum class MessageSource { LOCAL_MESH, SATELLITE, GRID_MQTT }

    init {
        Security.removeProvider("BC")
        Security.addProvider(BouncyCastleProvider())
        loadIdentity()
        scope.launch { runCatching { ntnStore.received(System.currentTimeMillis()).forEach { globalKnowledge.logEvent("DECRYPTOR",it.text,5,it.target,it.sender) } } }
        scope.launch { ntnDrainLoop() }
        scope.launch { relayDrainLoop() }
        scope.launch {
            for (item in incomingQueue) {
                if (!isGhostModeActive) {item.receipt?.complete(null);continue}
                if(item.batch!=null && NearbyFrames.reliable(item.batch)) {
                    val tag=runCatching { acceptNearbyBatch(item) }.getOrNull()
                    item.receipt?.complete(tag)
                } else {
                    for (packet in item.packets) {
                        if (!isGhostModeActive) break
                        unwrapSteganography(packet)?.let { handlePQ(it, item.senderIp) }
                    }
                    item.receipt?.complete(null)
                }
            }
        }
        createNotificationChannel()

        val currentSecret = globalKnowledge.activeSovereignSecret.value.trim()
        if (currentSecret.length >= 4) syncPQKeys(currentSecret)

        observeSecretChanges()
        scope.launch {
            var previous=globalKnowledge.masterSovereignSecret.value
            globalKnowledge.masterSovereignSecret.collect{next->
                if(next!=previous){clearIndividual();calls.get().hangup();previous=next}
            }
        }
        monitorSatelliteConstellation()

        globalKnowledge.updateShadowMesh(ShadowMeshStatus(0, "OMEGA-PQ-L5", false))
        starlinkMesh.get().setShadowMeshReference(this)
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
            .setContentTitle("OMEGA Packet Decrypted")
            .setContentText("Source: ${sender.take(8)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(System.currentTimeMillis().toInt(), notification) }
    }

    private fun loadIdentity() {
        val store = com.chemscanner.omniscient.security.SecretStore(context)
        val saved = store.getStrict("original_identity")
        if (saved != null) {
            val fields = saved.split("|")
            require(fields.size == 3)
            myNodeId = fields[0]
            val pub = DilithiumPublicKeyParameters(DilithiumParameters.dilithium5, Base64.decode(fields[1], Base64.NO_WRAP))
            myDilithiumPublicKey = pub
            myDilithiumPrivateKey = DilithiumPrivateKeyParameters(DilithiumParameters.dilithium5, Base64.decode(fields[2], Base64.NO_WRAP), pub)
        } else {
            val dilGen = DilithiumKeyPairGenerator()
            dilGen.init(DilithiumKeyGenerationParameters(random, DilithiumParameters.dilithium5))
            val pair = dilGen.generateKeyPair()
            val pub = pair.public as DilithiumPublicKeyParameters
            val priv = pair.private as DilithiumPrivateKeyParameters
            myNodeId = WireGuard.nodeId(pub.encoded)
            myDilithiumPublicKey = pub
            myDilithiumPrivateKey = priv
            store.put("original_identity", "$myNodeId|"+Base64.encodeToString(pub.encoded, Base64.NO_WRAP)+"|"+Base64.encodeToString(priv.encoded, Base64.NO_WRAP))
        }
        blockchainNotary.registerNodeIdentity(myNodeId, Base64.encodeToString(myDilithiumPublicKey!!.encoded, Base64.NO_WRAP))
    }

    fun getMyNodeId(): String = myNodeId

    fun activateShadowMesh(reason: String) {
        if (isGhostModeActive) return
        isGhostModeActive = true
        globalKnowledge.updateShadowMesh(ShadowMeshStatus(0, "OMEGA-PQ-L5", true))
        if(!isQueued(nearby.status.value.route))p2pEngine.get().startEngine()
        startIdentityHeartbeat()
        globalKnowledge.logEvent("SHADOW_MESH", "OMEGA Protocol Engaged: $reason", 5)
        scope.launch { delay(1500); broadcastMyIdentity() }
    }

    fun pauseLocalDiscovery(){p2pEngine.get().stopEngine();iotBridge.get().disableGrid()}
    fun resumeLocalDiscovery(){if(isGhostModeActive)p2pEngine.get().startEngine()}
    fun deactivateShadowMesh() {
        isGhostModeActive = false
        nearby.stop()
        voiceEngine.get().stopShadowVoiceLink()
        calls.get().hangup()
        lifiService.get().toggleOpticalLink(false)
        while (true) { val item=incomingQueue.tryReceive().getOrNull() ?: break; item.receipt?.complete(null) }
        synchronized(receiptCache){receiptCache.clear()}
        transferReceiver.clear()
        identityHeartbeatJob?.cancel()
        p2pEngine.get().stopEngine()
        globalKnowledge.updateShadowMesh(ShadowMeshStatus(0, "OFFLINE", false))
        peerPublicKeys.clear()
        clearIndividual()
        synchronized(relayLock){relayStore=null;_relayQueued.value=0;_relayExhausted.value=0;_relayContacts.value=emptyList()}
        authenticatedReplay.clear()
        globalKnowledge.logEvent("SECURITY", "OMEGA Disengaged - RAM Purged", 5)
    }

    private fun startIdentityHeartbeat() {
        identityHeartbeatJob?.cancel()
        identityHeartbeatJob = scope.launch {
            while (isGhostModeActive) {
                broadcastMyIdentity()
                delay(45000)
            }
        }
    }

    fun sendSovereignMessage(text: String, secret: String, useLiFi: Boolean = false, useHelios: Boolean = false, groupId: String? = null) {
        if (nearby.status.value.route != NearbyRoute.ORIGINAL || groupId!=null&&!groupId.startsWith("GRP_")) return
        scope.launch {
            if (nearby.status.value.route != NearbyRoute.ORIGINAL) return@launch
            delay(random.nextInt(250).toLong())

            val targetId = groupId ?: "GLOBAL"
            val payload = "G_MSG|$targetId|$text"
            val encrypted = encrypt(payload, secret)
            if (encrypted == "ERROR_ENCRYPTING") return@launch

            val msgHash = hashPayload(encrypted)
            messageDeduplicator.add(msgHash)

            iotBridge.get().publishSignal(iotBridge.get().getGroupTopic(groupId), encrypted)
            p2pEngine.get().broadcastMessage(encrypted)

            if (useLiFi) lifiService.get().transmitData(encrypted)
            globalKnowledge.logEvent("MESH_SEND", text, 2, targetId, myNodeId)
        }
    }

    private suspend fun reliableSend(payload:String,secret:String,route:NearbyRoute):Boolean {
        if(!isGhostModeActive || route==NearbyRoute.ORIGINAL || nearby.status.value.route!=route || secret.length<4)return false
        if(payload.startsWith("P75_RELAY|")&&!relayRoom(secret))return false
        val compact=isQueued(route)
        val identity=getIdentityPacket(secret,compact) ?: return false
        val message=encrypt(payload,secret,compact)
        if(message=="ERROR_ENCRYPTING")return false
        val batch=NearbyFrames.encodeReliable(identity.toByteArray(Charsets.UTF_8),message.toByteArray(Charsets.UTF_8))
        repeat(if(compact)1 else 2){
            if(!isGhostModeActive || nearby.status.value.route!=route)return false
            if(payload.startsWith("P75_RELAY|")&&!relayRoom(secret))return false
            val tag=nearby.send(route,batch,payload.startsWith("P75_RELAY|"))
            if(NearbyReceipt.matches(secret,batch,tag))return true
            delay(600)
        }
        return false
    }

    private fun acceptNearbyBatch(item:Incoming):ByteArray? {
        val batch=item.batch ?: return null
        val id=NearbyReceipt.id(batch)
        val now=android.os.SystemClock.elapsedRealtime()
        synchronized(receiptCache){
            receiptCache.entries.removeAll{ now-it.value.time>600000 }
            receiptCache[id]?.let{return it.tag.copyOf()}
        }
        val identity=unwrapSteganography(item.packets[0])?.let{handlePQ(it,null,nearbyRole=1)} ?: return null
        if(!isGhostModeActive)return null
        val data=unwrapSteganography(item.packets[1])?.let{handlePQ(it,null,identity,2)} ?: return null
        val tag=NearbyReceipt.tag(data.secret,batch)
        synchronized(receiptCache){
            if(receiptCache.size>=1024)receiptCache.remove(receiptCache.keys.first())
            receiptCache[id]=SavedReceipt(tag.copyOf(),now)
        }
        return tag
    }

    /** Enqueue is not a delivery receipt. Retried requests regenerate time-limited OMEGA envelopes
     * with the same signed message UUID; receiver durably deduplicates before responding. */
    fun enqueueNtnText(text:String,secret:String,groupId:String?,done:(Boolean)->Unit){
        val selectedRoute=nearby.status.value.route
        scope.launch{
            val ok=runCatching{
                val target=groupId?:"GLOBAL"
                isGhostModeActive&&isQueued(selectedRoute)&&nearby.status.value.route==selectedRoute&&ntnRoom()==(target to secret)&&
                    ntnStore.enqueue(target,secret,text,System.currentTimeMillis(),selectedRoute==NearbyRoute.AUTO_LOCAL)
            }.getOrDefault(false)
            withContext(Dispatchers.Main){done(ok)}
        }
    }
    private suspend fun ntnDrainLoop(){
        while(currentCoroutineContext().isActive){
            try{
                val (target,secret)=ntnRoom()
                val now=System.currentTimeMillis()
                val localList=ntnStore.pending(target,secret,now,true)
                val ntnList=ntnStore.pending(target,secret,now)
                _ntnQueued.value=ntnList.size
                _omniQueued.value=localList.size
                val route=nearby.status.value.route
                val local=route==NearbyRoute.AUTO_LOCAL
                val list=if(local)localList else ntnList
                if(isGhostModeActive&&isQueued(route)&&nearby.status.value.ready&&list.isNotEmpty()){
                    val e=list.first()
                    val sent=nearbySendLock.withLock{
                        if(ntnRoom()!=(target to secret))false else reliableSend("G_NTN|${e.target}|${e.id}|${e.text}",secret,route)
                    }
                    if(sent){
                        ntnStore.complete(e.id,System.currentTimeMillis(),local)
                        globalKnowledge.logEvent("MESH_SEND_ACK",e.text,2,e.target,myNodeId)
                        if(local)_omniQueued.value=(list.size-1).coerceAtLeast(0) else _ntnQueued.value=(list.size-1).coerceAtLeast(0)
                    }
                    delay(if(local){if(sent)1000L else 15000L}else 60000L)
                }else delay(3000)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){delay(10000)}
        }
    }

    fun sendNearbyText(text: String, secret: String, groupId: String?, route: NearbyRoute, done: (Boolean) -> Unit) {
        scope.launch {
            val sent = nearbySendLock.withLock {
                try {
                    if(groupId!=null&&!groupId.startsWith("GRP_"))return@withLock false
                    if(!reliableSend("G_MSG|${groupId ?: "GLOBAL"}|$text",secret,route))return@withLock false
                    globalKnowledge.logEvent("MESH_SEND_ACK", text, 2, groupId ?: "GLOBAL", myNodeId)
                    true
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            }
            withContext(Dispatchers.Main) { done(sent) }
        }
    }

    fun sendNearbyAttachment(uri:Uri?,file:File?,secret:String,groupId:String?,route:NearbyRoute,
        progress:(Float)->Unit,done:(Boolean)->Unit){
        scope.launch {
            val sent=nearbySendLock.withLock {
                try{
                    val bytes=(if(uri!=null)context.contentResolver.openInputStream(uri) else file?.inputStream())
                        ?.use{WireGuard.readLimited(it,WireGuard.MAX_FILE)} ?: return@withLock false
                    val name=if(uri!=null) {
                        val raw=context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
                            ?.use{if(it.moveToFirst())it.getString(0) else null}
                        runCatching{WireGuard.safeFilename(raw ?: "file.bin")}.getOrElse{"file.bin"}
                    } else "voice.m4a"
                    val kind=if(uri!=null)"FILE" else "VOICE"
                    val id=UUID.randomUUID().toString()
                    val hash=NearbyReceipt.id(bytes)
                    val count=NearbyTransfers.count(bytes.size)
                    for(i in 0 until count){
                        val payload=NearbyTransfers.chunk(groupId ?: "GLOBAL",id,kind,name,bytes,i,hash)
                        if(!reliableSend(payload,secret,route))return@withLock false
                        withContext(Dispatchers.Main){progress((i+1).toFloat()/count)}
                    }
                    globalKnowledge.logEvent("FILE_SEND","$kind sent: $name",2,groupId ?: "GLOBAL",myNodeId)
                    true
                }catch(e:CancellationException){throw e}
                catch(_:Exception){false}
            }
            withContext(Dispatchers.Main){done(sent)}
        }
    }

    private fun allowedTarget(target:String,secret:String):Boolean =
        ((target=="GLOBAL" || target==myNodeId) && secret==globalKnowledge.masterSovereignSecret.value) ||
            globalKnowledge.sovereignGroups.value.any{ it.groupId==target && it.sharedSecret==secret }

    private fun saveNearbyAttachment(kind:String,name:String,data:ByteArray,sender:String):Boolean {
        val dir=if(kind=="VOICE")context.cacheDir else File(context.getExternalFilesDir(null) ?: context.filesDir,"SovereignDownloads")
        if(!dir.exists() && !dir.mkdirs())return false
        val target=if(kind=="VOICE")File(dir,"last_voice_recv.m4a") else File(dir,"${UUID.randomUUID()}_$name")
        val temp=File.createTempFile("nearby-", ".part",dir)
        try{
            FileOutputStream(temp).use{it.write(data);it.fd.sync()}
            if(!temp.renameTo(target))return false
            globalKnowledge.logEvent(if(kind=="VOICE")"VOICE_RECV" else "FILE_RECV","Received: ${target.name}",5,"GLOBAL",sender)
            return true
        }finally{temp.delete()}
    }

    fun sendSovereignFile(uri: Uri, secret: String, groupId: String?, onProgress: (Float) -> Unit) {
        if (nearby.status.value.route != NearbyRoute.ORIGINAL || groupId!=null&&!groupId.startsWith("GRP_")) return
        scope.launch {
            if (nearby.status.value.route != NearbyRoute.ORIGINAL) return@launch
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { WireGuard.readLimited(it, WireGuard.MAX_FILE) } ?: return@launch
                val fileId = "FILE_${System.currentTimeMillis().hashCode()}"
                val displayName = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                val fileName = runCatching { WireGuard.safeFilename(displayName ?: "file.bin") }.getOrElse { "file_${System.currentTimeMillis()}.bin" }
                val totalChunks = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
                for (i in 0 until totalChunks) {
                    if (nearby.status.value.route != NearbyRoute.ORIGINAL) return@launch
                    val start = i * CHUNK_SIZE
                    val chunkData = bytes.sliceArray(start until minOf(start + CHUNK_SIZE, bytes.size))
                    val payload = "$fileId|$fileName|$i|$totalChunks|CHK|${Base64.encodeToString(chunkData, Base64.NO_WRAP)}"
                    val encrypted = encrypt("RAW_CHUNK:$payload", secret)
                    if (encrypted != "ERROR_ENCRYPTING") {
                        iotBridge.get().publishSignal(iotBridge.get().getGroupTopic(groupId), encrypted)
                        p2pEngine.get().broadcastMessage(encrypted)
                    }
                    onProgress((i + 1).toFloat() / totalChunks)
                }
            } catch (e: Exception) { Timber.e(e) }
        }
    }

    fun sendSovereignVoice(file: File, secret: String, groupId: String?) {
        if (nearby.status.value.route != NearbyRoute.ORIGINAL || groupId!=null&&!groupId.startsWith("GRP_")) return
        scope.launch {
            if (nearby.status.value.route != NearbyRoute.ORIGINAL) return@launch
            try {
                val bytes = file.inputStream().use { WireGuard.readLimited(it, WireGuard.MAX_FILE) }
                val voiceId = "VOICE_${System.currentTimeMillis().hashCode()}"
                val totalChunks = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
                for (i in 0 until totalChunks) {
                    if (nearby.status.value.route != NearbyRoute.ORIGINAL) return@launch
                    val start = i * CHUNK_SIZE
                    val chunkData = bytes.sliceArray(start until minOf(start + CHUNK_SIZE, bytes.size))
                    val payload = "$voiceId|voice.m4a|$i|$totalChunks|V_CHK|${Base64.encodeToString(chunkData, Base64.NO_WRAP)}"
                    val encrypted = encrypt("VOICE_FRAG:$payload", secret)
                    if (encrypted != "ERROR_ENCRYPTING") {
                        iotBridge.get().publishSignal(iotBridge.get().getGroupTopic(groupId), encrypted)
                        p2pEngine.get().broadcastMessage(encrypted)
                    }
                }
            } catch (e: Exception) { Timber.e(e) }
        }
    }

    fun sendVoiceStreamChunk(pcmChunk: ByteArray, secret: String, groupId: String?) {
        if (nearby.status.value.route != NearbyRoute.ORIGINAL || !isGhostModeActive ||
            pcmChunk.size !in 2..8192 || !voiceEngine.get().acceptsRoom(groupId?:"GLOBAL",secret)) return
        if(liveVoicePending.incrementAndGet()>4){liveVoicePending.decrementAndGet();return}
        scope.launch {
            try {
                if(nearby.status.value.route!=NearbyRoute.ORIGINAL||!voiceEngine.get().acceptsRoom(groupId?:"GLOBAL",secret))return@launch
                val payload = "V6_VOICE|${groupId ?: "GLOBAL"}|${Base64.encodeToString(pcmChunk, Base64.NO_WRAP)}"
                val encrypted = encrypt(payload, secret)
                if (encrypted != "ERROR_ENCRYPTING") {
                    iotBridge.get().publishSignal(iotBridge.get().getGroupTopic(groupId), encrypted)
                    p2pEngine.get().broadcastMessage(encrypted)
                }
            } catch (e: Exception) { Timber.e(e) } finally {liveVoicePending.decrementAndGet()}
        }
    }

    fun playLastVoice() = voiceEngine.get().playLastVoice()

    fun decryptAndHandle(payload: String, source: MessageSource = MessageSource.LOCAL_MESH, senderIp: String? = null) {
        if (payload.toByteArray(Charsets.UTF_8).size !in 1..WireGuard.MAX_FRAME) return
        if (isGhostModeActive) incomingQueue.trySend(Incoming(listOf(payload), senderIp))
    }

    private fun handlePQ(payload: String, senderIp: String? = null, expected:Accepted?=null, nearbyRole:Int=0): Accepted? {
            try {
                val raw = Base64.decode(payload, Base64.NO_WRAP)
                var p = 0
                val nLen = raw[p++].toInt() and 0xFF
                val sId = String(raw.copyOfRange(p, p + nLen), Charsets.UTF_8); p += nLen
                if (sId == myNodeId || expected!=null && expected.sender!=sId) return null

                val iv = raw.copyOfRange(p, p + 12); p += 12
                fun read(): ByteArray {
                    require(p + 4 <= raw.size)
                    val l = ((raw[p].toInt() and 0xFF) shl 24) or ((raw[p + 1].toInt() and 0xFF) shl 16) or
                            ((raw[p + 2].toInt() and 0xFF) shl 8) or (raw[p + 3].toInt() and 0xFF)
                    p += 4; require(l in 0..WireGuard.MAX_FRAME && l <= raw.size - p); return raw.copyOfRange(p, p + l).also { p += it.size }
                }
                val aesCT = read(); val kyberCT = read(); val sig = read()
                require(p == raw.size && nLen in 1..64 && kyberCT.size == 1568 && sig.size == 4627)

                val secrets = LinkedHashSet<String>().apply {
                    add(globalKnowledge.activeSovereignSecret.value.trim())
                    add(globalKnowledge.masterSovereignSecret.value.trim())
                    addAll(globalKnowledge.sovereignGroups.value.map { it.sharedSecret })
                    // No public default secret.
                }

                for (s in secrets) {
                    if (s.length < 4 || expected!=null && expected.secret!=s) continue
                    if (decryptFinal(aesCT, iv, s, sId, sig, kyberCT,nearbyRole)) {
                        if (senderIp != null) p2pEngine.get().updatePeerActivity(sId, senderIp)
                        return Accepted(sId,s)
                    }
                }
            } catch (ignored: Exception) { }
        return null
    }

    private fun decryptFinal(shuffledData: ByteArray, iv: ByteArray, secret: String, senderId: String, sig: ByteArray, kyberCT: ByteArray, nearbyRole:Int=0): Boolean {
        val sovereignTime = globalKnowledge.getSovereignTime()
        val offsets = listOf(0L, 300000L, -300000L, 600000L, -600000L)

        for (off in offsets) {
            try {
                val salt = calculateSaltForWindow((sovereignTime + off) / 300000)
                val derivedKey = deriveOMEGAKey(secret, salt, iv)

                // DERIVE SHUFFLE ENTROPY FROM SECRET KEY
                val shuffleEntropy = MessageDigest.getInstance("SHA-256").digest(derivedKey.encoded)
                val unshuffled = applyRomanianShuffler(shuffledData, shuffleEntropy, true)

                // VERIFY SIGNATURE ON UNSHUFFLED DATA
                val pubKey = peerPublicKeys[senderId]
                if (pubKey != null) {
                    val verifier = DilithiumSigner().apply { init(false, pubKey) }
                    if (!verifier.verifySignature(unshuffled, sig)) continue
                }

                // REVERSE PQ-XOR LAYER
                var currentData = unshuffled.copyOf()
                if (kyberCT.isNotEmpty()) {
                    try {
                        val privKey = deriveKyberPrivateKey(secret)
                        val pqS = MLKEMExtractor(privKey).extractSecret(kyberCT)
                        for (i in currentData.indices) currentData[i] = (currentData[i].toInt() xor (pqS[i % pqS.size].toInt())).toByte()
                    } catch (e: Exception) { continue }
                }

                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, derivedKey, GCMParameterSpec(128, iv))
                }
                val res = removeSecurityPadding(cipher.doFinal(currentData))
                if (res[0] != PROTOCOL_MAGIC) continue

                val rawMsg = String(res.copyOfRange(1, res.size), Charsets.UTF_8)
                val ts = rawMsg.substringAfter("[").substringBefore("]").toLongOrNull() ?: continue
                if (kotlin.math.abs(ts - System.currentTimeMillis()) > 600000L) continue
                """\[(\d+)]""".toRegex().find(rawMsg)?.let { match ->
                    // Peer timestamps must not alter the local clock offset.
                }

                val msg = rawMsg.substringAfter("] ")
                if(nearbyRole==1 && !msg.startsWith(HEARTBEAT_PREFIX))return false
                if(nearbyRole==2 && !(msg.startsWith("G_MSG|") || msg.startsWith("N5_CHUNK|") || msg.startsWith("G_NTN|") || msg.startsWith("P75_RELAY|")))return false
                // Bootstrap identity only from a correctly signed encrypted heartbeat.
                if (pubKey == null) {
                    if (!msg.startsWith(HEARTBEAT_PREFIX)) continue
                    val identity = msg.substringAfter(HEARTBEAT_PREFIX).split("|", limit = 3)
                    if (identity.size != 2 || identity[0] != senderId) continue
                    val candidate = DilithiumPublicKeyParameters(DilithiumParameters.dilithium5, Base64.decode(identity[1], Base64.NO_WRAP))
                    if (WireGuard.nodeId(candidate.encoded) != senderId) continue
                    val verifier = DilithiumSigner().apply { init(false, candidate) }
                    if (!verifier.verifySignature(unshuffled, sig)) continue
                }
                if (!authenticatedReplay.accept(hashPayload(Base64.encodeToString(sig, Base64.NO_WRAP)), System.currentTimeMillis()))
                    return nearbyRole==1 && pubKey!=null
                when {
                    msg.startsWith(HEARTBEAT_PREFIX) -> {
                        handleIdentityPulse(msg, senderId)
                        if(nearbyRole==1 && !peerPublicKeys.containsKey(senderId))return false
                    }
                    msg.startsWith("N5_CHUNK|") -> {
                        if(nearbyRole!=2 || !allowedTarget(msg.split("|",limit=3).getOrElse(1){""},secret))return false
                        if(!transferReceiver.accept(senderId,msg,android.os.SystemClock.elapsedRealtime()){kind,name,data ->
                            saveNearbyAttachment(kind,name,data,senderId)
                        })return false
                    }
                    msg.startsWith("P75_RELAY|") -> {
                        if(nearbyRole!=2||!receiveRelay(msg.substringAfter("|"),secret))return false
                    }
                    msg.startsWith("G_NTN|") -> {
                        if(nearbyRole!=2)return false
                        val parts=msg.split("|",limit=4)
                        if(parts.size!=4||!allowedTarget(parts[1],secret))return false
                        when(ntnStore.accept(parts[2],senderId,parts[1],secret,parts[3],System.currentTimeMillis())){
                            0->return false
                            1->{globalKnowledge.logEvent("DECRYPTOR",parts[3],5,parts[1],senderId);sendIncomingNotification(senderId,parts[3])}
                        }
                    }
                    msg.startsWith("G_MSG|") -> {
                        val parts = msg.split("|", limit = 3)
                        if (parts.size >= 3 && ((parts[1] == "GLOBAL" || parts[1] == myNodeId) && secret == globalKnowledge.masterSovereignSecret.value || globalKnowledge.sovereignGroups.value.any { it.groupId == parts[1] && it.sharedSecret == secret })) {
                            globalKnowledge.logEvent("DECRYPTOR", if(parts[1]==myNodeId)"[Legacy group-readable] "+parts[2] else parts[2], 5, parts[1], senderId)
                            sendIncomingNotification(senderId, parts[2])
                        } else if(nearbyRole==2)return false
                    }
                    msg.startsWith("P6_KEY|") -> {
                        if(pubKey==null||secret!=globalKnowledge.masterSovereignSecret.value||nearbyRole!=0)return false
                        val pk=Base64.decode(msg.substringAfter("|"),Base64.NO_WRAP)
                        if(pk.size!=IndividualRatchet.KEY_BYTES)return false
                        synchronized(individualLock){
                            val prior=individualPeers[senderId]
                            if(prior==null||!prior.publicKey.contentEquals(pk)){
                                prior?.sender?.clear()
                                individualPeers[senderId]=IndividualPeer(pk,IndividualRatchet.Sender(myNodeId,senderId,pk))
                            }
                        }
                    }
                    msg.startsWith("P6_MSG|") || msg.startsWith("P6_CALL|") -> {
                        if(nearby.status.value.route!=NearbyRoute.ORIGINAL||pubKey==null||secret!=globalKnowledge.masterSovereignSecret.value||nearbyRole!=0)return false
                        val parts=msg.split("|",limit=3)
                        if(parts.size!=3||parts[1]!=myNodeId)return false
                        val plain=synchronized(individualLock){individualReceiver?.open(senderId,Base64.decode(parts[2],Base64.NO_WRAP),System.currentTimeMillis())} ?:return false
                        if(msg.startsWith("P6_CALL|")){
                            val json=java.util.zip.GZIPInputStream(plain.inputStream()).use{WireGuard.readLimited(it,32000)}.toString(Charsets.UTF_8)
                            calls.get().receive(senderId,json)
                        }else{
                            val text=plain.toString(Charsets.UTF_8)
                            globalKnowledge.logEvent("DECRYPTOR",text,5,myNodeId,senderId)
                            sendIncomingNotification(senderId,text)
                        }
                    }
                    msg.startsWith("RAW_CHUNK:") -> handleFileChunk(msg.substringAfter("RAW_CHUNK:"), senderId)
                    msg.startsWith("VOICE_FRAG:") -> handleVoiceChunk(msg.substringAfter("VOICE_FRAG:"), senderId)
                    msg.startsWith("V6_VOICE|") -> {
                        val parts=msg.split("|",limit=3)
                        if(parts.size!=3||!allowedTarget(parts[1],secret)||!voiceEngine.get().acceptsRoom(parts[1],secret))return false
                        handleVoiceLive(parts[2],senderId)
                    }
                    msg.startsWith("VOICE_CHUNK|") -> return false // historical unscoped live PCM must not auto-play
                    else -> {
                        globalKnowledge.logEvent("DECRYPTOR", msg, 5, "GLOBAL", senderId)
                        sendIncomingNotification(senderId, msg)
                    }
                }
                return true
            } catch (ignored: Exception) { }
        }
        return false
    }

    @Synchronized private fun handleFileChunk(chunkInfo: String, senderId: String) {
        try {
            val parts = chunkInfo.split("|")
            val fileId = senderId + ":" + parts[0]; val fileName = WireGuard.safeFilename(parts[1]); val index = parts[2].toInt()
            val total = parts[3].toInt(); val data = Base64.decode(parts[5], Base64.NO_WRAP)
            require(total in 1..4096 && index in 0 until total && data.size in 1..1024)
            if (fileTransferBuffer.size >= 4 && !fileTransferBuffer.containsKey(fileId)) return
            val chunks = fileTransferBuffer.getOrPut(fileId) { mutableMapOf() }
            chunks[index] = data
            if (chunks.size == total) {
                val downloadsDir = File(context.getExternalFilesDir(null), "SovereignDownloads").apply { mkdirs() }
                val target = File(downloadsDir, fileName)
                if (!target.createNewFile()) { fileTransferBuffer.remove(fileId); return }
                FileOutputStream(target).use { out -> for (i in 0 until total) out.write(chunks[i]!!) }
                globalKnowledge.logEvent("FILE_RECV", "File assembled: $fileName", 5)
                fileTransferBuffer.remove(fileId)
            }
        } catch (ignored: Exception) { }
    }

    @Synchronized private fun handleVoiceChunk(chunkInfo: String, senderId: String) {
        try {
            val parts = chunkInfo.split("|")
            val voiceId = senderId + ":" + parts[0]; val index = parts[2].toInt()
            val total = parts[3].toInt(); val data = Base64.decode(parts[5], Base64.NO_WRAP)
            require(total in 1..4096 && index in 0 until total && data.size in 1..1024)
            if (voiceTransferBuffer.size >= 4 && !voiceTransferBuffer.containsKey(voiceId)) return
            val chunks = voiceTransferBuffer.getOrPut(voiceId) { mutableMapOf() }
            chunks[index] = data
            if (chunks.size == total) {
                val voiceFile = File(context.cacheDir, "last_voice_recv.m4a")
                FileOutputStream(voiceFile).use { out -> for (i in 0 until total) out.write(chunks[i]!!) }
                globalKnowledge.logEvent("VOICE_RECV", "Voice message assembed", 5)
                voiceTransferBuffer.remove(voiceId)
            }
        } catch (ignored: Exception) { }
    }

    private fun handleVoiceLive(encoded: String, senderId: String) {
        try {
            val pcmData = Base64.decode(encoded, Base64.NO_WRAP)
            voiceEngine.get().receiveVoiceStreamChunk(senderId, pcmData)
        } catch (ignored: Exception) {}
    }

    private fun handleIdentityPulse(payload: String, senderId: String) {
        try {
            val parts = payload.substringAfter(HEARTBEAT_PREFIX).split("|")
            val nodeId = parts[0]
            val pubKeyBase64 = parts[1]
            val pubKeyBytes = Base64.decode(pubKeyBase64, Base64.NO_WRAP)
            if (nodeId != senderId || peerPublicKeys.size >= 128 && !peerPublicKeys.containsKey(nodeId)) return
            val candidate = DilithiumPublicKeyParameters(DilithiumParameters.dilithium5, pubKeyBytes)
            if (WireGuard.nodeId(candidate.encoded) != nodeId) return
            val prior = peerPublicKeys.putIfAbsent(nodeId, candidate)
            if (prior != null && !prior.encoded.contentEquals(candidate.encoded)) return
            if (prior == null && isGhostModeActive) broadcastMyIdentity()
            blockchainNotary.registerNodeIdentity(nodeId, pubKeyBase64)
        } catch (ignored: Exception) {}
    }

    fun getIdentityPacket(s: String = globalKnowledge.activeSovereignSecret.value, compact:Boolean=false): String? {
        if (s.length < 4) return null
        return if (myDilithiumPublicKey != null) {
            val enc = encrypt("$HEARTBEAT_PREFIX$myNodeId|${Base64.encodeToString(myDilithiumPublicKey!!.encoded, Base64.NO_WRAP)}", s,compact)
            if (enc == "ERROR_ENCRYPTING") null else enc
        } else null
    }

    fun broadcastMyIdentity() {
        if (nearby.status.value.route != NearbyRoute.ORIGINAL) return
        scope.launch {
            if (nearby.status.value.route != NearbyRoute.ORIGINAL) return@launch
            getIdentityPacket()?.let { enc ->
                iotBridge.get().publishSignal(iotBridge.get().getGroupTopic(groupId = null), enc)
                p2pEngine.get().broadcastMessage(enc)
                advertiseIndividual(globalKnowledge.masterSovereignSecret.value)
            }
        }
    }

    fun encrypt(payload: String, secret: String, compact:Boolean=false): String {
        if (secret.length < 4) return "ERROR_ENCRYPTING"
        return try {
            val sovereignTime = globalKnowledge.getSovereignTime()
            val salt = calculateSaltForWindow(sovereignTime / 300000)
            val iv = ByteArray(12).apply { random.nextBytes(this) }

            val derivedKey = deriveOMEGAKey(secret, salt, iv)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, derivedKey, GCMParameterSpec(128, iv))
            }
            val rawPacket = byteArrayOf(PROTOCOL_MAGIC) + "[$sovereignTime] $payload".toByteArray(Charsets.UTF_8)
            val aesData = cipher.doFinal(if(compact)OriginalOmegaCodec.pad(rawPacket,1024,random) else applySecurityPadding(rawPacket))

            val currentPub = deriveKyberPublicKey(secret)
            val encapsulation: ByteArray = if (currentPub != null) {
                val encapsulated = MLKEMGenerator(random).generateEncapsulated(currentPub)
                val pqS = encapsulated.secret
                for (i in aesData.indices) aesData[i] = (aesData[i].toInt() xor (pqS[i % pqS.size].toInt())).toByte()
                encapsulated.encapsulation
            } else ByteArray(0)

            // SIGN PQ-XORed DATA
            val sig = DilithiumSigner().apply { init(true, myDilithiumPrivateKey) }.generateSignature(aesData)

            // ENCRYPT SHUFFLE ENTROPY FROM DERIVED KEY
            val shuffleEntropy = MessageDigest.getInstance("SHA-256").digest(derivedKey.encoded)
            val shuffled = applyRomanianShuffler(aesData, shuffleEntropy, false)

            val out = mutableListOf<Byte>()
            val nB = myNodeId.toByteArray(); out.add(nB.size.toByte()); out.addAll(nB.toList()); out.addAll(iv.toList())
            fun write(b: ByteArray) { out.add((b.size shr 24).toByte()); out.add((b.size shr 16).toByte()); out.add((b.size shr 8).toByte()); out.add(b.size.toByte()); out.addAll(b.toList()) }
            write(shuffled); write(encapsulation); write(sig)
            wrapInSteganography(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        } catch (e: Exception) { "ERROR_ENCRYPTING" }
    }

    private fun wrapInSteganography(d: String) = JSONObject().apply { put("type", "metric"); put("payload", d); put("ts", System.currentTimeMillis()) }.toString()
    private fun unwrapSteganography(p: String): String? = try { JSONObject(p).getString("payload") } catch (ignored: Exception) { null }
    private fun hashPayload(p: String) = MessageDigest.getInstance("SHA-256").digest(p.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun deriveOMEGAKey(secret: String, salt: String, iv: ByteArray): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-512")
        digest.update(secret.toByteArray())
        digest.update(salt.toByteArray())
        digest.update(iv)
        return SecretKeySpec(digest.digest().copyOf(32), "AES")
    }

    private fun calculateSaltForWindow(w: Long) = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest("OMEGA_PHANTOM_SEED_$w".toByteArray()), Base64.NO_WRAP).take(16)

    internal fun applyRomanianShuffler(d: ByteArray, entropy: ByteArray, inv: Boolean): ByteArray =
        OriginalOmegaCodec.shuffle(d, entropy, inv)

    private fun applySecurityPadding(d: ByteArray) = OriginalOmegaCodec.pad(d, STABLE_PADDING_SIZE, random)

    private fun removeSecurityPadding(p: ByteArray) = OriginalOmegaCodec.unpad(p)

    private fun monitorSatelliteConstellation() = scope.launch { while (isActive) { if (globalKnowledge.orbits.value.isNotEmpty() && globalKnowledge.orbits.value.map { it.altitude }.average() < 450.0) globalKnowledge.logEvent("SATCOM", "Low elevation", 3); delay(45000) } }
    private fun observeSecretChanges() = scope.launch { globalKnowledge.activeSovereignSecret.collect { if (it.trim().length >= 4) { syncPQKeys(it.trim()); if (isGhostModeActive) broadcastMyIdentity() } } }

    private fun syncPQKeys(secret: String) {
        try {
            val seed = MessageDigest.getInstance("SHA-512").digest(secret.toByteArray())
            val gen = MLKEMKeyPairGenerator().apply { init(MLKEMKeyGenerationParameters(DeterministicRandom(seed), MLKEMParameters.ml_kem_1024)) }
            val pair = gen.generateKeyPair()
            networkKyberPub = pair.public as MLKEMPublicKeyParameters
            networkKyberPriv = pair.private as MLKEMPrivateKeyParameters
        } catch (ignored: Exception) {}
    }

    private fun deriveKyberPrivateKey(secret: String): MLKEMPrivateKeyParameters {
        val seed = MessageDigest.getInstance("SHA-512").digest(secret.toByteArray())
        val gen = MLKEMKeyPairGenerator().apply { init(MLKEMKeyGenerationParameters(DeterministicRandom(seed), MLKEMParameters.ml_kem_1024)) }
        return gen.generateKeyPair().private as MLKEMPrivateKeyParameters
    }

    private fun deriveKyberPublicKey(secret: String): MLKEMPublicKeyParameters {
        val seed = MessageDigest.getInstance("SHA-512").digest(secret.toByteArray())
        val gen = MLKEMKeyPairGenerator().apply { init(MLKEMKeyGenerationParameters(DeterministicRandom(seed), MLKEMParameters.ml_kem_1024)) }
        return gen.generateKeyPair().public as MLKEMPublicKeyParameters
    }

    private fun DeterministicRandom(seed: ByteArray) : SecureRandom {
        return object : SecureRandom() {
            private val digest = MessageDigest.getInstance("SHA-512")
            private var buffer = ByteArray(0); private var pos = 0; private var counter = 0
            private val seedData = seed.copyOf()
            override fun nextBytes(bytes: ByteArray) {
                for (i in bytes.indices) {
                    if (pos >= buffer.size) { digest.update(seedData); digest.update(counter.toString().toByteArray()); buffer = digest.digest(); counter++; pos = 0 }
                    bytes[i] = buffer[pos]; pos++
                }
            }
        }
    }
}
