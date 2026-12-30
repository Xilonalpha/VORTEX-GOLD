package com.chemscanner.omniscient.transport

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import com.chemscanner.omniscient.security.NearbyFrames
import kotlinx.coroutines.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Recovered src.zip BleMeshTransport (original service/characteristic UUID, GATT
 * server, filtered scanner and connectable advertising).
 * R04 adds serialized confirmed ATT writes, bounded fragmentation, cancellation,
 * actual callback status, one explicitly selected peer; no synthetic beacon messages.
 */
@SuppressLint("MissingPermission")
class BleMeshTransport(
    private val context:Context,
    private val report:(NearbyStatus)->Unit,
    private val incoming:(ByteArray)->Unit
): NearbyAdapter {
    private val manager=context.getSystemService(BluetoothManager::class.java)
    private val adapter=manager?.adapter
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val devices=ConcurrentHashMap<String,BluetoothDevice>()
    private val seen=ConcurrentHashMap<String,Long>()
    private data class Partial(val receiver:NearbyFrames.Receiver=NearbyFrames.Receiver(),var last:Long=0)
    private val partial=HashMap<String,Partial>()
    @Volatile private var closed=false
    @Volatile private var server:BluetoothGattServer?=null
    @Volatile private var activeGatt:BluetoothGatt?=null
    private var advertiser:BluetoothLeAdvertiser?=null
    private var scanner:BluetoothLeScanner?=null
    @Volatile private var chosen:String?=null
    private var advertising=false
    private var scanStarted=false
    private fun state(detail:String) {
        if(!closed) report(NearbyStatus(NearbyRoute.BLE,detail,
            devices.keys.sorted().map {NearbyPeer(it,"VORTEX BLE "+it.takeLast(8))},chosen,
            advertising && chosen?.let {devices.containsKey(it)}==true))
    }
    private val advertiseCallback=object:AdvertiseCallback(){
        override fun onStartSuccess(settings:AdvertiseSettings){scope.launch {advertising=true;state("BLE advertising and discovery")}}
        override fun onStartFailure(code:Int){scope.launch {advertising=false;state("BLE advertising failed: $code")}}
    }
    private val scanCallback=object:ScanCallback(){
        override fun onScanResult(type:Int,result:ScanResult){
            if(closed)return
            scope.launch {
                val id=result.device.address
                if(devices.size<32 || devices.containsKey(id)){devices[id]=result.device;seen[id]=SystemClock.elapsedRealtime()}
                state(if(advertising) "BLE peer discovery (not authenticated)" else "BLE advertisement pending")
            }
        }
        override fun onScanFailed(errorCode:Int){scope.launch{state("BLE scan failed: $errorCode")}}
    }
    private val serverCallback=object:BluetoothGattServerCallback(){
        override fun onServiceAdded(status:Int,service:BluetoothGattService){
            scope.launch {
                if(closed)return@launch
                if(status!=BluetoothGatt.GATT_SUCCESS){state("BLE service setup failed: $status");return@launch}
                try {
                    advertiser?.startAdvertising(AdvertiseSettings.Builder()
                        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setConnectable(true).build(),
                        AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(SERVICE_UUID)).build(),
                        advertiseCallback)
                    scanner?.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE_UUID)).build()),
                        ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(),scanCallback)
                    scanStarted=true
                } catch(e:Exception){state("BLE start failed: ${e.javaClass.simpleName}")}
            }
        }
        override fun onConnectionStateChange(device:BluetoothDevice,status:Int,newState:Int) {
            synchronized(partial){partial.remove(device.address)}
        }
        override fun onCharacteristicWriteRequest(device:BluetoothDevice,requestId:Int,characteristic:BluetoothGattCharacteristic,
            preparedWrite:Boolean,responseNeeded:Boolean,offset:Int,value:ByteArray){
            var result=BluetoothGatt.GATT_FAILURE
            var complete:ByteArray?=null
            if(!closed && characteristic.uuid==CHARACTERISTIC_UUID && !preparedWrite && offset==0 && responseNeeded){
                try {
                    synchronized(partial){
                        val now=SystemClock.elapsedRealtime()
                        partial.entries.removeAll{now-it.value.last>30000}
                        val id=device.address
                        if(partial.size>=4 && id !in partial)throw IllegalStateException("Receiver capacity")
                        val p=partial.getOrPut(id){Partial()}
                        p.last=now
                        complete=p.receiver.accept(value)
                        if(complete!=null){NearbyFrames.decode(complete!!);partial.remove(id)}
                    }
                    result=BluetoothGatt.GATT_SUCCESS
                } catch(_:Exception){synchronized(partial){partial.remove(device.address)}}
            }
            if(responseNeeded)runCatching{server?.sendResponse(device,requestId,result,0,null)}
            // GATT success confirms framing only, not OMEGA application acceptance.
            if(result==BluetoothGatt.GATT_SUCCESS)complete?.let(incoming)
        }
    }
    override fun start(){
        val bt=requireNotNull(adapter)
        require(bt.isEnabled && context.packageManager.hasSystemFeature("android.hardware.bluetooth_le"))
        advertiser=requireNotNull(bt.bluetoothLeAdvertiser)
        scanner=requireNotNull(bt.bluetoothLeScanner)
        server=requireNotNull(manager?.openGattServer(context,serverCallback))
        val service=BluetoothGattService(SERVICE_UUID,BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(BluetoothGattCharacteristic(CHARACTERISTIC_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE,BluetoothGattCharacteristic.PERMISSION_WRITE))
        require(server?.addService(service)==true)
        state("Starting GATT service")
        scope.launch {
            while(isActive){delay(10000);val now=SystemClock.elapsedRealtime()
                seen.entries.filter{now-it.value>45000}.forEach{seen.remove(it.key);devices.remove(it.key)}
                if(chosen!=null && chosen !in devices.keys)chosen=null
                state(if(advertising)"BLE peer discovery (not authenticated)" else "BLE unavailable")
            }
        }
    }
    override fun select(id:String){if(!closed && devices.containsKey(id)){chosen=id;state("BLE peer selected")}}
    override suspend fun send(batch:ByteArray):Boolean = withContext(Dispatchers.IO){
        val device=chosen?.let{devices[it]} ?: return@withContext false
        if(closed)return@withContext false
        val connected=CompletableDeferred<Boolean>()
        val mtu=CompletableDeferred<Int>()
        val discovered=CompletableDeferred<Boolean>()
        val disconnected=CompletableDeferred<Unit>()
        val written=java.util.concurrent.atomic.AtomicReference(CompletableDeferred<Boolean>())
        val callback=object:BluetoothGattCallback(){
            override fun onConnectionStateChange(gatt:BluetoothGatt,status:Int,newState:Int){
                if(status==BluetoothGatt.GATT_SUCCESS && newState==BluetoothProfile.STATE_CONNECTED)connected.complete(true)
                else if(newState==BluetoothProfile.STATE_DISCONNECTED || status!=BluetoothGatt.GATT_SUCCESS){
                    disconnected.complete(Unit);connected.complete(false);mtu.complete(23);discovered.complete(false);written.get().complete(false)
                }
            }
            override fun onMtuChanged(gatt:BluetoothGatt,value:Int,status:Int){mtu.complete(if(status==BluetoothGatt.GATT_SUCCESS)value else 23)}
            override fun onServicesDiscovered(gatt:BluetoothGatt,status:Int){discovered.complete(status==BluetoothGatt.GATT_SUCCESS)}
            override fun onCharacteristicWrite(gatt:BluetoothGatt,characteristic:BluetoothGattCharacteristic,status:Int){written.get().complete(status==BluetoothGatt.GATT_SUCCESS)}
        }
        var link:BluetoothGatt?=null
        try {
            withTimeout(120000){
                val gatt=device.connectGatt(context,false,callback,BluetoothDevice.TRANSPORT_LE) ?: return@withTimeout false
                link=gatt;activeGatt=gatt
                if(closed || !withTimeout(10000){connected.await()})return@withTimeout false
                val negotiated=if(gatt.requestMtu(517)) withTimeoutOrNull(5000){mtu.await()} ?: return@withTimeout false else 23
                if(disconnected.isCompleted || !gatt.discoverServices() || !withTimeout(10000){discovered.await()})return@withTimeout false
                val char=gatt.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID) ?: return@withTimeout false
                val limit=(negotiated-3).coerceIn(20,512)
                var offset=0
                while(offset<batch.size){
                    if(closed || disconnected.isCompleted)return@withTimeout false
                    val bytes=NearbyFrames.fragment(batch,offset,limit)
                    written.set(CompletableDeferred())
                    val queued=if(Build.VERSION.SDK_INT>=33)
                        gatt.writeCharacteristic(char,bytes,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS
                    else {char.writeType=BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;char.value=bytes;gatt.writeCharacteristic(char)}
                    if(!queued || !withTimeout(5000){written.get().await()})return@withTimeout false
                    offset+=bytes.size-5
                }
                true
            }
        } catch(e:TimeoutCancellationException){false}
        catch(e:CancellationException){throw e}
        catch(_:Exception){false}
        finally {runCatching{link?.disconnect()};runCatching{link?.close()};if(activeGatt===link)activeGatt=null}
    }
    override fun close(){
        closed=true;scope.cancel()
        runCatching{if(scanStarted)scanner?.stopScan(scanCallback)}
        runCatching{advertiser?.stopAdvertising(advertiseCallback)}
        runCatching{activeGatt?.disconnect()};runCatching{activeGatt?.close()};activeGatt=null
        runCatching{server?.close()};server=null
        synchronized(partial){partial.clear()};devices.clear();seen.clear()
    }
    companion object{
        val SERVICE_UUID:UUID=UUID.fromString("0000cafe-0000-1000-8000-00805f9b34fb")
        val CHARACTERISTIC_UUID:UUID=UUID.fromString("0000beef-0000-1000-8000-00805f9b34fb")
    }
}
