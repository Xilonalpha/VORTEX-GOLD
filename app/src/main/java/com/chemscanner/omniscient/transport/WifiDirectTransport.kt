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
                    stopConnection(); state("Enable Wi-Fi",false)
                }
            }
        }
    }
    override fun start() {
        require(context.packageManager.hasSystemFeature("android.hardware.wifi.direct") && manager != null)
        val mgr = requireNotNull(manager)
        val ch = requireNotNull(mgr.initialize(context,Looper.getMainLooper()) { stopConnection();state("Wi-Fi Direct channel lost",false) })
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
        mgr.clearLocalServices(ch,action({
            mgr.addLocalService(ch,WifiP2pDnsSdServiceInfo.newInstance(instance,SERVICE_TYPE,mapOf("protocol" to "R04","port" to PORT.toString())),action({
                mgr.clearServiceRequests(ch,action({
                    mgr.addServiceRequest(ch,WifiP2pDnsSdServiceRequest.newInstance(SERVICE_TYPE),action({
                        servicePublished=true
                        discovery=scope.launch {
                            while(isActive) {
                                if(!connecting && endpoint==null) mgr.discoverServices(ch,action({state("Discovering nearby VORTEX",false)}))
                                delay(18000)
                            }
                        }
                    }))
                }))
            }))
        }))
    }
    override fun select(id:String) {
        val ch=channel ?: return
        if(closed || id !in peers || connecting || endpoint!=null) return
        chosen=id;connecting=true;state("Negotiating Wi-Fi Direct group",false)
        manager?.connect(ch,WifiP2pConfig().apply { deviceAddress=id; groupOwnerIntent=0 },
            action({}, { connecting=false;state("Connection failed: $it",false) }))
        scope.launch { delay(30000); if(connecting && endpoint==null) {connecting=false;manager?.cancelConnect(ch,action());state("Connection timed out",false)} }
    }
    private fun onConnectionInfoAvailable(info:WifiP2pInfo) {
        if (!servicePublished) return
        if(!info.groupFormed) {
            groupObserved=false
            if(endpoint!=null) {stopConnection();connecting=false;chosen=null;state("Group disconnected",false)}
            return
        }
        val host=info.groupOwnerAddress ?: return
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
                            ownSocket=s;socket=s;s.connect(InetSocketAddress(host,PORT),5000)
                        }
                        ownSocket=link
                        if(closed || !isActive) {link.close();return@withContext}
                        socket=link
                        link.soTimeout=45000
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
                finally {runCatching {ownSocket?.close()};if(socket===ownSocket)socket=null}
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
    override fun close() {
        val removeOwnGroup=groupObserved || connecting || chosen!=null
        closed=true;discovery?.cancel();stopConnection();scope.cancel()
        val ch=channel
        if(ch!=null) {
            runCatching {manager?.stopPeerDiscovery(ch,null)}
            runCatching {manager?.clearServiceRequests(ch,null)}
            runCatching {manager?.clearLocalServices(ch,null)}
            runCatching {manager?.cancelConnect(ch,null)}
            if(removeOwnGroup) runCatching {manager?.removeGroup(ch,null)}
            if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) runCatching {ch.close()}
        }
        if(receiverRegistered)runCatching{context.unregisterReceiver(receiver)}
        channel=null
    }
    companion object { const val SERVICE_TYPE="_sovereignmesh._tcp";const val PORT=8888 }
}
