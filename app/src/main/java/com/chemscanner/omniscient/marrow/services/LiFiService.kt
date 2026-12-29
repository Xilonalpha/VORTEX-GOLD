package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THE SOVEREIGN LIFI SERVICE v2.3 (MANUAL CONTROL ONLY).
 * AUTHORITY: ARCHITECT XILON.
 * MISSION: Photon-based communication - ONLY WHEN REQUESTED.
 * FIXED: Removed auto-activation logic that caused unwanted starts.
 */
@Singleton
class LiFiService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val shadowMesh: Lazy<ShadowMeshService>
) : SensorEventListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var sensorManager: SensorManager? = null
    private var lightSensor: Sensor? = null
    private var cameraManager: CameraManager? = null
    private var cameraId: String? = null

    private val _isLinkActive = MutableStateFlow(false)
    val isLinkActive = _isLinkActive.asStateFlow()

    private var lastLux = 0f
    private val bitBuffer = StringBuilder()
    private var transmissionJob: Job? = null
    private val torchLock = Any()
    private val MAX_OPTICAL_PAYLOAD = 128
    
    private var lastBitSampleTime = 0L
    private val BIT_INTERVAL_MS = 60L 
    
    private val START_MARKER = "L1_START|"
    private val END_MARKER = "|L1_END"

    init {
        sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
        cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        
        try {
            cameraId = cameraManager?.cameraIdList?.firstOrNull { id ->
                val chars = cameraManager?.getCameraCharacteristics(id)
                chars?.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: Exception) { 
            Timber.e(e, "LiFi Hardware Initialization Missing") 
        }
    }

    @Synchronized
    fun toggleOpticalLink(active: Boolean) {
        synchronized(torchLock) { _isLinkActive.value = active }
        if (active) {
            // Doar aici activăm ascultarea senzorului
            sensorManager?.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_FASTEST)
            globalKnowledge.logEvent("LIFI", "Link optic ACTIVAT manual. Senzor activ.", 5)
        } else {
            transmissionJob?.cancel()
            // Oprim tot
            sensorManager?.unregisterListener(this)
            setFlash(false)
            globalKnowledge.logEvent("LIFI", "Link optic DEZACTIVAT. Senzor oprit.", 2)
        }
    }

    @Synchronized
    fun transmitData(payload: String) {
        // Dacă linkul nu este activ manual, NU trimitem nimic fotonic
        if (cameraId == null || transmissionJob?.isCompleted == false || !_isLinkActive.value) return
        if (payload.length > MAX_OPTICAL_PAYLOAD || payload.any { it.code > 127 }) {
            globalKnowledge.logEvent("LIFI", "Optical frame too large or unsupported; transmission skipped.", 2)
            return
        }
        
        transmissionJob = scope.launch {
            try {
                // Sync Handshake (Scurt)
                repeat(2) { setFlash(true); delay(100); setFlash(false); delay(100) }
                delay(200) 
                
                val fullPayload = "$START_MARKER$payload$END_MARKER"
                fullPayload.forEach { char ->
                    val binary = Integer.toBinaryString(char.code).padStart(8, '0')
                    binary.forEach { bit ->
                        ensureActive()
                        setFlash(bit == '1')
                        delay(BIT_INTERVAL_MS)
                    }
                }
                globalKnowledge.logEvent("LIFI", "Date transmise optic.", 4)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { 
                Timber.e(e, "LiFi Transmission Fault")
            } 
            finally { 
                setFlash(false)
            }
        }
    }

    private fun setFlash(on: Boolean) {
        synchronized(torchLock) {
            if (on && !_isLinkActive.value) return
            try { cameraId?.let { cameraManager?.setTorchMode(it, on) } } catch (e: Exception) { Timber.w(e, "Optical torch operation failed") }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        // Dacă link-ul nu este activ, ignorăm orice schimbare de lumină
        if (!_isLinkActive.value || event == null) return
        
        val currentLux = event.values[0]
        val now = System.currentTimeMillis()
        val delta = currentLux - lastLux
        lastLux = currentLux

        if (now - lastBitSampleTime < BIT_INTERVAL_MS - 10) return 
        lastBitSampleTime = now

        // Citire biți
        if (delta > 20f) bitBuffer.append("1") 
        else if (delta < -20f) bitBuffer.append("0")

        if (bitBuffer.length >= 8) {
            try {
                val char = Integer.parseInt(bitBuffer.toString(), 2).toChar()
                handleIncomingChar(char)
            } catch (e: Exception) { }
            bitBuffer.clear()
        }
    }

    private var incomingMessageBuffer = StringBuilder()
    private fun handleIncomingChar(char: Char) {
        incomingMessageBuffer.append(char)
        val current = incomingMessageBuffer.toString()
        
        if (current.contains(START_MARKER) && current.contains(END_MARKER)) {
            val extracted = current.substringAfter(START_MARKER).substringBefore(END_MARKER)
            scope.launch {
                shadowMesh.get().decryptAndHandle(extracted)
                incomingMessageBuffer.setLength(0)
            }
        }
        
        if (incomingMessageBuffer.length > 2000) incomingMessageBuffer.setLength(0)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
