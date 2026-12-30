package com.chemscanner.omniscient.transport

import android.content.Context
import android.net.Network
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import com.chemscanner.omniscient.security.NearbyReceipt
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.net.*
import java.util.UUID
import javax.net.ssl.SSLSocketFactory

/** Only explicitly selected public TEST broker, not a private or production relay.
 * Every MQTT application socket is bound to the selected Android Network.
 * Hostname validation stays enabled; Paho itself resolves the public broker hostname.
 */
class NtnTransport(private val context:Context,private val satellite:Boolean,
    private val allowCharged:Boolean,private val room:()->Pair<String,String>,
    private val report:(NearbyStatus)->Unit,private val incoming:suspend(ByteArray)->ByteArray?):NearbyAdapter {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private data class Pending(val batch:ByteArray,val secret:String,val reply:CompletableDeferred<ByteArray?>)
    @Volatile private var pending:Pending?=null
    @Volatile private var client:MqttClient?=null
    @Volatile private var factory:BoundTls?=null
    @Volatile private var topic:String?=null
    @Volatile private var closed=false
    private var worker:Job?=null
    private val input=Channel<Pair<MqttClient,ByteArray>>(4)
    private fun state(detail:String,ready:Boolean=false)=report(NearbyStatus(detail=detail,ready=ready))
    private fun eligible(n:Network):Boolean{
        val cm=NtnNetwork.manager(context)?:return false
        val caps=cm.getNetworkCapabilities(n)?:return false
        val c=NtnNetwork.classify(n,caps)
        return NtnPolicy.allowed(c.kind,satellite,c.unmetered,c.notRoaming,allowCharged)
    }
    private fun invalidate(){
        pending?.reply?.complete(null)
        factory?.shutdown()
    }
    override fun start(){
        if(worker!=null||closed)return
        scope.launch {
            for((source,record) in input){
                if(closed||source!==client||!source.isConnected)continue
                val f=factory?:continue
                val (group,secret)=room()
                if(!eligible(f.network)||runCatching{NtnWire.topic(group,secret)}.getOrNull()!=topic)continue
                try{
                    val batch=NtnWire.decode(record)
                    val tag=incoming(batch)
                    if(tag!=null && source===client && source.isConnected && !closed && eligible(f.network) && room()==(group to secret)){
                        val t=topic?:continue
                        source.publish(t,NtnWire.ack(batch,tag),1,false)
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){}
            }
        }
        worker=scope.launch {
            val cm=NtnNetwork.manager(context)
            val signal=Channel<Unit>(Channel.CONFLATED)
            val cb=object:ConnectivityManager.NetworkCallback(){
                override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities){
                    val f=factory
                    if(f!=null&&f.network==network&&!eligible(network))invalidate()
                    signal.trySend(Unit)
                }
                override fun onLost(network:Network){if(factory?.network==network)invalidate();signal.trySend(Unit)}
            }
            val registered=runCatching{cm?.registerNetworkCallback(NtnNetwork.request(),cb);cm!=null}.getOrDefault(false)
            try{
                while(isActive&&!closed){
                    val (group,secret)=room()
                    if(secret.length<16){
                        state("NTN test requires a strong random room secret (min 16 characters)")
                        delay(5000);continue
                    }
                    val candidate=NtnNetwork.selected(context,satellite,allowCharged)
                    if(candidate==null){
                        state(NtnNetwork.diagnostic(context)+" | waiting for permitted network (queued text retained)")
                        withTimeoutOrNull(10000){signal.receive()};continue
                    }
                    var c:MqttClient?=null
                    var f:BoundTls?=null
                    try{
                        val t=NtnWire.topic(group,secret)
                        val link=BoundTls(candidate.network){!closed&&eligible(candidate.network)}
                        f=link;factory=link
                        val m=MqttClient("ssl://broker.emqx.io:8883","V7_"+UUID.randomUUID().toString().replace("-","").take(18),MemoryPersistence())
                        c=m;client=m;topic=t
                        m.setTimeToWait(30000)
                        m.setCallback(object:MqttCallback{
                            override fun connectionLost(cause:Throwable?){if(client===m){pending?.reply?.complete(null);state("NTN relay disconnected; retry pending")}}
                            override fun deliveryComplete(token:IMqttDeliveryToken?){}
                            override fun messageArrived(name:String?,message:MqttMessage?){
                                if(client!==m||closed||name!=t||!eligible(candidate.network))return
                                val record=message?.payload?:return
                                val p=pending
                                if(p!=null)runCatching{NtnWire.verifiedAck(p.secret,p.batch,record)}.getOrNull()?.let{p.reply.complete(it)}
                                if(record.size in 4..NtnWire.MAX+128 && record[0]==0x4e.toByte() && record[1]==0x37.toByte() && record[2]==1.toByte())
                                    input.trySend(m to record.copyOf())
                            }
                        })
                        if(!eligible(candidate.network))throw SocketException("network changed")
                        val options=MqttConnectOptions().apply{
                            socketFactory=link
                            isHttpsHostnameVerificationEnabled=true
                            isAutomaticReconnect=false
                            isCleanSession=true
                            connectionTimeout=20
                            keepAliveInterval=90
                        }
                        state("Opening authorized TLS test relay over "+candidate.kind)
                        m.connect(options)
                        if(!eligible(candidate.network)||closed)throw SocketException("network changed")
                        m.subscribe(t,1)
                        state(candidate.kind.toString()+" | public TEST relay subscribed; peer delivery unverified",true)
                        while(isActive&&!closed&&m.isConnected&&eligible(candidate.network)&&room()==(group to secret))delay(2000)
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){if(!closed)state("NTN test relay unavailable: "+e.javaClass.simpleName)}
                    finally{
                        pending?.reply?.complete(null);client=null;topic=null
                        f?.shutdown();factory=null
                        runCatching{c?.disconnectForcibly(0L,1000L)}
                        runCatching{c?.close()}
                    }
                    if(!closed){state("NTN waiting to reconnect; queued text retained");delay(30000)}
                }
            }finally{if(registered)runCatching{cm?.unregisterNetworkCallback(cb)}}
        }
    }
    override suspend fun send(batch:ByteArray):ByteArray?=withContext(Dispatchers.IO){
        val m=client?:return@withContext null
        val f=factory?:return@withContext null
        val t=topic?:return@withContext null
        val (group,secret)=room()
        if(closed||!m.isConnected||!eligible(f.network)||NtnWire.topic(group,secret)!=t||pending!=null)return@withContext null
        val p=Pending(batch,secret,CompletableDeferred());pending=p
        try{
            m.publish(t,NtnWire.data(batch),1,false)
            withTimeoutOrNull(90000){p.reply.await()}
        }catch(e:CancellationException){throw e}catch(_:Exception){null}finally{if(pending===p)pending=null}
    }
    override fun select(id:String){}
    override fun close(){closed=true;invalidate();input.close();scope.cancel()}
    override suspend fun awaitClosed(){withTimeoutOrNull(4000){worker?.join()}}

    private class BoundTls(val network:Network,private val permitted:()->Boolean):SSLSocketFactory(){
        private val delegate=SSLSocketFactory.getDefault() as SSLSocketFactory
        private val sockets=mutableListOf<Socket>()
        private var stopped=false
        @Synchronized override fun createSocket():Socket{
            if(stopped||!permitted())throw SocketException("network not authorized")
            val s=delegate.createSocket()
            try{network.bindSocket(s);sockets.add(s);return s}
            catch(e:Exception){s.close();throw e}
        }
        @Synchronized fun shutdown(){stopped=true;sockets.forEach{runCatching{it.close()}};sockets.clear()}
        override fun getDefaultCipherSuites()=delegate.defaultCipherSuites
        override fun getSupportedCipherSuites()=delegate.supportedCipherSuites
        // Paho opens an unconnected SSL socket. No other overload may fall back to default routing.
        private fun unsupported():Socket=throw SocketException("unbound socket forbidden")
        override fun createSocket(host:String,port:Int)=unsupported()
        override fun createSocket(host:String,port:Int,local:InetAddress,localPort:Int)=unsupported()
        override fun createSocket(host:InetAddress,port:Int)=unsupported()
        override fun createSocket(host:InetAddress,port:Int,local:InetAddress,localPort:Int)=unsupported()
        override fun createSocket(s:Socket,host:String,port:Int,autoClose:Boolean)=unsupported()
    }
}
