package com.chemscanner.omniscient

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.marrow.services.SovereignChatService
import com.chemscanner.omniscient.ui.LicenseActivity
import com.chemscanner.omniscient.ui.SovereignMeshActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var globalKnowledge: GlobalKnowledgeRepository

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        // După ce primim (sau nu) permisiunea de notificare, încercăm să pornim serviciul
        proceedWithStartup()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Android 13+ cere permisiune explicită pentru notificări (necesară pentru Foreground Service)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != 
                PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                proceedWithStartup()
            }
        } else {
            proceedWithStartup()
        }
    }

    private fun proceedWithStartup() {
        // Verificăm dacă aplicația are licența activată
        if (globalKnowledge.isLicensed.value) {
            startSovereignService()
            val intent = Intent(this, SovereignMeshActivity::class.java)
            startActivity(intent)
        } else {
            val intent = Intent(this, LicenseActivity::class.java)
            startActivity(intent)
        }
        finish()
    }

    private fun startSovereignService() {
        val serviceIntent = Intent(this, SovereignChatService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        } catch (e: Exception) {
            // Log errors but prevent crash
        }
    }
}
