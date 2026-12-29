package com.chemscanner.omniscient.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.marrow.services.ShadowMeshService
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.transport.BleLinkSession
import com.chemscanner.omniscient.transport.BleDeliveryReceipt
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Separate explicit BLE route; leaves the existing CE routing intact. */
@AndroidEntryPoint
class BleTransferActivity : ComponentActivity() {
    @Inject lateinit var shadowMesh: ShadowMeshService
    @Inject lateinit var repository: GlobalKnowledgeRepository
    private lateinit var link: BleLinkSession
    private var starting by mutableStateOf(false)
    private var started by mutableStateOf(false)
    private var result by mutableStateOf("")
    private var closed = false
    private val request = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!closed && ::link.isInitialized && link.hasPermissions()) startLink()
        else result = "Nearby permissions denied"
    }
    private fun startLink() {
        if (closed || starting || started) return
        started = true; starting = true
        lifecycleScope.launch {
            try { if (!link.start()) { started = false; result = "BLE not started; check radio, permission and advertising support" } }
            finally { starting = false }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!repository.checkInitialLicenseState()) { finish(); return }
        link = BleLinkSession(this) { envelope, receipt ->
            shadowMesh.decryptAndHandle(envelope, ShadowMeshService.MessageSource.BLE, onResult = { accepted ->
                runOnUiThread { if (!closed) result = if (accepted) "Verified shared-key chat received" else "Incoming envelope not accepted" }
            }, onBleReceipt = receipt)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val peers by link.peers.collectAsState()
                    val ready by link.ready.collectAsState()
                    val status by link.status.collectAsState()
                    val enabled by repository.shadowMeshStatus.collectAsState()
                    val secret by repository.activeSovereignSecret.collectAsState()
                    val group by repository.activeGroupId.collectAsState()
                    LaunchedEffect(enabled.isDarkRelayActive) {
                        if (!enabled.isDarkRelayActive) { link.stop(); finish() }
                    }
                    var selected by remember { mutableStateOf<String?>(null) }
                    var draft by remember { mutableStateOf("") }
                    var sending by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Bluetooth · direct link", style = MaterialTheme.typography.titleLarge)
                        Text("Open this screen on both phones. Select a nearby device and use the same chat key. No relay or Internet fallback. A group-key receipt confirms application acceptance, not the individual identity of the receiver.")
                        Text(status)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !ready && !started && !starting && !sending && !closed, onClick = {
                                if (link.hasPermissions()) startLink() else request.launch(BleLinkSession.permissions())
                            }) { Text("Start BLE") }
                            OutlinedButton(onClick = { link.stop(); finish() }) { Text("Close link") }
                        }
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(peers, key = { it }) { address ->
                                Row {
                                    RadioButton(selected = selected == address, onClick = { selected = address })
                                    Text(address, Modifier.padding(top = 12.dp))
                                }
                            }
                        }
                        OutlinedTextField(draft, { if (it.length <= 16000) draft = it },
                            label = { Text("Chat message") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                        Button(modifier = Modifier.fillMaxWidth(),
                            enabled = ready && !sending && enabled.isDarkRelayActive &&
                                (selected?.let { it in peers } == true) && WireGuard.validSecret(secret) && draft.isNotBlank(),
                            onClick = {
                                val peer = selected ?: return@Button
                                val text = draft; val key = secret; val target = group ?: "GLOBAL"
                                sending = true
                                lifecycleScope.launch {
                                    try {
                                        val envelope = withContext(Dispatchers.IO) {
                                            shadowMesh.encrypt("G_MSG|$target|$text", key)
                                        }
                                        val unchanged = repository.shadowMeshStatus.value.isDarkRelayActive &&
                                            repository.activeSovereignSecret.value == key &&
                                            (repository.activeGroupId.value ?: "GLOBAL") == target
                                        val delivery = if (unchanged && envelope != "ERROR_ENCRYPTING") {
                                            val root = WireGuard.secret(key)
                                            if (root == null) BleLinkSession.Delivery.FAILED else {
                                                val expected = try { BleDeliveryReceipt.create(root, envelope) }
                                                finally { root.fill(0) }
                                                try { link.send(peer, envelope, expected) }
                                                finally { expected.fill(0) }
                                            }
                                        } else BleLinkSession.Delivery.FAILED
                                        result = when (delivery) {
                                            BleLinkSession.Delivery.CONFIRMED -> "Group-key receipt verified; message accepted"
                                            BleLinkSession.Delivery.UNCONFIRMED -> "Delivery unknown; message may have arrived. Draft retained; retry may duplicate."
                                            BleLinkSession.Delivery.FAILED -> "Not submitted; draft retained"
                                        }
                                        if (delivery == BleLinkSession.Delivery.CONFIRMED) {
                                            repository.logEvent("MESH_SEND", text, 2, target, shadowMesh.getMyNodeId())
                                            if (draft == text) draft = ""
                                        }
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (_: Exception) { result = "BLE transfer failed or exceeded its limit; draft retained" }
                                    finally { sending = false }
                                }
                            }) { Text(if (sending) "Sending…" else "Send via BLE") }
                        if (result.isNotEmpty()) Text(result)
                    }
                }
            }
        }
    }
    override fun onStop() {
        super.onStop()
        // Stop when leaving the foreground, except Android permission dialogue
        // normally only pauses the activity. No background advertising/scanning.
        if (::link.isInitialized && (starting || link.ready.value)) { closed = true; link.stop(); finish() }
    }
    override fun onDestroy() {
        closed = true
        if (::link.isInitialized) link.stop()
        super.onDestroy()
    }
}

