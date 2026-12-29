package com.chemscanner.omniscient.marrow.services

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.ui.SovereignMeshActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import timber.log.Timber
import java.io.File
import javax.inject.Inject

/**
 * SOVEREIGN CHAT FOREGROUND SERVICE v2.2 (STABLE GHOST).
 * AUTHORITY: ARCHITECT XILON.
 * MISSION: Zero-Trace RAM & CPU Persistence with Special Use clearance.
 */
@AndroidEntryPoint
class SovereignChatService : Service() {

    @Inject lateinit var iotBridge: QuantumIotBridge
    @Inject lateinit var globalKnowledge: GlobalKnowledgeRepository
    @Inject lateinit var shadowMesh: ShadowMeshService
    @Inject lateinit var p2pEngine: SovereignP2PEngine
    @Inject lateinit var starlinkService: StarlinkService

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val CHANNEL_ID = "SOVEREIGN_MESH_CHANNEL"
        private const val NOTIF_ID = 1001
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireWakeLock()
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SOVEREIGN:MESH_WAKE_LOCK").apply {
                setReferenceCounted(false)
                acquire(15 * 60 * 1000L)
            }
            Timber.i("SECURITY: CPU WakeLock Acquired.")
        } catch (e: Exception) { Timber.e(e) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!globalKnowledge.checkInitialLicenseState()) { stopSelf(); return START_NOT_STICKY }
        val notification = createNotification()
        try {
            if (Build.VERSION.SDK_INT >= 34) { // Android 14+
                // FIX: Sincronizăm tipul de serviciu cu Manifest-ul (specialUse)
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (e: Exception) { 
            Timber.e(e)
            stopSelf()
            return START_NOT_STICKY
        }

        shadowMesh.activateShadowMesh("SERVICE_START")
        startLicenseHeartbeat()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Timber.d("SECURITY: Task removed. Mesh continues in background.")
        super.onTaskRemoved(rootIntent)
    }

    private fun startLicenseHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                if (!globalKnowledge.checkInitialLicenseState()) { shadowMesh.deactivateShadowMesh(); stopSelf(); break }
                if (p2pEngine.engineRunning()) wakeLock?.acquire(15 * 60 * 1000L)
                else wakeLock?.let { if (it.isHeld) it.release() }
                delay(600000) // 10 min; bounded OS wake-lock lease
            }
        }
    }

    private fun createNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(this, 0, Intent(this, SovereignMeshActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("VORTEX GOLD CE — mesh service")
            .setContentText("Experimental local mesh service")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Sovereign Mesh Channel", NotificationManager.IMPORTANCE_LOW)
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        shadowMesh.deactivateShadowMesh()
        wakeLock?.let { if (it.isHeld) it.release() }
        serviceScope.cancel()
        super.onDestroy()
    }
}

