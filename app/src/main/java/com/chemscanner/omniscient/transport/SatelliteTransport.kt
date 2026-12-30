package com.chemscanner.omniscient.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.chemscanner.omniscient.security.NearbyReceipt
import com.chemscanner.omniscient.security.PhysicalFrames
import kotlinx.coroutines.*
import java.net.*

/** Only an actual Android satellite IP network is eligible. Scoped multicast
 * is experimental: providers may not route it. No Starlink SDK or orbital claim. */
class SatelliteTransport(private val context:Context,private val report:(NearbyStatus)->Unit,
    private val incoming:suspend(ByteArray)->ByteArray?):NearbyAdapter {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val receiver=PhysicalFrames.Receiver()
    private val group=InetSocketAddress("239.255.54.95",9996)
    @Volatile private var socket:MulticastSocket?=null
    @Volatile private var waiting:CompletableDeferred<ByteArray?>?=null
    @Volatile private var closed=false
    private fun status(detail:String,ready:Boolean)=report(NearbyStatus(detail=detail,ready=ready))
    companion object{
        fun available(context:Context):Boolean{
            if(Build.VERSION.SDK_INT<35)return false
            return runCatching{
                val cm=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.allNetworks.any{ n -> cm.getNetworkCapabilities(n)?.let{it.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE)&&it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)}==true }
            }.getOrDefault(false)
        }
    }
    override fun start(){
        if(Build.VERSION.SDK_INT<35){status("Satellite IP network requires Android 15+",false);return}
        scope.launch{
            val cm=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net=cm.allNetworks.firstOrNull{
                val caps=cm.getNetworkCapabilities(it)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE)==true&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            if(net==null){status("No Android satellite IP network",false);return@launch}
            var link:MulticastSocket?=null
            try{
                val name=cm.getLinkProperties(net)?.interfaceName?:error("interface")
                val iface=NetworkInterface.getByName(name)?:error("interface")
                val s=MulticastSocket(null);link=s
                s.reuseAddress=true;s.bind(InetSocketAddress(9996));net.bindSocket(s)
                s.networkInterface=iface;s.timeToLive=1;s.soTimeout=1000
                s.joinGroup(group,iface);socket=s
                status("Satellite IP socket bound; multicast delivery unverified",true)
                val buf=ByteArray(PhysicalFrames.MAX_FRAME)
                while(isActive&&!closed){
                    if(cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE)!=true)break
                    val p=DatagramPacket(buf,buf.size)
                    try{s.receive(p)}catch(_:SocketTimeoutException){continue}
                    val data=receiver.accept(p.data.copyOfRange(p.offset,p.offset+p.length),android.os.SystemClock.elapsedRealtime())?:continue
                    if(data.size==NearbyReceipt.SIZE)waiting?.complete(data)
                    else if(waiting==null){val tag=incoming(data);if(tag!=null)emit(s,tag)}
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(!closed)status("Satellite multicast unavailable: ${e.javaClass.simpleName}",false)}
            finally{socket=null;link?.close();waiting?.complete(null);if(!closed)status("Satellite route unavailable",false)}
        }
    }
    private suspend fun emit(s:MulticastSocket,data:ByteArray){
        for(f in PhysicalFrames.split(data)){
            currentCoroutineContext().ensureActive()
            if(closed)return
            s.send(DatagramPacket(f,f.size,group));delay(30)
        }
    }
    override suspend fun send(batch:ByteArray):ByteArray?=withContext(Dispatchers.IO){
        val s=socket?:return@withContext null
        if(closed||batch.size>PhysicalFrames.MAX)return@withContext null
        val ack=CompletableDeferred<ByteArray?>();waiting=ack
        try{
            emit(s,batch)
            withTimeoutOrNull(25000){ack.await()}
        }catch(e:CancellationException){throw e}catch(_:Exception){null}finally{waiting=null}
    }
    override fun select(id:String){}
    override fun close(){closed=true;waiting?.complete(null);socket?.close();scope.cancel()}
}
