package com.chemscanner.omniscient.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.chemscanner.omniscient.marrow.services.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.delay

@AndroidEntryPoint
class PrivacyTransportActivity : ComponentActivity() {
    @Inject lateinit var tor: TorManager
    @Inject lateinit var optical: LiFiService
    @Inject lateinit var satellite: StarlinkMeshService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { PrivacyPanel() }
            }
        }
    }

    @Composable private fun PrivacyPanel() {
        val route by tor.route.collectAsState()
        val torStatus by tor.status.collectAsState()
        var host by remember { mutableStateOf(route?.onion ?: "") }
        var port by remember { mutableStateOf((route?.proxyPort ?: 9050).toString()) }
        var torFeedback by remember { mutableStateOf("") }
        var vpnStatus by remember { mutableStateOf(PlatformVpnController.status(this)) }
        var feedback by remember { mutableStateOf("") }
        var server by remember { mutableStateOf("") }
        var identity by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var ca by remember { mutableStateOf("") }
        var confirmDelete by remember { mutableStateOf(false) }
        val supported = PlatformVpnController.supported(this)

        fun startVpn() {
            if (Build.VERSION.SDK_INT < 30) return
            feedback = try { PlatformVpnController.start(this); "Startup requested; check Android connection status." }
            catch (_: Exception) { "Cannot start profile. Provision it and approve system consent." }
        }
        val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) startVpn()
            else feedback = "VPN consent not granted; not started"
        }
        LaunchedEffect(Unit) {
            while (true) { vpnStatus = PlatformVpnController.status(this@PrivacyTransportActivity); delay(1500) }
        }

        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Privacy transports", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { finish() }) { Text("Back to VORTEX") }
            Text("Onion transport", style = MaterialTheme.typography.titleLarge)
            Text(torStatus)
            Text("Requires a running local Tor SOCKS5 proxy, such as Orbot, and a peer onion service exposing VORTEX TCP 9992. Only selected text messages use this route. Local mesh discovery remains active; SOCKS5 does not attest proxy identity.")
            OutlinedTextField(host, { host = it.take(80) }, label = { Text("Peer v3 .onion host") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(port, { port = it.take(5) }, label = { Text("Local SOCKS5 port") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                if (tor.configure(host, port.toIntOrNull() ?: 0)) {
                    optical.toggleOpticalLink(false); satellite.disable()
                    torFeedback = "Route selected; use Test to verify SOCKS5 reachability."
                } else torFeedback = "Enter a v3 onion host and a valid port."
            }, modifier = Modifier.fillMaxWidth()) { Text("Select onion route") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = route != null, onClick = { tor.startTor() }) { Text("Test route") }
                OutlinedButton(enabled = route != null, onClick = { tor.stopTor(); torFeedback = "Local route restored" }) { Text("Disable onion") }
            }
            if (torFeedback.isNotEmpty()) Text(torFeedback)
            HorizontalDivider()
            Text("Platform VPN · IKEv2/IPsec", style = MaterialTheme.typography.titleLarge)
            Text(vpnStatus.description, color = if (vpnStatus.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text("Requires your compatible VPN server, EAP username/password and trusted server CA certificate. Android manages the VPN. This is not the former experimental PQ tunnel; it can affect other apps and local mesh connectivity. No app-enforced kill switch; use Android always-on/lockdown settings if required.")
            if (supported) {
                OutlinedTextField(server, { server = it.take(253) }, label = { Text("VPN server hostname") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(identity, { identity = it.take(253) }, label = { Text("IKE identity (from provider)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it.take(253) }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it.take(1024) }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(ca, { ca = it.take(65536) }, label = { Text("Trusted server CA certificate (PEM)") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                Button(enabled = listOf(server, identity, user, password, ca).all { it.isNotBlank() }, onClick = {
                    if (Build.VERSION.SDK_INT >= 30) {
                        try {
                            val intent = PlatformVpnController.provision(this@PrivacyTransportActivity, server.trim(), identity.trim(), user, password, ca)
                            password = ""; ca = ""
                            if (intent != null) consent.launch(intent) else startVpn()
                        } catch (_: Exception) { feedback = "Invalid VPN profile, certificate or system restriction." }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Provision and connect (Android consent)") }
                OutlinedButton(onClick = { startVpn() }, modifier = Modifier.fillMaxWidth()) { Text("Connect existing profile") }
                OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 30) feedback = try { PlatformVpnController.stop(this@PrivacyTransportActivity); "Stop requested" } catch (_: Exception) { "Stop rejected by Android" }
                }, modifier = Modifier.fillMaxWidth()) { Text("Disconnect VPN") }
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("Remove profile from Android") }
            }
            if (feedback.isNotEmpty()) Text(feedback)
            if (confirmDelete) AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Remove VPN profile?") },
                text = { Text("Android will remove the VORTEX VPN profile and stored credentials.") },
                confirmButton = { TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 30) feedback = try { PlatformVpnController.delete(this@PrivacyTransportActivity); "Profile removed" } catch (_: Exception) { "Android refused profile removal" }
                    confirmDelete = false
                }) { Text("Remove") } },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
            )
        }
    }
}
