package com.chemscanner.omniscient.transport

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.*
import android.net.wifi.aware.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import com.chemscanner.omniscient.security.NearbyFrames
import com.chemscanner.omniscient.security.NearbyReceipt
import kotlinx.coroutines.*
import java.io.*
import java.net.*
import java.util.concurrent.ConcurrentHashMap

/** Native NAN discovery and secured, network-bound IPv6 data path. No IP guessing or Internet relay. */
@RequiresApi(29)
@SuppressLint("MissingPermission")
class WifiAwareTransport(private val context:Context,private val room:()->Pair<String,String>,
    private val report:(NearbyStatus)->Unit,private val incoming:suspend(ByteArray)->ByteArray?):NearbyAdapter {
    private val manager=context.getSystemService(WifiAwareManager::class.java)
    private val connectivity=context.getSystemService(ConnectivityManager::class.java)
    private val handler=Handler(Looper.getMainLooper())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var session:WifiAwareSession?=null
    private var publisher:PublishDiscoverySession?=null
    private var subscriber:SubscribeDiscoverySession?=null
    private var current:Pair<String,String>?=null
    private var attaching=false
    private var startedAt=0L
    private var epoch=0L
    private var closed=false
    private var choice:String?=null
    private data class Seen(val peer:PeerHandle,val timestamp:Long)
    private val peers=linkedMapOf<String,Seen>()
    private val seenRequests=linkedSetOf<String>()
    private data class Ask(val peer:PeerHandle,val token:ByteArray,val answer:CompletableDeferred<Boolean>)
    private var ask:Ask?=null
    private var messageId=0
    private var receiving:Job?=null
    private val links=ConcurrentHashMap.newKeySet<Link>()
    private fun active(stamp:Long,key:Pair<String,String>)=!closed&&epoch==stamp&&room()==key
    private fun status(detail:String){
        if(closed)return
        report(NearbyStatus(NearbyRoute.WIFI_AWARE,detail,peers.keys.map{NearbyPeer(it,"Aware peer "+it)},choice,
            subscriber!=null&&choice?.let{peers.containsKey(it)}==true))
    }
    private fun reset(){
        epoch++;attaching=false;ask?.answer?.cancel();ask=null
        receiving?.cancel();receiving=null
        links.toList().forEach{it.close()}
        runCatching{publisher?.close()};runCatching{subscriber?.close()};runCatching{session?.close()}
        publisher=null;subscriber=null;session=null;peers.clear();seenRequests.clear();choice=null
    }
    override fun start(){
        if(manager==null||connectivity==null||!context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)){
            status("Wi-Fi Aware hardware unavailable");return
        }
        scope.launch{
            while(isActive&&!closed){
                val key=room()
                if(current!=key){reset();current=key}
                if(key.second.length<16){
                    if(session!=null||attaching)reset()
                    status("Aware requires a strong room key (16+ characters)")
                }else if(!manager.isAvailable){
                    if(session!=null||attaching)reset()
                    status("Aware radio unavailable; check Wi-Fi or concurrent radios")
                }else{
                    val now=SystemClock.elapsedRealtime()
                    if((attaching||session!=null&&(publisher==null||subscriber==null))&&now-startedAt>15000)reset()
                    // Passive discovery callbacks can be one-shot; refresh the session only while idle.
                    if(session!=null && ask==null && receiving?.isActive!=true && links.isEmpty() && now-startedAt>120000)reset()
                    if(session==null&&!attaching)attach(key)
                    else if(subscriber!=null&&publisher!=null)status(if(peers.isEmpty())"Discovering room peers" else "Discovered ${peers.size} room peer(s)")
                }
                delay(3000)
            }
        }
    }
    private fun attach(key:Pair<String,String>){
        val m=manager?:return
        attaching=true;startedAt=SystemClock.elapsedRealtime();val stamp=epoch
        status("Attaching native Wi-Fi Aware")
        try{m.attach(object:AttachCallback(){
            override fun onAttached(s:WifiAwareSession){
                if(!active(stamp,key)){s.close();return}
                attaching=false;session=s
                val name=AwareWire.service(key.first,key.second)
                try{
                    s.publish(PublishConfig.Builder().setServiceName(name).setPublishType(PublishConfig.PUBLISH_TYPE_UNSOLICITED).build(),
                        discovery(stamp,key,true),handler)
                    s.subscribe(SubscribeConfig.Builder().setServiceName(name).setSubscribeType(SubscribeConfig.SUBSCRIBE_TYPE_PASSIVE).build(),
                        discovery(stamp,key,false),handler)
                }catch(_:Exception){reset();status("Aware discovery unavailable")}
            }
            override fun onAttachFailed(){if(active(stamp,key)){reset();status("Aware attach failed; retrying")}}
        },handler)}catch(_:Exception){reset();status("Aware attach unavailable")}
    }
    private fun discovery(stamp:Long,key:Pair<String,String>,server:Boolean)=object:DiscoverySessionCallback(){
        override fun onPublishStarted(s:PublishDiscoverySession){if(active(stamp,key))publisher=s else s.close()}
        override fun onSubscribeStarted(s:SubscribeDiscoverySession){if(active(stamp,key))subscriber=s else s.close()}
        override fun onSessionConfigFailed(){if(active(stamp,key)){reset();status("Aware discovery configuration failed")}}
        override fun onSessionTerminated(){if(active(stamp,key)){reset();status("Aware session ended")}}
        override fun onServiceDiscovered(peerHandle:PeerHandle,serviceSpecificInfo:ByteArray,matchFilter:List<ByteArray>){
            if(server||!active(stamp,key))return
            val id=peerHandle.hashCode().toString()
            if(id in peers||peers.size<32)peers[id]=Seen(peerHandle,SystemClock.elapsedRealtime())
            if(choice==null&&id in peers)choice=id
            status("Discovered ${peers.size} room peer(s)")
        }
        override fun onMessageReceived(peerHandle:PeerHandle,message:ByteArray){
            if(!active(stamp,key))return
            if(!server){
                val a=ask?:return
                if(a.peer==peerHandle&&AwareWire.validReply(key.first,key.second,a.token,message))a.answer.complete(true)
                return
            }
            if(receiving?.isActive==true||!AwareWire.validRequest(key.first,key.second,message))return
            val tokenId=android.util.Base64.encodeToString(message,android.util.Base64.NO_WRAP)
            if(tokenId in seenRequests)return
            if(seenRequests.size>=128)seenRequests.remove(seenRequests.first())
            seenRequests.add(tokenId)
            val pub=publisher?:return
            receiving=scope.launch{
                val link=Link()
                try{
                    if(!link.request(pub,peerHandle,key,true))return@launch
                    pub.sendMessage(peerHandle,++messageId,AwareWire.reply(key.first,key.second,message))
                    val local=withTimeoutOrNull(18000){link.local.await()}?:return@launch
                    val packet=withContext(Dispatchers.IO){
                        val listener=ServerSocket();link.listener=listener
                        if(link.ended) {listener.close();return@withContext null}
                        listener.reuseAddress=true;listener.bind(InetSocketAddress(local,AwareWire.PORT));listener.soTimeout=10000
                        val sock=listener.accept();link.socket=sock
                        if(link.ended){sock.close();return@withContext null}
                        sock.soTimeout=8000
                        AwareWire.read(DataInputStream(sock.getInputStream()),NearbyFrames.MAX_BATCH)
                    }?:return@launch
                    if(!active(stamp,key)||!NearbyFrames.reliable(packet))return@launch
                    val receipt=incoming(packet)
                    if(receipt!=null&&receipt.size==16&&active(stamp,key))withContext(Dispatchers.IO){
                        link.socket?.getOutputStream()?.apply{write(receipt);flush()}
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){}finally{link.close()}
            }
        }
    }
    private inner class Link{
        val local=CompletableDeferred<Inet6Address>()
        val remote=CompletableDeferred<Pair<Network,InetSocketAddress>>()
        @Volatile var socket:Socket?=null
        @Volatile var listener:ServerSocket?=null
        @Volatile var ended=false
        private var callback:ConnectivityManager.NetworkCallback?=null
        private var deadline:Job?=null
        fun request(discovery:DiscoverySession,peer:PeerHandle,key:Pair<String,String>,server:Boolean):Boolean{
            val cm=connectivity?:return false
            val builder=WifiAwareNetworkSpecifier.Builder(discovery,peer).setPskPassphrase(AwareWire.psk(key.first,key.second))
            if(server)builder.setPort(AwareWire.PORT).setTransportProtocol(6)
            val spec=builder.build()
            val cb=object:ConnectivityManager.NetworkCallback(){
                override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities){
                    val info=caps.transportInfo as? WifiAwareNetworkInfo?:return
                    val address=info.peerIpv6Addr?:return
                    if(info.port==AwareWire.PORT)remote.complete(network to InetSocketAddress(address,info.port))
                }
                override fun onLinkPropertiesChanged(network:Network,lp:LinkProperties){
                    val ip=lp.linkAddresses.map{it.address}.filterIsInstance<Inet6Address>().firstOrNull{it.isLinkLocalAddress}?:return
                    val scoped=if(ip.scopeId!=0)ip else runCatching{
                        val iface=NetworkInterface.getByName(lp.interfaceName)?:return
                        Inet6Address.getByAddress(null,ip.address,iface)
                    }.getOrNull()?:return
                    local.complete(scoped)
                }
                override fun onLost(network:Network){close()}
                override fun onUnavailable(){close()}
            }
            callback=cb;links.add(this)
            deadline=scope.launch{delay(40000);close()}
            return try{
                cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI_AWARE)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build(),cb,handler,20000)
                true
            }catch(_:Exception){close();false}
        }
        @Synchronized fun close(){
            if(ended)return
            ended=true;deadline?.cancel();local.cancel();remote.cancel()
            runCatching{socket?.close()};runCatching{listener?.close()}
            callback?.let{runCatching{connectivity?.unregisterNetworkCallback(it)}}
            callback=null;links.remove(this)
        }
    }
    override fun select(id:String){if(id in peers){choice=id;status("Room peer selected")}}
    override suspend fun send(batch:ByteArray):ByteArray?=withContext(Dispatchers.Main.immediate){
        val key=current?:return@withContext null
        val stamp=epoch
        if(!active(stamp,key)||key.second.length<16||batch.size !in 1..NearbyFrames.MAX_BATCH||!NearbyFrames.reliable(batch))return@withContext null
        val sub=subscriber?:return@withContext null
        val peer=choice?.let{peers[it]?.peer}?:return@withContext null
        val request=AwareWire.request(key.first,key.second)
        val a=Ask(peer,request,CompletableDeferred());ask=a
        val link=Link()
        try{
            sub.sendMessage(peer,++messageId,request)
            if(withTimeoutOrNull(8000){a.answer.await()}!=true)return@withContext null
            if(!link.request(sub,peer,key,false))return@withContext null
            val endpoint=withTimeoutOrNull(18000){link.remote.await()}?:return@withContext null
            val receipt=withContext(Dispatchers.IO){
                var connected:Socket?=null
                repeat(5){
                    if(connected==null&&!link.ended){
                        val s=endpoint.first.socketFactory.createSocket();link.socket=s
                        try{if(link.ended)throw IOException("closed");s.connect(endpoint.second,1500);connected=s}
                        catch(_:IOException){s.close();delay(300)}
                    }
                }
                val s=connected?:return@withContext null
                s.soTimeout=8000
                AwareWire.write(DataOutputStream(s.getOutputStream()),batch,NearbyFrames.MAX_BATCH)
                ByteArray(16).also{DataInputStream(s.getInputStream()).readFully(it)}
            }
            if(active(stamp,key)&&NearbyReceipt.matches(key.second,batch,receipt))receipt else null
        }catch(e:CancellationException){if(!currentCoroutineContext().isActive)throw e;null}
        catch(_:Exception){null}finally{if(ask===a)ask=null;link.close()}
    }
    override fun close(){closed=true;reset();scope.cancel()}
}
