package com.chemscanner.omniscient.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Explicit foreground, single-hop BLE link. Reuses the original GATT
 * scan/advertise/write design, with separate versioned UUIDs and bounded frames.
 * Receipt read is authenticated with the message group key after application acceptance.
 */
@SuppressLint("MissingPermission")
class BleLinkSession(context: Context, private val onEnvelope: (String, (ByteArray?) -> Unit) -> Unit) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(BluetoothManager::class.java)
    private val adapter get() = manager?.adapter
    private val serviceId = UUID.fromString("c03828e5-e17c-4c54-9cf0-5bc5e3918c10")
    private val characteristicId = UUID.fromString("c03828e5-e17c-4c54-9cf0-5bc5e3918c11")
    private val receiptId = UUID.fromString("c03828e5-e17c-4c54-9cf0-5bc5e3918c12")
    enum class Delivery { CONFIRMED, UNCONFIRMED, FAILED }
    private val receipts = ConcurrentHashMap<String, BleDeliveryReceipt.Slot>()
    private val active = AtomicBoolean(false)
    private val sending = AtomicBoolean(false)
    private val devices = ConcurrentHashMap<String, BluetoothDevice>()
    private val mtus = ConcurrentHashMap<String, Int>()
    private var receiver = GattFragmentCodec.Receiver()
    private var server: BluetoothGattServer? = null
    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    @Volatile private var client: BluetoothGatt? = null
    private val _peers = MutableStateFlow<List<String>>(emptyList())
    val peers = _peers.asStateFlow()
    private val _status = MutableStateFlow("Stopped")
    val status = _status.asStateFlow()
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private var added = CompletableDeferred<Boolean>()
    private var advertised = CompletableDeferred<Boolean>()

    companion object {
        fun permissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= 31) arrayOf(
                Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            ) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    fun hasPermissions() = permissions().all {
        ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            if (service?.uuid == serviceId) added.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val peer = device.address
            if (newState == BluetoothProfile.STATE_CONNECTED && active.get()) {
                if (mtus.size >= 8 && !mtus.containsKey(peer)) {
                    runCatching { server?.cancelConnection(device) }; return
                }
                mtus[peer] = 23
                receipts[peer] = BleDeliveryReceipt.Slot()
            } else {
                mtus.remove(peer); receipts.remove(peer); receiver.disconnect(peer)
            }
        }
        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            if (mtu in 23..517 && mtus.containsKey(device.address)) mtus[device.address] = mtu
        }
        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int,
            characteristic: BluetoothGattCharacteristic, preparedWrite: Boolean,
            responseNeeded: Boolean, offset: Int, value: ByteArray) {
            val mtu = mtus[device.address]
            val slot = receipts[device.address]
            val valid = active.get() && _ready.value && mtu != null && slot != null && !preparedWrite && offset == 0 &&
                responseNeeded && characteristic.uuid == characteristicId && value.size in 13..(mtu - 3)
            val ticket = if (valid) slot?.begin() else null
            if (responseNeeded) runCatching {
                server?.sendResponse(device, requestId,
                    if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, 0, null)
            }
            if (!valid || mtu == null || slot == null || ticket == null) return
            val envelope = receiver.accept(device.address, value, mtu, SystemClock.elapsedRealtime())
            if (envelope != null && active.get()) {
                // CE envelope JSON uses UTF-8. Authentication is performed by ShadowMeshService.
                onEnvelope(String(envelope, Charsets.UTF_8)) { receipt ->
                    if (active.get() && receipts[device.address] === slot && receipt != null)
                        slot.complete(ticket, receipt)
                }
            }
        }
        override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int,
            characteristic: BluetoothGattCharacteristic) {
            val slot = receipts[device.address]
            val valid = active.get() && _ready.value && slot != null &&
                characteristic.uuid == receiptId && offset == 0
            runCatching {
                server?.sendResponse(device, requestId,
                    if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE,
                    0, if (valid) slot?.read() else null)
            }
        }
    }
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!active.get() || devices.size >= 32 && !devices.containsKey(result.device.address)) return
            devices[result.device.address] = result.device
            _peers.value = devices.keys.toList().sorted()
        }
        override fun onScanFailed(errorCode: Int) {
            _status.value = "Scan failed ($errorCode); restart link"
            stop()
        }
    }
    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) { advertised.complete(true) }
        override fun onStartFailure(errorCode: Int) { advertised.complete(false) }
    }

    suspend fun start(): Boolean = withContext(Dispatchers.IO) {
        if (!hasPermissions() || !active.compareAndSet(false, true)) return@withContext false
        var success = false
        try {
            val a = adapter ?: return@withContext false
            if (!a.isEnabled) return@withContext false
            scanner = a.bluetoothLeScanner ?: return@withContext false
            advertiser = a.bluetoothLeAdvertiser ?: return@withContext false
            added = CompletableDeferred(); advertised = CompletableDeferred()
            receiver = GattFragmentCodec.Receiver()
            val g = manager?.openGattServer(app, serverCallback) ?: return@withContext false
            server = g
            val service = BluetoothGattService(serviceId, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            service.addCharacteristic(BluetoothGattCharacteristic(characteristicId,
                BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE))
            service.addCharacteristic(BluetoothGattCharacteristic(receiptId,
                BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ))
            if (!g.addService(service) || withTimeoutOrNull(8_000) { added.await() } != true || !active.get())
                return@withContext false
            advertiser?.startAdvertising(AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
                .setConnectable(true).build(),
                AdvertiseData.Builder().addServiceUuid(ParcelUuid(serviceId)).build(), advertiseCallback)
            if (withTimeoutOrNull(8_000) { advertised.await() } != true || !active.get()) return@withContext false
            scanner?.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceId)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build(), scanCallback)
            _ready.value = active.get(); success = _ready.value
            _status.value = if (success) "BLE ready; select discovered peer" else "Stopped"
            success
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
        finally { if (!success) { stop(); _status.value = "BLE unavailable / permission, radio or hardware failure" } }
    }

    suspend fun send(peer: String, envelope: String, expectedReceipt: ByteArray): Delivery = withContext(Dispatchers.IO) {
        if (expectedReceipt.size != BleDeliveryReceipt.SIZE || !active.get() || !_ready.value || !hasPermissions() || !sending.compareAndSet(false, true))
            return@withContext Delivery.FAILED
        var gatt: BluetoothGatt? = null
        var attemptedWrite = false
        var allWrites = false
        try {
            val device = devices[peer] ?: return@withContext Delivery.FAILED
            val connected = CompletableDeferred<Boolean>()
            val mtuResult = CompletableDeferred<Int>()
            val services = CompletableDeferred<Boolean>()
            val writeResult = AtomicReference(CompletableDeferred<Boolean>())
            val readResult = AtomicReference(CompletableDeferred<ByteArray?>())
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                        connected.complete(false); mtuResult.complete(-1); services.complete(false); writeResult.get().complete(false); readResult.get().complete(null)
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) connected.complete(true)
                }
                override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                    mtuResult.complete(if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23)
                }
                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { services.complete(status == BluetoothGatt.GATT_SUCCESS) }
                @Suppress("DEPRECATION")
                override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                    if (Build.VERSION.SDK_INT < 33 && c.uuid == receiptId)
                        readResult.get().complete(if (status == BluetoothGatt.GATT_SUCCESS) c.value?.clone() else null)
                }
                override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                    if (c.uuid == receiptId) readResult.get().complete(if (status == BluetoothGatt.GATT_SUCCESS) value.clone() else null)
                }
                override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                    if (c.uuid == characteristicId) writeResult.get().complete(status == BluetoothGatt.GATT_SUCCESS)
                }
            }
            val connection = device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
                ?: return@withContext Delivery.FAILED
            gatt = connection; client = connection
            if (withTimeoutOrNull(10_000) { connected.await() } != true || !active.get()) return@withContext Delivery.FAILED
            val mtu = if (connection.requestMtu(517)) withTimeoutOrNull(8_000) { mtuResult.await() } ?: -1 else 23
            if (mtu !in 23..517 || !active.get()) return@withContext Delivery.FAILED
            if (!connection.discoverServices() || withTimeoutOrNull(8_000) { services.await() } != true)
                return@withContext Delivery.FAILED
            val characteristic = connection.getService(serviceId)?.getCharacteristic(characteristicId)
                ?: return@withContext Delivery.FAILED
            val frames = GattFragmentCodec.encode(envelope.toByteArray(Charsets.UTF_8), mtu)
            val sent = withTimeoutOrNull(50_000) {
                for (frame in frames) {
                    if (!active.get()) return@withTimeoutOrNull false
                    val acknowledgement = CompletableDeferred<Boolean>(); writeResult.set(acknowledgement)
                    val queued = if (Build.VERSION.SDK_INT >= 33)
                        connection.writeCharacteristic(characteristic, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                    else {
                        @Suppress("DEPRECATION")
                        characteristic.value = frame
                        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        @Suppress("DEPRECATION")
                        connection.writeCharacteristic(characteristic)
                    }
                    if (queued) attemptedWrite = true
                    if (!queued || withTimeoutOrNull(5_000) { acknowledgement.await() } != true)
                        return@withTimeoutOrNull false
                }
                true
            } == true
            allWrites = sent
            if (!sent) {
                _status.value = "BLE interrupted; delivery not confirmed"
                return@withContext if (attemptedWrite) Delivery.UNCONFIRMED else Delivery.FAILED
            }
            val receiptCharacteristic = connection.getService(serviceId)?.getCharacteristic(receiptId)
            val confirmed = if (receiptCharacteristic == null) false else withTimeoutOrNull(12_000) {
                while (active.get()) {
                    val response = CompletableDeferred<ByteArray?>()
                    readResult.set(response)
                    if (!connection.readCharacteristic(receiptCharacteristic)) return@withTimeoutOrNull false
                    val value = withTimeoutOrNull(3_000) { response.await() } ?: return@withTimeoutOrNull false
                    if (BleDeliveryReceipt.matches(expectedReceipt, value)) return@withTimeoutOrNull true
                    if (!(value.size == 1 && value[0] == 0.toByte())) return@withTimeoutOrNull false
                    delay(300)
                }
                false
            } == true
            _status.value = if (confirmed) "Group-key receipt verified" else "GATT written; delivery not confirmed"
            if (confirmed) Delivery.CONFIRMED else Delivery.UNCONFIRMED
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (attemptedWrite || allWrites) Delivery.UNCONFIRMED else Delivery.FAILED }
        finally {
            runCatching { gatt?.disconnect() }; runCatching { gatt?.close() }
            if (client === gatt) client = null
            sending.set(false)
        }
    }

    fun stop() {
        active.set(false); _ready.value = false
        added.complete(false); advertised.complete(false)
        runCatching { scanner?.stopScan(scanCallback) }; scanner = null
        runCatching { advertiser?.stopAdvertising(advertiseCallback) }; advertiser = null
        runCatching { client?.disconnect() }; runCatching { client?.close() }; client = null
        runCatching { server?.close() }; server = null
        mtus.clear(); receipts.clear(); devices.clear(); _peers.value = emptyList(); _status.value = "Stopped"
    }
}

