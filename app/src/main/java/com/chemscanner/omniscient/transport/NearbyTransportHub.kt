package com.chemscanner.omniscient.transport

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class NearbyRoute { ORIGINAL, WIFI_DIRECT, BLE, ACOUSTIC, OPTICAL, SATELLITE, INTERNET_TEST, SATELLITE_MULTICAST, AUTO_LOCAL, WIFI_AWARE }
data class NearbyPeer(val id: String, val label: String)
data class NearbyStatus(
    val route: NearbyRoute = NearbyRoute.ORIGINAL,
    val detail: String = "Original LAN mesh",
    val peers: List<NearbyPeer> = emptyList(),
    val selected: String? = null,
    val ready: Boolean = false,
    val busy: Boolean = false
)
interface NearbyAdapter {
    fun start()
    fun select(id: String)
    suspend fun send(batch: ByteArray): ByteArray?
    fun close()
    suspend fun awaitClosed() {}
}

/** Explicit selection; no manual addresses, no broker fallback on nearby routes. */
class NearbyTransportHub(private val context: Context, private val room:()->Pair<String,String>, private val incoming: suspend (ByteArray) -> ByteArray?) {
    private val _status = MutableStateFlow(NearbyStatus())
    val status = _status.asStateFlow()
    private val _optical = MutableStateFlow(OpticalUi())
    val optical = _optical.asStateFlow()
    fun opticalScan(){(adapter as? OpticalTransport)?.scan()}
    fun opticalIdle(){(adapter as? OpticalTransport)?.idle()}
    fun opticalAccept(text:String){(adapter as? OpticalTransport)?.accept(text)}
    @Volatile private var adapter: NearbyAdapter? = null
    @Volatile private var generation = 0L
    private val sendLock = Mutex()
    private val lifecycleScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var launchJob:Job?=null
    private var previousClose:Job?=null
    fun satelliteAvailable():Boolean=NtnNetwork.snapshot(context).any{it.kind==NtnPolicy.Kind.SATELLITE||it.kind==NtnPolicy.Kind.CONSTRAINED_CELLULAR}
    fun satelliteDiagnostic()=NtnNetwork.diagnostic(context)
    fun permissions(route: NearbyRoute): Array<String> = when(route) {
        NearbyRoute.ORIGINAL, NearbyRoute.SATELLITE, NearbyRoute.INTERNET_TEST, NearbyRoute.SATELLITE_MULTICAST -> emptyArray()
        NearbyRoute.AUTO_LOCAL -> (permissions(NearbyRoute.WIFI_DIRECT)+permissions(NearbyRoute.BLE)).distinct().toTypedArray()
        NearbyRoute.ACOUSTIC -> arrayOf(Manifest.permission.RECORD_AUDIO)
        NearbyRoute.OPTICAL -> arrayOf(Manifest.permission.CAMERA)
        NearbyRoute.WIFI_DIRECT, NearbyRoute.WIFI_AWARE -> if(Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        NearbyRoute.BLE -> if(Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    @Synchronized fun start(route: NearbyRoute, allowCharged:Boolean=false) {
        stop()
        if(route == NearbyRoute.ORIGINAL) return
        if(route==NearbyRoute.SATELLITE_MULTICAST && NtnNetwork.selected(context,true,false)?.kind!=NtnPolicy.Kind.SATELLITE){
            _status.value=NearbyStatus(route,"Legacy multicast requires unmetered non-roaming satellite IP");return
        }
        _status.value = NearbyStatus(route, "Starting")
        if(route!=NearbyRoute.AUTO_LOCAL && permissions(route).any { ContextCompat.checkSelfPermission(context,it) != PackageManager.PERMISSION_GRANTED }) {
            _status.value = NearbyStatus(route,"Permission missing"); return
        }
        if(route==NearbyRoute.WIFI_AWARE && Build.VERSION.SDK_INT<29){
            _status.value=NearbyStatus(route,"Native Aware data path requires Android 10+");return
        }
        val stamp = generation
        val report: (NearbyStatus) -> Unit = { next -> synchronized(this) {
            if(stamp == generation) _status.value = next.copy(route=route,busy=_status.value.busy)
        } }
        launchJob=lifecycleScope.launch {
        previousClose?.join()
        if(stamp!=generation)return@launch
        try {
            adapter = when(route) {
                NearbyRoute.AUTO_LOCAL -> OmniLocalTransport(context,
                    permissions(NearbyRoute.WIFI_DIRECT).all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED},
                    permissions(NearbyRoute.BLE).all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED},
                    room,report){batch -> if(stamp==generation) incoming(batch) else null}
                NearbyRoute.WIFI_AWARE -> if(Build.VERSION.SDK_INT>=29)
                    WifiAwareTransport(context,room,report){batch -> if(stamp==generation) incoming(batch) else null}
                    else return@launch
                NearbyRoute.WIFI_DIRECT -> WifiDirectTransport(context, report) { batch -> if(stamp == generation) incoming(batch) else null }
                NearbyRoute.BLE -> BleMeshTransport(context, report) { batch -> if(stamp == generation) incoming(batch) else null }
                NearbyRoute.ACOUSTIC -> AcousticTransport(context,report){batch -> if(stamp==generation) incoming(batch) else null}
                NearbyRoute.OPTICAL -> OpticalTransport(_optical,report){batch -> if(stamp==generation) incoming(batch) else null}
                NearbyRoute.SATELLITE, NearbyRoute.INTERNET_TEST -> NtnTransport(context,route==NearbyRoute.SATELLITE,allowCharged,room,report){batch -> if(stamp==generation) incoming(batch) else null}
                NearbyRoute.SATELLITE_MULTICAST -> SatelliteTransport(context,report){batch -> if(stamp==generation) incoming(batch) else null}
                else -> return@launch
            }
            adapter?.start()
        } catch(e: Exception) {
            generation++
            runCatching { adapter?.close() }; adapter = null
            _status.value = NearbyStatus(route,"Unavailable: ${e.message ?: e.javaClass.simpleName}")
        }
        }
    }
    fun select(id: String) { adapter?.select(id) }
    suspend fun send(route: NearbyRoute, batch: ByteArray, spread:Boolean=false): ByteArray? = sendLock.withLock {
        val link = adapter ?: return@withLock null
        if(_status.value.route != route || !_status.value.ready) return@withLock null
        _status.value = _status.value.copy(busy=true)
        try { if(spread&&link is OmniLocalTransport)link.sendSpread(batch) else link.send(batch) }
        finally { if(adapter === link) _status.value = _status.value.copy(busy=false) }
    }
    @Synchronized fun stop() {
        generation++
        launchJob?.cancel();launchJob=null
        val old = adapter; adapter = null
        _status.value = NearbyStatus()
        if(old!=null){
            runCatching{old.close()}
            val prior=previousClose
            previousClose=lifecycleScope.launch {prior?.join();old.awaitClosed();delay(500)}
        }
    }
}
