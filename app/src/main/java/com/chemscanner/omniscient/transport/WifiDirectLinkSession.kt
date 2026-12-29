package com.chemscanner.omniscient.transport

import android.Manifest
import android.annotation.SuppressLint
import android.content.*
import android.content.pm.PackageManager
import android.net.wifi.p2p.*
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import android.os.Looper
import android.os.Handler
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.*
import java.net.*
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Foreground one-peer Wi-Fi P2P group. DNS-SD discovery only; selection is explicit.
 * No normal LAN listener, guessed group-owner address, relay or automatic fallback. */
@SuppressLint("MissingPermission")
class WifiDirectLinkSession(context: Context, root: ByteArray,
    private val onEnvelope: (String, (ByteArray?) -> Unit) -> Unit) {
    private val app = context.applicationContext
    private val key = root.clone()
    private val manager = app.getSystemService(WifiP2pManager::class.java)
    private var channel: WifiP2pManager.Channel? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = AtomicBoolean(false)
    private val opening = AtomicBoolean(false)
    private val sending = AtomicBoolean(false)
    private val found = ConcurrentHashMap<String, WifiP2pDevice>()
    private val _peers = MutableStateFlow<List<String>>(emptyList())
    val peers = _peers.asStateFlow()
    private val _status = MutableStateFlow("Stopped")
    val status = _status.asStateFlow()
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    @Volatile private var selected: String? = null
    @Volatile private var registered = false
    @Volatile private var ownsGroup = false
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var output: DataOutputStream? = null
    private val pending = AtomicReference<CompletableDeferred<ByteArray>?>()
    enum class Delivery { CONFIRMED, UNCONFIRMED, FAILED }

    companion object {
        private const val SERVICE = "_vortexgold._tcp"
        fun permissions() = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    fun hasPermissions() = permissions().all { ContextCompat.checkSelfPermission(app,it)==PackageManager.PERMISSION_GRANTED }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!active.get()) return
            when(intent.action) {
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> refreshGroup()
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> if (
                    intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE,-1)==WifiP2pManager.WIFI_P2P_STATE_DISABLED) {
                    stop(); _status.value="Wi-Fi P2P disabled"
                }
            }
        }
    }

    private suspend fun action(call: (WifiP2pManager.ActionListener)->Unit): Boolean {
        val result=CompletableDeferred<Boolean>()
        call(object:WifiP2pManager.ActionListener {
            override fun onSuccess() { result.complete(true) }
            override fun onFailure(reason:Int) { result.complete(false) }
        })
        return withTimeoutOrNull(8_000){result.await()}==true
    }

    suspend fun start():Boolean=withContext(Dispatchers.Main) {
        if (!hasPermissions() || !app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) ||
            !active.compareAndSet(false,true)) return@withContext false
        var success=false
        try {
            val m=manager ?: return@withContext false
            val ch=m.initialize(app,Looper.getMainLooper()) { stop(); _status.value="Wi-Fi P2P channel lost" }
                ?: return@withContext false
            channel=ch
            val existing=CompletableDeferred<WifiP2pGroup?>()
            m.requestGroupInfo(ch){existing.complete(it)}
            // Do not tear down a group created by another application/session.
            if (withTimeout(8_000){existing.await()}!=null) {
                _status.value="Existing Wi-Fi Direct group: disconnect it first"
                return@withContext false
            }
            if(!active.get())return@withContext false
            ContextCompat.registerReceiver(app,receiver,IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            },ContextCompat.RECEIVER_NOT_EXPORTED)
            registered=true
            m.setDnsSdResponseListeners(ch,{ _,type,device ->
                if(active.get() && (type.trimEnd('.').lowercase(java.util.Locale.ROOT) in setOf(SERVICE,"$SERVICE.local")) &&
                    (found.size<32 || found.containsKey(device.deviceAddress))) {
                    found[device.deviceAddress]=device
                    _peers.value=found.keys.sorted()
                }
            },{_,_,_->})
            if(!action{m.addLocalService(ch,WifiP2pDnsSdServiceInfo.newInstance("VORTEX-GOLD",SERVICE,emptyMap<String,String>()),it)} || !active.get())return@withContext false
            if(!action{m.addServiceRequest(ch,WifiP2pDnsSdServiceRequest.newInstance(SERVICE),it)} || !active.get())return@withContext false
            if(!action{m.discoverServices(ch,it)})return@withContext false
            success=active.get()
            _status.value="Discovering VORTEX peers; select one or accept Android connection prompt"
            success
        } catch(e:CancellationException){throw e}
        catch(_:Exception){false}
        finally{if(!success){val detail=_status.value; stop();_status.value=if(detail.startsWith("Existing"))detail else "Wi-Fi Direct unavailable; check permissions, location and radio"}}
    }

    suspend fun connect(address:String):Boolean=withContext(Dispatchers.Main) {
        val m=manager ?: return@withContext false
        val ch=channel ?: return@withContext false
        if(!active.get() || opening.get() || selected!=null || !found.containsKey(address))return@withContext false
        selected=address
        val config=WifiP2pConfig().apply {deviceAddress=address;groupOwnerIntent=7}
        val ok=try{action{m.connect(ch,config,it)}}catch(e:CancellationException){throw e}catch(_:Exception){false}
        if(!ok){selected=null;_status.value="Connection request rejected"}else _status.value="Android negotiating Wi-Fi Direct group"
        ok
    }

    private fun refreshGroup() {
        val m=manager ?: return
        val ch=channel ?: return
        runCatching {m.requestConnectionInfo(ch){info->
            if(!active.get())return@requestConnectionInfo
            if(!info.groupFormed) {
                if(opening.get() || _ready.value){stop();_status.value="P2P group disconnected"}
                return@requestConnectionInfo
            }
            m.requestGroupInfo(ch){group->
                if(!active.get() || group==null || !opening.compareAndSet(false,true))return@requestGroupInfo
                ownsGroup=selected!=null
                scope.launch {open(info,group)}
            }
        }}
    }

    private suspend fun open(info:WifiP2pInfo,group:WifiP2pGroup) {
        try {
            val owner=info.groupOwnerAddress ?: throw IOException("No group owner address")
            val network=NetworkInterface.getByName(group.`interface`) ?: throw IOException("No P2P interface")
            val local=network.interfaceAddresses.filter { a ->
                a.address is Inet4Address && if(info.isGroupOwner) a.address==owner else
                    WifiDirectWire.sameSubnet(a.address,owner,a.networkPrefixLength.toInt())
            }.singleOrNull() ?: throw IOException("P2P interface address unavailable or ambiguous")
            val s=if(info.isGroupOwner) {
                // A server is bound only to the OS-reported P2P group address.
                val srv=ServerSocket();listener=srv
                if(!active.get()){srv.close();throw IOException("P2P session stopped")}
                srv.reuseAddress=true;srv.bind(InetSocketAddress(local.address,WifiDirectWire.PORT),1)
                srv.soTimeout=25_000
                _status.value="Group owner; waiting for selected/OS-approved peer"
                val accepted=srv.accept(); socket=accepted
                srv.close();listener=null
                if(!WifiDirectWire.sameSubnet(local.address,accepted.inetAddress,local.networkPrefixLength.toInt()))
                    throw IOException("Peer outside P2P interface prefix")
                accepted
            } else {
                var connected:Socket?=null
                repeat(6) {
                    if(connected==null && active.get()) {
                        val candidate=Socket();socket=candidate
                        if(!active.get()){candidate.close();throw IOException("P2P session stopped")}
                        try {
                            candidate.bind(InetSocketAddress(local.address,0))
                            candidate.connect(InetSocketAddress(owner,WifiDirectWire.PORT),2500)
                            connected=candidate
                        }catch(_:IOException){candidate.close();delay(800)}
                    }
                }
                connected ?: throw IOException("P2P owner not reachable")
            }
            if(!active.get() || s.localAddress!=local.address)throw IOException("P2P link changed")
            s.soTimeout=8_000;s.tcpNoDelay=true
            val input=DataInputStream(BufferedInputStream(s.getInputStream()))
            val out=DataOutputStream(BufferedOutputStream(s.getOutputStream()))
            WifiDirectWire.handshake(input,out,key,info.isGroupOwner,SecureRandom())
            if(!active.get() || socket!==s)throw IOException("P2P session stopped")
            ownsGroup=true
            s.soTimeout=60_000
            output=out;_ready.value=true;_status.value="P2P group key verified; duplex chat ready"
            while(active.get()) {
                val frame=WifiDirectWire.read(input)
                if(frame.kind==WifiDirectWire.RECEIPT) pending.get()?.complete(frame.body)
                else {
                    val envelope=String(frame.body,Charsets.UTF_8)
                    onEnvelope(envelope){receipt->
                        if(receipt!=null && active.get() && socket===s) scope.launch {
                            try{WifiDirectWire.write(out,WifiDirectWire.RECEIPT,receipt)}
                            catch(_:IOException){runCatching{s.close()}}
                        }
                    }
                }
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){if(active.get())_status.value="P2P disconnected, handshake failed or 60s idle timeout"}
        finally { _ready.value=false;output=null;pending.getAndSet(null)?.cancel();runCatching{socket?.close()};socket=null
            runCatching{listener?.close()};listener=null }
    }

    suspend fun send(envelope:String,expected:ByteArray):Delivery=withContext(Dispatchers.IO) {
        if(!active.get() || !_ready.value || expected.size!=WifiDirectWire.TAG || !sending.compareAndSet(false,true))
            return@withContext Delivery.FAILED
        val waiter=CompletableDeferred<ByteArray>();pending.set(waiter)
        var attempted=false
        val current=socket
        val watchdog=scope.launch {delay(15_000); if(pending.get()===waiter)runCatching{current?.close()}}
        try {
            val out=output ?: return@withContext Delivery.FAILED
            val bytes=envelope.toByteArray(Charsets.UTF_8)
            if(bytes.size !in 1..WifiDirectWire.MAX_ENVELOPE)return@withContext Delivery.FAILED
            attempted=true;WifiDirectWire.write(out,WifiDirectWire.ENVELOPE,bytes)
            val receipt=withTimeoutOrNull(12_000){waiter.await()}
            if(WifiDirectWire.matches(expected,receipt))Delivery.CONFIRMED else Delivery.UNCONFIRMED
        } catch(e:CancellationException){if(!currentCoroutineContext().isActive)throw e else Delivery.UNCONFIRMED}
        catch(_:Exception){if(attempted)Delivery.UNCONFIRMED else Delivery.FAILED}
        finally{watchdog.cancel();pending.compareAndSet(waiter,null);sending.set(false)}
    }

    fun stop(){
        active.set(false);_ready.value=false;scope.cancel();pending.getAndSet(null)?.cancel()
        runCatching{socket?.close()};runCatching{listener?.close()};socket=null;listener=null;output=null
        if(registered){runCatching{app.unregisterReceiver(receiver)};registered=false}
        val ch=channel;channel=null
        if(ch!=null) {
            runCatching{manager?.stopPeerDiscovery(ch,null)}
            runCatching{manager?.clearLocalServices(ch,null)}
            runCatching{manager?.clearServiceRequests(ch,null)}
            if(selected!=null)runCatching{manager?.cancelConnect(ch,null)}
            val channelClosed=AtomicBoolean(false)
            fun closeChannel(){
                if(Build.VERSION.SDK_INT>=27 && channelClosed.compareAndSet(false,true))runCatching{ch.close()}
            }
            if(ownsGroup && manager!=null){
                try{
                    manager.removeGroup(ch,object:WifiP2pManager.ActionListener{
                        override fun onSuccess(){closeChannel()}
                        override fun onFailure(reason:Int){closeChannel()}
                    })
                    Handler(Looper.getMainLooper()).postDelayed({closeChannel()},2500)
                }catch(_:Exception){closeChannel()}
            } else closeChannel()
        }
        key.fill(0);found.clear();_peers.value=emptyList();_status.value="Stopped"
    }
}

