package com.chemscanner.omniscient.transport
import android.content.Context
import android.os.Build
import com.chemscanner.omniscient.security.NearbyReceipt
import kotlinx.coroutines.*

/** Concurrent local receiving radios, bounded retry via application receipt; never starts public relays. */
class OmniLocalTransport(private val context:Context,private val wifiAllowed:Boolean,
    private val bleAllowed:Boolean,private val room:()->Pair<String,String>,
    private val report:(NearbyStatus)->Unit,private val incoming:suspend(ByteArray)->ByteArray?):NearbyAdapter {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    @Volatile private var closed=false
    @Volatile private var wifi:NearbyAdapter?=null
    @Volatile private var ble:NearbyAdapter?=null
    @Volatile private var ws=NearbyStatus(NearbyRoute.WIFI_DIRECT,"not started")
    @Volatile private var bs=NearbyStatus(NearbyRoute.BLE,"not started")
    @Volatile private var aware:NearbyAdapter?=null
    @Volatile private var aws=NearbyStatus(NearbyRoute.WIFI_AWARE,"not started")
    private var lastAware:String?=null
    private var lastBle:String?=null
    private var lastWifi:String?=null
    @Volatile private var preferBle=false
    private fun state(extra:String=""){
        if(closed)return
        val options=OmniRoutePlan.candidates(wifi!=null,ws.ready,ble!=null,bs.peers.isNotEmpty(),preferBle,aware!=null,aws.peers.isNotEmpty())
        report(NearbyStatus(NearbyRoute.AUTO_LOCAL,
            "Auto local • Wi-Fi: "+ws.detail+" • BLE: "+bs.detail+" • Aware: "+aws.detail+
                (if(extra.isEmpty())"" else " • "+extra),ready=options.isNotEmpty()))
    }
    override fun start(){
        if(closed)return
        if(wifiAllowed){
            try{
                wifi=WifiDirectTransport(context,{ws=it;state()},incoming)
                wifi?.start()
            }catch(e:Exception){wifi?.close();wifi=null;ws=NearbyStatus(NearbyRoute.WIFI_DIRECT,"unavailable: "+e.javaClass.simpleName)}
        }else ws=NearbyStatus(NearbyRoute.WIFI_DIRECT,"permission not granted")
        if(wifiAllowed&&Build.VERSION.SDK_INT>=29){
            try{
                aware=WifiAwareTransport(context,room,{aws=it;state()},incoming)
                aware?.start()
            }catch(e:Exception){aware?.close();aware=null;aws=NearbyStatus(NearbyRoute.WIFI_AWARE,"unavailable: "+e.javaClass.simpleName)}
        }else aws=NearbyStatus(NearbyRoute.WIFI_AWARE,"requires Android 10+ and Wi-Fi permission")
        if(bleAllowed){
            try{
                ble=BleMeshTransport(context,{bs=it;state()},incoming)
                ble?.start()
            }catch(e:Exception){ble?.close();ble=null;bs=NearbyStatus(NearbyRoute.BLE,"unavailable: "+e.javaClass.simpleName)}
        }else bs=NearbyStatus(NearbyRoute.BLE,"permission not granted")
        state()
        scope.launch{
            while(isActive&&!closed){
                if(!ws.ready){
                    val id=OmniRoutePlan.nextPeer(ws.peers.map{it.id},lastWifi)
                    if(id!=null&&wifi!=null){lastWifi=id;wifi?.select(id);delay(35000);continue}
                }
                delay(5000)
            }
        }
    }
    private var spreadIndex=0
    override suspend fun send(batch:ByteArray):ByteArray? = sendInternal(batch,false)
    suspend fun sendSpread(batch:ByteArray):ByteArray? = sendInternal(batch,true)
    private suspend fun sendInternal(batch:ByteArray,spread:Boolean):ByteArray? {
        val session=room()
        if(closed||session.second.length<16)return null
        val options=OmniRoutePlan.candidates(wifi!=null,ws.ready,ble!=null,bs.peers.isNotEmpty(),preferBle,aware!=null,aws.peers.isNotEmpty())
        val ordered=if(spread&&options.isNotEmpty()){
            val shift=spreadIndex%options.size;spreadIndex=(spreadIndex+1)%3
            options.drop(shift)+options.take(shift)
        }else options
        for(option in ordered){
            if(closed||room()!=session)return null
            val adapter=when(option){
                OmniRoutePlan.Link.WIFI_DIRECT -> wifi
                OmniRoutePlan.Link.WIFI_AWARE -> {
                    val id=OmniRoutePlan.nextPeer(aws.peers.map{it.id},lastAware)
                    if(id==null)null else {lastAware=id;withContext(Dispatchers.Main.immediate){aware?.select(id)};aware}
                }
                OmniRoutePlan.Link.BLE -> {
                    val id=OmniRoutePlan.nextPeer(bs.peers.map{it.id},lastBle)
                    if(id==null)null else {lastBle=id;withContext(Dispatchers.Main.immediate){ble?.select(id)};ble}
                }
            } ?: continue
            state("Trying "+option.name)
            val receipt=try{adapter.send(batch)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(closed||room()!=session)return null
            if(runCatching{NearbyReceipt.matches(session.second,batch,receipt)}.getOrDefault(false)){
                if(!spread)preferBle=option==OmniRoutePlan.Link.BLE
                state((if(spread)"Relay custody (not final ACK) via " else "Authenticated group receipt via ")+option.name)
                return receipt
            }
            if(!spread)preferBle=option==OmniRoutePlan.Link.WIFI_DIRECT
            state("No verified receipt via "+option.name)
        }
        return null
    }
    override fun select(id:String){}
    override fun close(){closed=true;scope.cancel();wifi?.close();ble?.close();aware?.close()}
    override suspend fun awaitClosed(){wifi?.awaitClosed();ble?.awaitClosed();aware?.awaitClosed()}
}
