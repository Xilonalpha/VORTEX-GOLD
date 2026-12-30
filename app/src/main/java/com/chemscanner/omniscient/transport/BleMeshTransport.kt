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
    private val incoming:suspend (ByteArray)->ByteArray?
): NearbyAdapter {
    private val manager=context.getSystemService(BluetoothManager::class.java)
    private val adapter=manager?.adapter
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val devices=ConcurrentHashMap<String,BluetoothDevice>()
    private val seen=ConcurrentHashMap<String,Long>()
    private data class Partial(val receiver:NearbyFrames.Receiver=NearbyFrames.Receiver(),var last:Long=0)
    private val partial=HashMap<String,Partial>()
    private val receipts=ConcurrentHashMap<String,ByteArray>()
    private val sessions=ConcurrentHashMap<String,Long>()
    private val sequence=java.util.concurrent.atomic.AtomicLong()

    @Volatile private var closed=false
    @Volatile private var server:BluetoothGattServer?=null
    @Volatile private var activeGatt:BluetoothGatt?=null
    private var advertiser:BluetoothLeAdvertiser?=null
    private var scanner:BluetoothLeScanner?=null
    @Volatile private var chosen:String?=null
    private var advertising=false
    private var scanStarted=false
    @Volatile private var serviceAdded=CompletableDeferred<Int>()
    @Volatile private var advertiseResult=CompletableDeferred<Int>()
    private var receiveDetail="receiver starting"
    private var scanDetail="scanner starting"
    private fun state(detail:String) {
        if(!closed) report(NearbyStatus(NearbyRoute.BLE,detail,
            devices.keys.sorted().map {NearbyPeer(it,"VORTEX BLE "+it.takeLast(8))},chosen,
            scanStarted && chosen?.let {devices.containsKey(it)}==true))
    }
    private val advertiseCallback=object:AdvertiseCallback(){
        override fun onStartSuccess(settings:AdvertiseSettings){scope.launch {advertising=true;advertiseResult.complete(-1);receiveDetail="receiver advertising";state("$scanDetail • $receiveDetail")}}
        override fun onStartFailure(code:Int){scope.launch {advertising=false;advertiseResult.complete(code);receiveDetail="advertise failed ($code)";state("$scanDetail • $receiveDetail")}}
    }
    private val scanCallback=object:ScanCallback(){
        override fun onScanResult(type:Int,result:ScanResult){
            if(closed)return
            scope.launch {
                val id=result.device.address
                if(devices.size<32 || devices.containsKey(id)){devices[id]=result.device;seen[id]=SystemClock.elapsedRealtime()}
                state("Select nearby VORTEX • $receiveDetail")
            }
        }
        override fun onScanFailed(errorCode:Int){scope.launch{scanStarted=false;scanDetail="scan failed ($errorCode)";state("$scanDetail • $receiveDetail")}}
    }
    private val serverCallback=object:BluetoothGattServerCallback(){
        override fun onServiceAdded(status:Int,service:BluetoothGattService){
            if(service.uuid==SERVICE_UUID)serviceAdded.complete(status)
        }
        override fun onConnectionStateChange(device:BluetoothDevice,status:Int,newState:Int) {
            synchronized(partial){partial.remove(device.address)}
            receipts.remove(device.address)
            if(newState==BluetoothProfile.STATE_CONNECTED && sessions.size<16) sessions[device.address]=sequence.incrementAndGet()
            else sessions.remove(device.address)
        }
        override fun onCharacteristicWriteRequest(device:BluetoothDevice,requestId:Int,characteristic:BluetoothGattCharacteristic,
            preparedWrite:Boolean,responseNeeded:Boolean,offset:Int,value:ByteArray){
            var result=BluetoothGatt.GATT_FAILURE
            var complete:ByteArray?=null
            if(!closed && sessions.containsKey(device.address) && characteristic.uuid==CHARACTERISTIC_UUID && !preparedWrite && offset==0 && responseNeeded){
                try {
                    synchronized(partial){
                        val now=SystemClock.elapsedRealtime()
                        partial.entries.removeAll{now-it.value.last>30000}
                        val id=device.address
                        if(value.firstOrNull()==1.toByte()) receipts.remove(id)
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
            if(result==BluetoothGatt.GATT_SUCCESS)complete?.let { batch ->
                val key=device.address
                val session=sessions[key]
                scope.launch(Dispatchers.IO){
                    val receipt=incoming(batch)
                    if(receipt!=null && receipt.size==16 && session!=null && sessions[key]==session && !closed)receipts[key]=receipt
                }
            }
        }
        override fun onCharacteristicReadRequest(device:BluetoothDevice,requestId:Int,offset:Int,characteristic:BluetoothGattCharacteristic){
            val receipt=receipts[device.address]
            val valid=!closed && characteristic.uuid==RECEIPT_UUID && offset==0
            runCatching{server?.sendResponse(device,requestId,if(valid)BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE,0,if(valid) receipt ?: byteArrayOf() else null)}
        }
    }
    override fun start(){
        val bt=adapter
        if(bt==null||!context.packageManager.hasSystemFeature("android.hardware.bluetooth_le")){
            state("BLE unavailable: hardware unsupported");return
        }
        scope.launch {
            if(!bt.isEnabled){state("Bluetooth is off — enable Bluetooth, then retry BLE");return@launch}
            // Scan independently of peripheral advertising; some phones support central role only.
            try{
                scanner=bt.bluetoothLeScanner
                if(scanner==null)scanDetail="BLE scanner unavailable"
                else{
                    scanner?.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE_UUID)).build()),
                        ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(),scanCallback)
                    scanStarted=true;scanDetail="discovering peers"
                }
            }catch(e:Exception){scanDetail="scan: ${e.message ?: e.javaClass.simpleName}"}
            state("$scanDetail • $receiveDetail")
            try{
                advertiser=bt.bluetoothLeAdvertiser
                if(advertiser==null){receiveDetail="receive unsupported (no advertiser)"}
                else{
                    var registered=false
                    repeat(3){attempt->
                        if(registered||closed)return@repeat
                        runCatching{server?.close()};server=null
                        serviceAdded=CompletableDeferred()
                        server=manager?.openGattServer(context,serverCallback)
                        val service=BluetoothGattService(SERVICE_UUID,BluetoothGattService.SERVICE_TYPE_PRIMARY)
                        service.addCharacteristic(BluetoothGattCharacteristic(CHARACTERISTIC_UUID,
                            BluetoothGattCharacteristic.PROPERTY_WRITE,BluetoothGattCharacteristic.PERMISSION_WRITE))
                        service.addCharacteristic(BluetoothGattCharacteristic(RECEIPT_UUID,
                            BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ))
                        registered=server?.addService(service)==true &&
                            withTimeoutOrNull(6000){serviceAdded.await()}==BluetoothGatt.GATT_SUCCESS
                        if(!registered){receiveDetail="GATT setup retry ${attempt+1}/3";state("$scanDetail • $receiveDetail");delay(1000L*(attempt+1))}
                    }
                    if(registered){
                        repeat(3){attempt->
                            if(advertising||closed)return@repeat
                            advertiseResult=CompletableDeferred()
                            advertiser?.startAdvertising(AdvertiseSettings.Builder()
                                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setConnectable(true).build(),
                                AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(SERVICE_UUID)).build(),advertiseCallback)
                            if(withTimeoutOrNull(6000){advertiseResult.await()}!=-1){
                                runCatching{advertiser?.stopAdvertising(advertiseCallback)}
                                delay(1200L*(attempt+1))
                            }
                        }
                        if(!advertising)receiveDetail="BLE receive unavailable (advertising failed)"
                    }else receiveDetail="BLE receive unavailable (GATT setup failed)"
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){receiveDetail="BLE receive: ${e.message ?: e.javaClass.simpleName}"}
            state("$scanDetail • $receiveDetail")
            while(isActive&&!closed){
                delay(10000);val now=SystemClock.elapsedRealtime()
                if(!bt.isEnabled){scanStarted=false;advertising=false;chosen=null;devices.clear();state("Bluetooth turned off — retry BLE");break}
                seen.entries.filter{now-it.value>45000}.forEach{seen.remove(it.key);devices.remove(it.key)}
                if(chosen!=null && chosen !in devices.keys)chosen=null
                state("$scanDetail • $receiveDetail")
            }
        }
    }
    override fun select(id:String){if(!closed && devices.containsKey(id)){chosen=id;state("BLE peer selected")}}
    override suspend fun send(batch:ByteArray):ByteArray? = withContext(Dispatchers.IO){
        val device=chosen?.let{devices[it]} ?: return@withContext null
        if(closed)return@withContext null
        val connected=CompletableDeferred<Boolean>()
        val mtu=CompletableDeferred<Int>()
        val discovered=CompletableDeferred<Boolean>()
        val disconnected=CompletableDeferred<Unit>()
        val written=java.util.concurrent.atomic.AtomicReference(CompletableDeferred<Boolean>())
        val read=java.util.concurrent.atomic.AtomicReference(CompletableDeferred<ByteArray>())
        val callback=object:BluetoothGattCallback(){
            override fun onConnectionStateChange(gatt:BluetoothGatt,status:Int,newState:Int){
                if(status==BluetoothGatt.GATT_SUCCESS && newState==BluetoothProfile.STATE_CONNECTED)connected.complete(true)
                else if(newState==BluetoothProfile.STATE_DISCONNECTED || status!=BluetoothGatt.GATT_SUCCESS){
                    disconnected.complete(Unit);connected.complete(false);mtu.complete(23);discovered.complete(false);written.get().complete(false);read.get().complete(byteArrayOf())
                }
            }
            override fun onMtuChanged(gatt:BluetoothGatt,value:Int,status:Int){mtu.complete(if(status==BluetoothGatt.GATT_SUCCESS)value else 23)}
            override fun onServicesDiscovered(gatt:BluetoothGatt,status:Int){discovered.complete(status==BluetoothGatt.GATT_SUCCESS)}
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(gatt:BluetoothGatt,characteristic:BluetoothGattCharacteristic,status:Int){
                if(Build.VERSION.SDK_INT<33)read.get().complete(if(status==BluetoothGatt.GATT_SUCCESS)characteristic.value ?: byteArrayOf() else byteArrayOf())
            }
            override fun onCharacteristicRead(gatt:BluetoothGatt,characteristic:BluetoothGattCharacteristic,value:ByteArray,status:Int){
                read.get().complete(if(status==BluetoothGatt.GATT_SUCCESS)value else byteArrayOf())
            }
            override fun onCharacteristicWrite(gatt:BluetoothGatt,characteristic:BluetoothGattCharacteristic,status:Int){written.get().complete(status==BluetoothGatt.GATT_SUCCESS)}
        }
        var link:BluetoothGatt?=null
        try {
            withTimeout(145000){
                val gatt=device.connectGatt(context,false,callback,BluetoothDevice.TRANSPORT_LE) ?: return@withTimeout null
                link=gatt;activeGatt=gatt
                if(closed || !withTimeout(10000){connected.await()})return@withTimeout null
                val negotiated=if(gatt.requestMtu(517)) withTimeoutOrNull(5000){mtu.await()} ?: return@withTimeout null else 23
                if(disconnected.isCompleted || !gatt.discoverServices() || !withTimeout(10000){discovered.await()})return@withTimeout null
                val char=gatt.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID) ?: return@withTimeout null
                val limit=(negotiated-3).coerceIn(20,512)
                var offset=0
                while(offset<batch.size){
                    if(closed || disconnected.isCompleted)return@withTimeout null
                    val bytes=NearbyFrames.fragment(batch,offset,limit)
                    written.set(CompletableDeferred())
                    val queued=if(Build.VERSION.SDK_INT>=33)
                        gatt.writeCharacteristic(char,bytes,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS
                    else {char.writeType=BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;char.value=bytes;gatt.writeCharacteristic(char)}
                    if(!queued || !withTimeout(5000){written.get().await()})return@withTimeout null
                    offset+=bytes.size-5
                }
                val receiptChar=gatt.getService(SERVICE_UUID)?.getCharacteristic(RECEIPT_UUID) ?: return@withTimeout null
                withTimeoutOrNull(20000){
                    var tag:ByteArray?=null
                    while(isActive && !disconnected.isCompleted && !closed){
                        read.set(CompletableDeferred())
                        if(!gatt.readCharacteristic(receiptChar))break
                        val value=withTimeoutOrNull(5000){read.get().await()} ?: break
                        if(value.size==16){tag=value;break}
                        delay(300)
                    }
                    tag
                }
            }
        } catch(e:TimeoutCancellationException){null}
        catch(e:CancellationException){throw e}
        catch(e:Exception){withContext(Dispatchers.Main.immediate){state("BLE send failed: ${e.message ?: e.javaClass.simpleName}")};null}
        finally {runCatching{link?.disconnect()};runCatching{link?.close()};if(activeGatt===link)activeGatt=null}
    }
    override fun close(){
        closed=true;scope.cancel()
        runCatching{if(scanStarted)scanner?.stopScan(scanCallback)}
        runCatching{advertiser?.stopAdvertising(advertiseCallback)}
        runCatching{activeGatt?.disconnect()};runCatching{activeGatt?.close()};activeGatt=null
        runCatching{server?.close()};server=null
        synchronized(partial){partial.clear()};devices.clear();seen.clear();receipts.clear();sessions.clear()
    }
    companion object{
        val SERVICE_UUID:UUID=UUID.fromString("0000cafe-0000-1000-8000-00805f9b34fb")
        val RECEIPT_UUID:UUID=UUID.fromString("0000bef0-0000-1000-8000-00805f9b34fb")
        val CHARACTERISTIC_UUID:UUID=UUID.fromString("0000beef-0000-1000-8000-00805f9b34fb")
    }
}
