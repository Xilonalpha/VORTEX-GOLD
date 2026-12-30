package com.chemscanner.omniscient.marrow.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import timber.log.Timber
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.inject.Inject

/**
 * SOVEREIGN VPN v5.3 (ARCHITECT XILON - PERSISTENCE EDITION).
 * MISSION: Secure Tunneling without breaking Local Mesh Mesh.
 * AUTHORITY: ARCHITECT XILON.
 */
@AndroidEntryPoint
class SovereignVpnService : VpnService() {

    @Inject lateinit var globalKnowledge: GlobalKnowledgeRepository
    @Inject lateinit var shadowMesh: ShadowMeshService
    @Inject lateinit var iotBridge: QuantumIotBridge
    @Inject lateinit var starlinkService: StarlinkService

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var isVpnActive = false
    private val random = SecureRandom()

    private var isUnderTerrestrialSurveillance = true

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startSovereignForeground()
        observeSatelliteStatus()
    }

    /**
     * STABLE PERSISTENCE: Task removed no longer kills the process.
     * Identity is preserved to prevent discovery breakage.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Timber.d("SECURITY: Task removed. Maintaining VPN Tunnel and Mesh in background.")
        // NOTA: Am eliminat killProcess pentru a menține stabilitatea comunicării.
        super.onTaskRemoved(rootIntent)
    }

    private fun observeSatelliteStatus() {
        serviceScope.launch {
            starlinkService.isSatelliteActive.collectLatest { active ->
                isUnderTerrestrialSurveillance = !active
                val status = if (active) "SPACE-LINK ACTIVE" else "TERRESTRIAL SURVEILLANCE ACTIVE"
                globalKnowledge.logEvent("VPN_SECURITY", "Network Shift: $status", if (active) 5 else 3)

                if (active) {
                    starlinkService.getSatelliteNetwork()?.let { satelliteNet ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                            setUnderlyingNetworks(arrayOf(satelliteNet))
                            Timber.i("VPN_SECURITY: Tunnel routed via Starlink Satellite Network.")
                        }
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                        setUnderlyingNetworks(null)
                    }
                }
            }
        }
    }

    private fun startSovereignForeground() {
        val notification = createNotification()
        val notificationId = 104
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(notificationId, notification)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, "MARROW_VPN")
            .setContentTitle("Sovereign VPN Active")
            .setContentText("Experimental VPN relay (unvalidated)")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("MARROW_VPN", "Marrow VPN Service", NotificationManager.IMPORTANCE_LOW)
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopVpn(); return START_NOT_STICKY }
        startVpn()
        return START_STICKY
    }

    private fun relayValidated(): Boolean = false // No authenticated IP relay implementation in original.

    private fun startVpn() {
        if (!relayValidated()) {
            globalKnowledge.logEvent("VPN_SECURITY", "VPN relay not validated; system traffic unchanged.", 2)
            stopSelf()
            return
        }
        if (isVpnActive) return
        isVpnActive = true
        iotBridge.setVpnCallback { data -> writeResponseToTunnel(data) }

        serviceScope.launch {
            try {
                val builder = Builder()
                    .addAddress("10.0.0.2", 24)
                    .addAddress("fd00:7869:6c6f:6e::2", 64)
                    .addRoute("0.0.0.0", 0)
                    .addRoute("::", 0)
                    .addDnsServer("9.9.9.9")
                    .setSession("XILON_GHOST_TUNNEL")
                    .setMtu(1350)
                    .setBlocking(true)
                    .allowBypass() // Permite aplicațiilor de sistem să ocolească VPN-ul pentru LAN

                try { builder.addDisallowedApplication(packageName) } catch (e: Exception) {}

                vpnInterface = builder.establish()
                if (vpnInterface != null) {
                    if (starlinkService.isSatelliteActive.value) {
                        starlinkService.getSatelliteNetwork()?.let {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                                setUnderlyingNetworks(arrayOf(it))
                            }
                        }
                    }
                    runRealVpnLoop()
                } else { stopVpn() }
            } catch (e: Exception) { stopVpn() }
        }
    }

    private suspend fun runRealVpnLoop() = withContext(Dispatchers.IO) {
        val tunnel = vpnInterface ?: return@withContext
        val inChannel = FileInputStream(tunnel.fileDescriptor).channel
        val buffer = ByteBuffer.allocate(65535)
        
        while (isVpnActive && isActive) {
            try {
                buffer.clear()
                val length = inChannel.read(buffer)
                if (length > 0) {
                    buffer.flip()
                    val packet = ByteArray(length)
                    buffer.get(packet)
                    val finalPacket = if (isUnderTerrestrialSurveillance) applyTerrestrialObfuscation(packet) else packet
                    iotBridge.tunnelVpnPacket(finalPacket)
                } else if (length == 0) { yield() }
            } catch (e: Exception) { if (isVpnActive) yield() }
        }
    }

    private fun applyTerrestrialObfuscation(packet: ByteArray): ByteArray {
        val noiseSize = random.nextInt(128) + 64
        val noise = ByteArray(noiseSize).apply { random.nextBytes(this) }
        val decoyHeader = "D_STREAM_V3|".toByteArray()
        return decoyHeader + packet + noise
    }

    private fun writeResponseToTunnel(data: ByteArray) {
        serviceScope.launch(Dispatchers.IO) {
            try {
                vpnInterface?.let {
                    val outChannel = FileOutputStream(it.fileDescriptor).channel
                    val buffer = ByteBuffer.wrap(data)
                    while (buffer.hasRemaining()) { outChannel.write(buffer) }
                }
            } catch (e: Exception) { Timber.e(e) }
        }
    }

    private fun stopVpn() {
        isVpnActive = false
        try { vpnInterface?.close() } catch (e: Exception) {}
        vpnInterface = null
        serviceScope.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
