package com.chemscanner.omniscient.transport

import android.annotation.SuppressLint
import android.content.*
import android.net.wifi.p2p.*
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Looper
import android.os.Build
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.security.NearbyFrames
import com.chemscanner.omniscient.security.WireGuard
import kotlinx.coroutines.*
import java.io.*
import java.net.*
import java.util.UUID

/**
 * Recovered src.zip WifiDirectTransport: DNS-SD, owner negotiation, TCP port 8888.
 * R04: user chooses a discovered service, actual owner address, one duplex socket,
 * bounded ciphertext batches, no IP guessing or unauthenticated retransmission.
 */
@SuppressLint("MissingPermission")
class WifiDirectTransport(
    private val context: Context,
    private val report: (NearbyStatus) -> Unit,
    private val incoming: suspend (ByteArray) -> ByteArray?
): NearbyAdapter {
    private val manager = context.getSystemService(WifiP2pManager::class.java)
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var channel: WifiP2pManager.Channel? = null
    private val peers = linkedMapOf<String, NearbyPeer>()
    private var chosen: String? = null
    private var receiverRegistered = false
    @Volatile private var closed = false
    @Volatile private var socket: Socket? = null
    @Volatile private var listener: ServerSocket? = null
    private var connection: Job? = null
    private var endpoint: String? = null
    private var connecting = false
    private var servicePublished = false
    private var groupObserved = false
    private var discovery: Job? = null
    private var negotiation: Job? = null
    private val cleanupDone = CompletableDeferred<Unit>()
    private var radioEnabled = true
    private suspend fun call(name:String, operation:(WifiP2pManager.ActionListener)->Unit):Int {
        var reason = WifiP2pManager.ERROR
        for(attempt in 0..4){
            if(closed)return WifiP2pManager.ERROR
            val result=CompletableDeferred<Int>()
            try{operation(object:WifiP2pManager.ActionListener{
                override fun onSuccess(){result.complete(-1)}
                override fun onFailure(code:Int){result.complete(code)}
            })}catch(e:Exception){state("$name: ${e.javaClass.simpleName}",false);return WifiP2pManager.ERROR}
            reason=withTimeoutOrNull(4000){result.await()} ?: WifiP2pManager.ERROR
            if(reason==-1)return -1
            val retry=RadioRetry.delayMillis(reason,WifiP2pManager.BUSY,attempt)
            if(retry<0)return reason
            state("$name: Wi-Fi busy; retry ${attempt+1}/4",false)
            delay(retry)
        }
        return reason
    }
    private fun explain(code:Int)=when(code){
        WifiP2pManager.BUSY -> "BUSY — Wi-Fi radio/group busy; retry or disconnect hotspot/other Direct group"
        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported"
        WifiP2pManager.NO_SERVICE_REQUESTS -> "No service request registered"
        else -> "Android error $code"
    }
    private val writeLock = Any()
    private data class Pending(val socket: Socket,val reply: CompletableDeferred<ByteArray>)
    private val pending = java.util.concurrent.atomic.AtomicReference<Pending?>()
    private val ackMagic = byteArrayOf(0x41,0x43,0x4b,0x35)

    private val instance = "VORTEX-"+UUID.randomUUID().toString().take(8)
    private fun state(detail: String, ready: Boolean = socket?.isConnected == true && socket?.isClosed == false) {
        if(!closed) report(NearbyStatus(NearbyRoute.WIFI_DIRECT,detail,peers.values.toList(),chosen,ready))
    }
    private fun action(ok: ()->Unit = {}, failed:(Int)->Unit = {state("Wi-Fi Direct error $it")}) =
        object: WifiP2pManager.ActionListener {
            override fun onSuccess(){ if(!closed) ok() }
            override fun onFailure(reason:Int){ if(!closed) failed(reason) }
        }
    private val receiver = object: BroadcastReceiver() {
        override fun onReceive(c:Context,i:Intent) {
            if(closed) return
            val ch = channel ?: return
            when(i.action) {
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> manager?.requestConnectionInfo(ch) { info -> if(!closed) onConnectionInfoAvailable(info) }
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> if(i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE,-1) != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                    radioEnabled=false;servicePublished=false;stopConnection(); state("Enable Wi-Fi",false)
                } else { radioEnabled=true; if(discovery?.isActive!=true) startDiscovery(ch) }
            }
        }
    }
    override fun start() {
        require(context.packageManager.hasSystemFeature("android.hardware.wifi.direct") && manager != null){"Wi-Fi Direct hardware unsupported"}
        val mgr = requireNotNull(manager)
        val ch = requireNotNull(mgr.initialize(context,Looper.getMainLooper()) { stopConnection();state("Wi-Fi Direct channel lost; select route again",false) }){"Wi-Fi Direct service unavailable"}
        channel=ch
        ContextCompat.registerReceiver(context,receiver,IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        },ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered=true
        mgr.setDnsSdResponseListeners(ch,{ name, type, device ->
            if(!closed && name.startsWith("VORTEX-") && type.startsWith(SERVICE_TYPE) && peers.size<32) {
                peers[device.deviceAddress]=NearbyPeer(device.deviceAddress,name)
                if(!connecting && endpoint==null) state("Select nearby VORTEX",false)
            }
        },{ _,_,_-> })
        startDiscovery(ch)
    }
    private fun startDiscovery(ch:WifiP2pManager.Channel) {
        if(closed || discovery?.isActive==true)return
        val mgr=manager ?:return
        discovery=scope.launch {
            while(isActive&&!closed){
                if(!radioEnabled || connecting || endpoint!=null){delay(1200);continue}
                if(!servicePublished){
                    state("Preparing Wi-Fi Direct",false)
                    val setup=listOf<Pair<String,(WifiP2pManager.ActionListener)->Unit>>(
                        "Stop discovery" to { cb -> mgr.stopPeerDiscovery(ch,cb) },
                        "Clear local services" to { cb -> mgr.clearLocalServices(ch,cb) },
                        "Publish service" to { cb -> mgr.addLocalService(ch,WifiP2pDnsSdServiceInfo.newInstance(instance,SERVICE_TYPE,mapOf("protocol" to "R04","port" to PORT.toString())),cb) },
                        "Clear service requests" to { cb -> mgr.clearServiceRequests(ch,cb) },
                        "Register service request" to { cb -> mgr.addServiceRequest(ch,WifiP2pDnsSdServiceRequest.newInstance(SERVICE_TYPE),cb) })
                    var ok=true
                    for((name,operation) in setup){
                        val code=call(name,operation)
                        // No running discovery is not fatal during initial setup.
                        if(code!=-1 && name!="Stop discovery"){state("$name: ${explain(code)}",false);ok=false;break}
                    }
                    if(!ok){delay(5000);continue}
                    servicePublished=true
                    mgr.requestConnectionInfo(ch){if(!closed)onConnectionInfoAvailable(it)}
                }
                val code=call("Service discovery"){mgr.discoverServices(ch,it)}
                if(code==-1){if(!connecting&&endpoint==null)state(if(peers.isEmpty())"Discovering nearby VORTEX" else "Select nearby VORTEX",false)}
                else {state("Discovery: ${explain(code)}",false);if(code==WifiP2pManager.NO_SERVICE_REQUESTS)servicePublished=false}
                delay(12000)
            }
        }
    }
    override fun select(id:String) {
        val ch=channel ?: return
        val mgr=manager ?: return
        if(closed || id !in peers || connecting || endpoint!=null)return
        chosen=id;connecting=true;state("Negotiating Wi-Fi Direct group",false)
        discovery?.cancel();discovery=null
        negotiation?.cancel()
        negotiation=scope.launch {
            try{
                call("Stop discovery"){mgr.stopPeerDiscovery(ch,it)}
                if(endpoint!=null||closed)return@launch
                val code=call("Connection"){mgr.connect(ch,WifiP2pConfig().apply { deviceAddress=id },it)}
                if(code!=-1){state("Connection: ${explain(code)}",false);return@launch}
                repeat(30){
                    if(endpoint!=null||closed)return@launch
                    mgr.requestConnectionInfo(ch){if(!closed)onConnectionInfoAvailable(it)}
                    delay(1000)
                }
                if(endpoint==null){call("Cancel connection"){mgr.cancelConnect(ch,it)};state("Connection timed out; select peer again",false)}
            }finally{
                connecting=false
                if(!closed)startDiscovery(ch)
            }
        }
    }
    private fun onConnectionInfoAvailable(info:WifiP2pInfo) {
        if (!servicePublished || closed) return
        if(!info.groupFormed) {
            groupObserved=false
            if(endpoint!=null) {stopConnection();connecting=false;chosen=null;state("Group disconnected",false)}
            return
        }
        val host=info.groupOwnerAddress ?: return
        val ch=channel ?: return
        manager?.requestGroupInfo(ch){group ->
            if(closed || group==null)return@requestGroupInfo
            val members=(group.clientList.map{it.deviceAddress}+listOfNotNull(group.owner?.deviceAddress)).toSet()
            if(members.none{it in peers}){
                if(!connecting && endpoint==null)state("Waiting for a discovered VORTEX group; disconnect other Direct groups",false)
                return@requestGroupInfo
            }
            if(chosen!=null && chosen !in members)return@requestGroupInfo
            attachGroup(info,host)
        }
    }
    private fun attachGroup(info:WifiP2pInfo,host:InetAddress){
        if(closed)return
        groupObserved=true
        val owner=info.isGroupOwner
        val key="$owner:${host.hostAddress}"
        if(endpoint==key && connection?.isActive==true) return
        stopConnection(); endpoint=key;connecting=false
        connection=scope.launch {
            while(isActive && !closed) {
                state("Wi-Fi Direct group; opening link",false)
                var ownSocket:Socket?=null
                try {
                    withContext(Dispatchers.IO) {
                        val link=if(owner) {
                            val server=ServerSocket().apply { reuseAddress=true;bind(InetSocketAddress(host,PORT));soTimeout=5000 }
                            if(!isActive || closed){server.close();return@withContext}
                            listener=server
                            try {server.accept()} finally {server.close();if(listener===server)listener=null}
                        } else Socket().also { s ->
                            ownSocket=s;s.connect(InetSocketAddress(host,PORT),5000)
                        }
                        ownSocket=link
                        if(closed || !isActive) {link.close();return@withContext}
                        socket=link
                        link.soTimeout=0
                        link.keepAlive=true
                        link.tcpNoDelay=true
                        withContext(Dispatchers.Main.immediate){state("Wi-Fi Direct TCP link (not authenticated)",true)}
                        val input=DataInputStream(BufferedInputStream(link.getInputStream()))
                        while(isActive && !closed && socket===link) {
                            val batch=WireGuard.readField(input,1,NearbyFrames.MAX_BATCH)
                            if(batch.size==20 && batch.copyOfRange(0,4).contentEquals(ackMagic)) {
                                pending.get()?.takeIf{it.socket===link}?.reply?.complete(batch.copyOfRange(4,20))
                            } else {
                                val receipt=incoming(batch)
                                if(receipt!=null && receipt.size==16 && NearbyFrames.reliable(batch)) write(link,ackMagic+receipt)
                            }
                        }
                    }
                } catch(e:CancellationException){throw e}
                catch(_:Exception){ }
                finally {runCatching {ownSocket?.close()};if(socket===ownSocket)socket=null;pending.get()?.takeIf{it.socket===ownSocket}?.reply?.complete(byteArrayOf())}
                state("Waiting for peer link",false);delay(1500)
            }
        }
    }
    private fun write(link:Socket,batch:ByteArray):Boolean {
        val watchdog=CoroutineScope(Dispatchers.IO).launch {delay(15000);runCatching {link.close()} }
        return try {
            synchronized(writeLock){
                val out=DataOutputStream(link.getOutputStream())
                require(batch.size in 1..NearbyFrames.MAX_BATCH)
                out.writeInt(batch.size);out.write(batch);out.flush()
            };true
        } catch(_:Exception){runCatching {link.close()};false}
        finally {watchdog.cancel()}
    }
    override suspend fun send(batch:ByteArray):ByteArray? = withContext(Dispatchers.IO) {
        val link=socket ?: return@withContext null
        val p=Pending(link,CompletableDeferred())
        if(!pending.compareAndSet(null,p))return@withContext null
        try {
            if(!write(link,batch))return@withContext null
            withTimeoutOrNull(20000){p.reply.await()}
        } finally {pending.compareAndSet(p,null)}
    }
    private fun stopConnection() {
        pending.getAndSet(null)?.reply?.complete(byteArrayOf())
        connection?.cancel();connection=null
        runCatching {listener?.close()};listener=null
        runCatching {socket?.close()};socket=null;endpoint=null
    }
    override suspend fun awaitClosed(){withTimeoutOrNull(13000){cleanupDone.await()}}
    override fun close() {
        if(closed)return
        val removeOwnGroup=groupObserved
        val cancelOwnNegotiation=connecting
        closed=true;discovery?.cancel();negotiation?.cancel();stopConnection();scope.cancel()
        val ch=channel
        if(receiverRegistered)runCatching{context.unregisterReceiver(receiver)}
        channel=null
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val mgr=manager
                if(ch!=null&&mgr!=null){
                    suspend fun finish(op:(WifiP2pManager.ActionListener)->Unit){
                        val done=CompletableDeferred<Unit>()
                        runCatching{op(object:WifiP2pManager.ActionListener{
                            override fun onSuccess(){done.complete(Unit)}
                            override fun onFailure(reason:Int){done.complete(Unit)}
                        })}.onFailure{done.complete(Unit)}
                        withTimeoutOrNull(1800){done.await()}
                    }
                    finish{mgr.stopPeerDiscovery(ch,it)}
                    if(cancelOwnNegotiation)finish{mgr.cancelConnect(ch,it)}
                    if(removeOwnGroup)finish{mgr.removeGroup(ch,it)}
                    finish{mgr.clearServiceRequests(ch,it)}
                    finish{mgr.clearLocalServices(ch,it)}
                    if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O_MR1)runCatching{ch.close()}
                }
            }finally{cleanupDone.complete(Unit)}
        }
    }
    companion object { const val SERVICE_TYPE="_sovereignmesh._tcp";const val PORT=8888 }
}
