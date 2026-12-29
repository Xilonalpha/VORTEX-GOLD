package com.chemscanner.omniscient.ui

import android.Manifest
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.transport.ExplicitTransportRouter
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.marrow.repository.SystemEvent
import com.chemscanner.omniscient.marrow.repository.SovereignGroup
import com.chemscanner.omniscient.marrow.services.*
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

@AndroidEntryPoint
class SovereignMeshActivity : ComponentActivity() {

    @Inject lateinit var shadowMesh: ShadowMeshService
    @Inject lateinit var globalKnowledge: GlobalKnowledgeRepository
    @Inject lateinit var iotBridge: QuantumIotBridge
    @Inject lateinit var lifiService: LiFiService
    @Inject lateinit var heliosSync: HeliosSyncService
    @Inject lateinit var voiceEngine: SovereignVoiceEngine
    @Inject lateinit var blockchainNotary: BlockchainNotaryService
    @Inject lateinit var externalBridge: ExternalBridgeService
    @Inject lateinit var starlinkMesh: StarlinkMeshService
    @Inject lateinit var torManager: TorManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        
        if (!globalKnowledge.checkInitialLicenseState()) { finish(); return }
        val serviceIntent = Intent(this, SovereignChatService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)
        
        shadowMesh.activateShadowMesh("USER_INTERACTION_CHAT")
        
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color.Black,
                surface = Color.Black,
                onSurface = Color.White
            )) {
                Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
                    SovereignMeshScreen(
                        shadowMesh = shadowMesh,
                        globalKnowledge = globalKnowledge,
                        lifiService = lifiService,
                        heliosSync = heliosSync,
                        iotBridge = iotBridge,
                        voiceEngine = voiceEngine,
                        blockchainNotary = blockchainNotary,
                        externalBridge = externalBridge,
                        starlinkMesh = starlinkMesh,
                        torManager = torManager
                    ) { finish() }
                }
            }
        }
    }

    override fun onPause() {
        voiceEngine.stopShadowVoiceLink()
        voiceEngine.cancelRecording()
        super.onPause()
    }
}

@Composable
fun SovereignTerminalInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    textColor: Color = Color(0xFFFFFFFF),
    singleLine: Boolean = true,
    enabled: Boolean = true,
    secret: Boolean = false
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(if(enabled) Color(0xFF111111) else Color(0xFF0A0A0A), RoundedCornerShape(8.dp))
            .border(1.dp, if(enabled) accentColor.copy(alpha = 0.5f) else Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = if(enabled) accentColor else Color.Gray, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(placeholder, color = Color(0xFF666666), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                BasicTextField(
                    value = value,
                    onValueChange = if(enabled) onValueChange else { {} },
                    visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    textStyle = TextStyle(
                        color = if(enabled) textColor else Color.Gray,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    ),
                    cursorBrush = SolidColor(accentColor),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = singleLine,
                    maxLines = if (singleLine) 1 else 6,
                    enabled = enabled
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SovereignMeshScreen(
    shadowMesh: ShadowMeshService,
    globalKnowledge: GlobalKnowledgeRepository,
    lifiService: LiFiService,
    heliosSync: HeliosSyncService,
    iotBridge: QuantumIotBridge,
    voiceEngine: SovereignVoiceEngine,
    blockchainNotary: BlockchainNotaryService,
    externalBridge: ExternalBridgeService,
    starlinkMesh: StarlinkMeshService,
    torManager: TorManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val meshMessages by globalKnowledge.chatMessages.collectAsState()
    val activeSecret by globalKnowledge.activeSovereignSecret.collectAsState()
    val isLiFiActive by lifiService.isLinkActive.collectAsState()
    val isStarlinkActive by starlinkMesh.isMeshActive.collectAsState()
    val satelliteStatus by starlinkMesh.status.collectAsState()
    val satellitePeer by starlinkMesh.peer.collectAsState()
    val onionRoute by torManager.route.collectAsState()
    val onionReady by torManager.isTorReady.collectAsState()
    var platformVpnConnected by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            platformVpnConnected = PlatformVpnController.status(context).connected
            kotlinx.coroutines.delay(2000)
        }
    }
    val satelliteResult by starlinkMesh.lastResult.collectAsState()
    val opticalOutgoing by lifiService.outgoing.collectAsState()
    val legacyOpticalPages by lifiService.legacyPages.collectAsState()
    var showOptical by remember { mutableStateOf(false) }
    var showSatellite by remember { mutableStateOf(false) }
    var satelliteAddress by remember { mutableStateOf("") }
    val meshStatus by globalKnowledge.shadowMeshStatus.collectAsState()
    
    val sovereignGroups by globalKnowledge.sovereignGroups.collectAsState()
    val activeGroupId by globalKnowledge.activeGroupId.collectAsState()
    val knownPeers by blockchainNotary.activePeers.collectAsState()
    
    val licenseType by globalKnowledge.licenseType.collectAsState()
    val myId = remember { shadowMesh.getMyNodeId() }

    var showCreateGroup by remember { mutableStateOf(false) }
    var showJoinGroup by remember { mutableStateOf(false) }
    var inviteCodeInput by remember { mutableStateOf("") }
    var joinSecretInput by remember { mutableStateOf("") }
    var newGroupName by remember { mutableStateOf("") }
    var newGroupSecret by remember { mutableStateOf("") }

    var messageText by remember { mutableStateOf("") }
    var submittingText by remember { mutableStateOf(false) }
    var sovereignSecret by remember(activeSecret) { mutableStateOf(activeSecret) }
    var transferProgress by remember { mutableFloatStateOf(0f) }
    var isRecording by remember { mutableStateOf(false) }
    
    val shadowLinkActive by voiceEngine.isShadowLinkActive.collectAsState()
    val selectedRoute = ExplicitTransportRouter.select(isLiFiActive, satellitePeer != null, onionRoute != null)
    val localMediaAllowed = ExplicitTransportRouter.mediaAllowed(meshStatus.isDarkRelayActive, isLiFiActive, satellitePeer != null, onionRoute != null)
    var voicePermissionRoute by remember { mutableStateOf<String?>(null) }
    var voicePermissionKey by remember { mutableStateOf<String?>(null) }
    var showPurgeConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(localMediaAllowed, activeGroupId, sovereignSecret) {
        voiceEngine.stopShadowVoiceLink()
        voiceEngine.cancelRecording()
        isRecording = false
    }

    // FIXED FILTERING LOGIC: Isolation for Global, Group and Private chats
    val filteredMessages = remember(meshMessages, activeGroupId) {
        meshMessages.filter { msg ->
            when {
                // Case 1: GLOBAL MESH
                activeGroupId == null -> msg.groupId == "GLOBAL"
                
                // Case 2: SOVEREIGN GROUPS
                activeGroupId?.startsWith("GRP_") == true -> msg.groupId == activeGroupId
                
                // Case 3: PRIVATE PEER CHAT
                else -> {
                    // Message is from peer to me
                    (msg.senderId == activeGroupId && msg.groupId == myId) ||
                    // Message is from me to peer
                    (msg.senderId == myId && msg.groupId == activeGroupId)
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) Toast.makeText(context, "Acces refuzat.", Toast.LENGTH_SHORT).show()
    }

    val voicePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pendingKey = voicePermissionKey
        if (granted && localMediaAllowed && pendingKey != null && pendingKey == sovereignSecret && voicePermissionRoute == activeGroupId && WireGuard.validSecret(pendingKey))
            voiceEngine.startShadowVoiceLink(pendingKey, activeGroupId)
        else Toast.makeText(context, "Microphone unavailable or channel changed; tap again", Toast.LENGTH_SHORT).show()
        voicePermissionKey = null; voicePermissionRoute = null
    }

    LaunchedEffect(opticalOutgoing) {
        if (opticalOutgoing != null) {
            showOptical = false
            context.startActivity(Intent(context, OpticalTransferActivity::class.java).putExtra("send", true))
        }
    }

    if (showPurgeConfirmation) {
        AlertDialog(
            onDismissRequest = { showPurgeConfirmation = false },
            title = { Text("Delete local data?") },
            text = { Text("This action clears local VORTEX data. It cannot be undone.") },
            confirmButton = { TextButton(onClick = {
                shadowMesh.deactivateShadowMesh()
                globalKnowledge.purgeAllSovereignData()
                showPurgeConfirmation = false
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { showPurgeConfirmation = false }) { Text("Cancel") } }
        )
    }

    if (showOptical) {
        AlertDialog(
            onDismissRequest = { showOptical = false },
            title = { Text("Optical link · screen / camera") },
            text = {
                Column {
                    Text("No torch flashing. Send a chat message to display encrypted QR pages, or scan pages on the second phone. Both phones need the same chat key. No Internet required.")
                    TextButton(onClick = { lifiService.setLegacyPages(!legacyOpticalPages) }, enabled = opticalOutgoing == null) {
                        Text(if (legacyOpticalPages) "Legacy CE pages selected (tap for smaller pages)" else "Smaller QR pages selected (tap for CE compatibility)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    torManager.stopTor()
                    starlinkMesh.disable()
                    lifiService.toggleOpticalLink(true)
                    showOptical = false
                    context.startActivity(Intent(context, OpticalTransferActivity::class.java))
                }) { Text("Scan pages") }
            },
            dismissButton = {
                TextButton(onClick = {
                    lifiService.toggleOpticalLink(!isLiFiActive)
                    if (!isLiFiActive) { starlinkMesh.disable(); torManager.stopTor() }
                    showOptical = false
                }) { Text(if (isLiFiActive) "Disable optical" else "Enable optical") }
            }
        )
    }

    if (showSatellite) {
        AlertDialog(
            onDismissRequest = { showSatellite = false },
            title = { Text("Satellite IP transport") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(satelliteStatus.description)
                    Text(satelliteResult)
                    Text("Requires a carrier-provided unrestricted satellite Internet route and a reachable VORTEX peer on TCP 9992. Starlink router Wi-Fi is ordinary networking. No direct ISL or SOS access.")
                    OutlinedTextField(value = satelliteAddress, onValueChange = { satelliteAddress = it }, label = { Text("Peer IPv4 / IPv6 address") }, singleLine = true)
                    if (satellitePeer != null) Text("Configured peer: $satellitePeer")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (starlinkMesh.configurePeer(satelliteAddress)) {
                        torManager.stopTor()
                        lifiService.toggleOpticalLink(false)
                        showSatellite = false
                    } else Toast.makeText(context, "Valid IP and Android 15+ required", Toast.LENGTH_LONG).show()
                }) { Text("Use satellite route") }
            },
            dismissButton = {
                TextButton(onClick = { starlinkMesh.disable(); torManager.stopTor(); lifiService.toggleOpticalLink(false); showSatellite = false }) { Text("Use local mesh") }
            }
        )
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    var iotConnected by remember { mutableStateOf(iotBridge.isConnected()) }
    LaunchedEffect(Unit) {
        while(true) {
            iotConnected = iotBridge.isConnected()
            kotlinx.coroutines.delay(5000)
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            if (localMediaAllowed && WireGuard.validSecret(sovereignSecret)) {
                shadowMesh.sendSovereignFile(it, sovereignSecret, activeGroupId) { progress: Float ->
                    transferProgress = progress
                }
            }
        }
    }

    LaunchedEffect(sovereignSecret) {
        // FIX: Actualizăm Master Secret doar dacă NU suntem într-un grup fix
        if ((WireGuard.validSecret(sovereignSecret) || sovereignSecret.isEmpty()) && sovereignSecret != activeSecret && (activeGroupId == null || !activeGroupId!!.startsWith("GRP_"))) {
            globalKnowledge.updateSovereignSecret(sovereignSecret)
        }
    }

    if (showCreateGroup) {
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            containerColor = Color(0xFF0A0A0A),
            title = { Text("INITIALIZE SOVEREIGN GROUP", color = Color.Cyan, fontSize = 14.sp, fontWeight = FontWeight.Black) },
            text = {
                Column {
                    SovereignTerminalInput(newGroupName, { newGroupName = it }, "GROUP NAME", Color.Cyan)
                    Spacer(Modifier.height(8.dp))
                    SovereignTerminalInput(newGroupSecret, { newGroupSecret = it }, "32-byte group key", Color.Yellow, secret = true)
                    TextButton(onClick = { newGroupSecret = WireGuard.randomSecret() }) { Text("Generate group key") }
                    val groupClipboard = LocalClipboardManager.current
                    TextButton(enabled = WireGuard.validSecret(newGroupSecret), onClick = { groupClipboard.setText(AnnotatedString(newGroupSecret)) }) { Text("Copy group key") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newGroupName.isNotBlank() && WireGuard.validSecret(newGroupSecret)) {
                        globalKnowledge.createGroup(newGroupName, newGroupSecret)
                        showCreateGroup = false
                        newGroupName = ""
                        newGroupSecret = ""
                    }
                }) { Text("ACTIVATE", color = Color.Green) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroup = false }) { Text("CANCEL", color = Color.Red) }
            }
        )
    }

    if (showJoinGroup) {
        AlertDialog(
            onDismissRequest = { showJoinGroup = false },
            containerColor = Color(0xFF0A0A0A),
            title = { Text("JOIN SOVEREIGN GROUP", color = Color.Cyan, fontSize = 14.sp, fontWeight = FontWeight.Black) },
            text = {
                Column {
                    SovereignTerminalInput(inviteCodeInput, { inviteCodeInput = it }, "PASTE INVITE CODE", Color.Cyan)
                    Spacer(Modifier.height(8.dp))
                    SovereignTerminalInput(joinSecretInput, { joinSecretInput = it }, "32-byte group key", Color.Yellow, secret = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (globalKnowledge.joinGroupViaInvite(inviteCodeInput, joinSecretInput)) {
                        showJoinGroup = false
                        inviteCodeInput = ""
                        joinSecretInput = ""
                    } else {
                        Toast.makeText(context, "INVALID JOIN PARAMETERS", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("DECRYPT & JOIN", color = Color.Green) }
            },
            dismissButton = {
                TextButton(onClick = { showJoinGroup = false }) { Text("CANCEL", color = Color.Red) }
            }
        )
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    title = { 
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("VORTEX GOLD CE ALPHA", color = Color.Cyan, fontSize = 15.sp, fontWeight = FontWeight.Black)
                            val displayStatus = if (meshStatus.isDarkRelayActive) {
                                "LOCAL ENGINE | DISCOVERED: ${meshStatus.ghostNodes} | ID: ${myId.take(8)}"
                            } else "SEARCHING SIGNAL..."
                            Text(displayStatus, color = if(meshStatus.isDarkRelayActive) Color.Green else Color.Red, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                    },
                    actions = {
                        IconButton(onClick = { 
                            if (meshStatus.isDarkRelayActive) shadowMesh.deactivateShadowMesh() 
                            else shadowMesh.activateShadowMesh("USER_MANUAL")
                        }) {
                            Icon(Icons.Default.Waves, null, tint = if (meshStatus.isDarkRelayActive) Color.Green else Color.Red)
                        }

                        IconButton(enabled = localMediaAllowed, onClick = {
                            if (!shadowLinkActive) {
                                if (WireGuard.validSecret(sovereignSecret)) {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                                        voiceEngine.startShadowVoiceLink(sovereignSecret, activeGroupId)
                                    else {
                                        voicePermissionKey = sovereignSecret; voicePermissionRoute = activeGroupId
                                        voicePermission.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                } else {
                                    Toast.makeText(context, "XILON KEY REQUIRED", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                voiceEngine.stopShadowVoiceLink()
                            }
                        }) {
                            Icon(Icons.Default.RecordVoiceOver, "Local live voice", tint = if (shadowLinkActive) Color.Magenta else Color.Gray)
                        }

                        IconButton(onClick = { showOptical = true }) {
                            Icon(Icons.Default.Lightbulb, "Optical screen-camera mode", tint = if (isLiFiActive) Color.Yellow else Color.Gray)
                        }
                        
                        IconButton(onClick = { satelliteAddress = satellitePeer ?: ""; showSatellite = true }) {
                            Icon(Icons.Default.SatelliteAlt, "Satellite route status", tint = when {
                                satellitePeer != null && isStarlinkActive -> Color.Cyan
                                satellitePeer != null -> Color.Yellow
                                else -> Color.Gray
                            })
                        }

                        IconButton(onClick = { context.startActivity(Intent(context, PrivacyTransportActivity::class.java)) }) {
                            Icon(Icons.Default.Security, "Onion / IKEv2 VPN", tint = when {
                                platformVpnConnected -> Color.Green
                                onionRoute != null && onionReady -> Color.Cyan
                                onionRoute != null -> Color.Yellow
                                else -> Color.Gray
                            })
                        }

                        IconButton(onClick = { showPurgeConfirmation = true }) {
                            Icon(Icons.Default.DeleteForever, "Delete local data", tint = Color.Red)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Black)
                )
                
                Text(when (selectedRoute) {
                    ExplicitTransportRouter.Route.OPTICAL -> "OPTICAL · QR screen-camera"
                    ExplicitTransportRouter.Route.SATELLITE -> "SATELLITE · " + if (isStarlinkActive) "network available" else "network unavailable"
                    ExplicitTransportRouter.Route.ONION -> "ONION · configured SOCKS5 route"
                    ExplicitTransportRouter.Route.CONFLICT -> "ROUTE CONFLICT · select only one transport"
                    ExplicitTransportRouter.Route.LOCAL_MESH -> "LOCAL · VORTEX P2P"
                }, color = if (selectedRoute == ExplicitTransportRouter.Route.CONFLICT) Color.Yellow else Color.Cyan, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp))
                TextButton(onClick = { context.startActivity(Intent(context, ContactTrustActivity::class.java)) }) {
                    Text("Identity · verified contacts")
                }
                TextButton(onClick = { context.startActivity(Intent(context, BleTransferActivity::class.java)) }) {
                    Text("Bluetooth · direct link")
                }
                TextButton(onClick = { context.startActivity(Intent(context, WifiDirectActivity::class.java)) }) {
                    Text("Wi-Fi Direct · P2P group")
                }
                TextButton(onClick = { context.startActivity(Intent(context, AcousticTransferActivity::class.java)) }) {
                    Text("Acoustic · audible modem")
                }
                TextButton(onClick = { context.startActivity(Intent(context, TorchProbeActivity::class.java)) }) {
                    Text("Torch · hardware probe")
                }
                if (platformVpnConnected) Text("VPN · Android reports IKEv2 connected", color = Color.Green, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp))
                Text("ALPHA · Shared-key chat, not audited end-to-end privacy", color = Color.Yellow,
                    fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth().background(Color.Black).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { SovereignChip("GLOBAL MESH", activeGroupId == null) { globalKnowledge.setActiveGroup(null) } }
                    
                    items(sovereignGroups) { group ->
                        SovereignChip(
                            text = group.groupName.uppercase(),
                            isSelected = activeGroupId == group.groupId,
                            onLongClick = {
                                val code = globalKnowledge.generateInviteCode(group.groupId)
                                clipboardManager.setText(AnnotatedString(code))
                                Toast.makeText(context, "Invite Code Copied!", Toast.LENGTH_SHORT).show()
                            }
                        ) { globalKnowledge.setActiveGroup(group.groupId) }
                    }

                    items(knownPeers.filter { it != myId }) { peerId ->
                        SovereignChip(
                            text = "PEER ROUTE: ${peerId.take(10)}",
                            isSelected = activeGroupId == peerId,
                            color = Color.Green
                        ) { globalKnowledge.setActiveGroup(peerId) }
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = Color.Black, modifier = Modifier.imePadding()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (transferProgress > 0f && transferProgress < 1f) {
                        LinearProgressIndicator(
                            progress = { transferProgress },
                            modifier = Modifier.fillMaxWidth().height(2.dp).padding(bottom = 8.dp),
                            color = Color.Cyan,
                            trackColor = Color.DarkGray
                        )
                    }

                    val isInGroup = activeGroupId?.startsWith("GRP_") == true
                    SovereignTerminalInput(
                        value = sovereignSecret,
                        onValueChange = { sovereignSecret = it },
                        placeholder = if(isInGroup) "GROUP KEY (PROTECTED)" else "PASTE 43-character shared key",
                        accentColor = if(isInGroup) Color.Gray else Color.Yellow,
                        textColor = if(isInGroup) Color.Gray else Color(0xFFFFFF00),
                        icon = if(isInGroup) Icons.Default.Https else Icons.Default.Lock,
                        enabled = !isInGroup,
                        secret = true
                    )
                    
                    if (!isInGroup) {
                        Row {
                            TextButton(onClick = { sovereignSecret = WireGuard.randomSecret() }) { Text("Generate key") }
                            val clipboard = LocalClipboardManager.current
                            TextButton(enabled = WireGuard.validSecret(sovereignSecret), onClick = {
                                clipboard.setText(AnnotatedString(sovereignSecret))
                                Toast.makeText(context, "Key copied; share privately and clear clipboard", Toast.LENGTH_LONG).show()
                            }) { Text("Copy key") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = localMediaAllowed && WireGuard.validSecret(sovereignSecret), onClick = { fileLauncher.launch("*/*") }) { Icon(Icons.Default.AttachFile, "Local mesh attachments", tint = if (localMediaAllowed) Color.Cyan else Color.Gray) }
                        
                        SovereignTerminalInput(
                            value = messageText,
                            onValueChange = { messageText = it },
                            placeholder = "TYPE MESSAGE...",
                            accentColor = if (isRecording) Color.Red else Color.Cyan,
                            textColor = Color(0xFFFFFFFF),
                            modifier = Modifier.weight(1f),
                            singleLine = false
                        )
                        
                        if (messageText.isBlank()) {
                            IconButton(
                                onClick = { },
                                enabled = localMediaAllowed && WireGuard.validSecret(sovereignSecret),
                                modifier = Modifier.pointerInteropFilter {
                                    if (!localMediaAllowed || !WireGuard.validSecret(sovereignSecret)) return@pointerInteropFilter false
                                    when (it.action) {
                                        MotionEvent.ACTION_DOWN -> {
                                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                                isRecording = voiceEngine.startRecording()
                                            } else { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                                        }
                                        MotionEvent.ACTION_CANCEL -> { isRecording = false; voiceEngine.cancelRecording() }
                                        MotionEvent.ACTION_UP -> {
                                            if (isRecording) {
                                                isRecording = false
                                                val file = voiceEngine.stopRecording()
                                                if (file != null && WireGuard.validSecret(sovereignSecret)) {
                                                    shadowMesh.sendSovereignVoice(file, sovereignSecret, activeGroupId)
                                                } else file?.delete()
                                            }
                                        }
                                    }
                                    true
                                }
                            ) {
                                Icon(Icons.Default.Mic, null, tint = if (isRecording) Color.Red else Color.Cyan, modifier = Modifier.size(if (isRecording) 32.dp else 24.dp))
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (messageText.isNotBlank() && WireGuard.validSecret(sovereignSecret)) {
                                        val draft = messageText
                                        submittingText = true
                                        shadowMesh.sendSovereignMessage(draft, sovereignSecret, isLiFiActive, false, activeGroupId) { submitted ->
                                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                submittingText = false
                                                if (submitted && messageText == draft) messageText = ""
                                                if (!submitted) Toast.makeText(context, "Message not submitted; draft retained", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                },
                                enabled = !submittingText && WireGuard.validSecret(sovereignSecret) && meshStatus.isDarkRelayActive &&
                                    selectedRoute != ExplicitTransportRouter.Route.CONFLICT &&
                                    (!isLiFiActive || opticalOutgoing == null) && (satellitePeer == null || isStarlinkActive)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, null, tint = if (WireGuard.validSecret(sovereignSecret)) Color.Cyan else Color.Gray)
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().background(Color.Black).padding(padding)) {
            if (filteredMessages.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("NO PACKETS DETECTED IN THIS CHANNEL", color = Color.DarkGray, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(), 
                contentPadding = PaddingValues(16.dp), 
                verticalArrangement = Arrangement.spacedBy(10.dp), 
                reverseLayout = true
            ) {
                items(filteredMessages.reversed()) { msg -> MeshMessageBubble(msg, shadowMesh) }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SovereignChip(text: String, isSelected: Boolean, color: Color = Color.Cyan, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Surface(
        color = if (isSelected) color.copy(0.1f) else Color.Transparent,
        shape = RoundedCornerShape(4.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isSelected) color else Color.DarkGray),
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {})
    ) {
        Text(text = text, color = if (isSelected) color else Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

@Composable
fun SovereignAvatar(text: String, color: Color) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(color.copy(alpha = 0.15f), CircleShape)
            .border(1.dp, color.copy(alpha = 0.4f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text.uppercase(), color = color, fontSize = 13.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun MeshMessageBubble(event: SystemEvent, shadowMesh: ShadowMeshService) {
    val myId = shadowMesh.getMyNodeId()
    val isIncoming = event.senderId != null && event.senderId != myId
    val isFile = event.module == "FILE_TRANSFER" || event.module == "FILE_SEND" || event.description.contains("Fișier")
    val isVoice = event.module == "VOICE_RECV" || event.module == "VOICE_SEND"
    val isSystem = event.module == "SHADOW_MESH" || event.module == "SECURITY" || event.module == "STEALTH_GRID" || event.module == "VPN_RELAY"

    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val timeStr = timeFormat.format(Date(event.timestamp))

    val accentColor = when {
        isSystem -> Color.Magenta
        isVoice -> Color.Yellow
        isFile -> Color.Green
        isIncoming -> Color.Cyan
        else -> Color.Cyan
    }

    val bubbleColor = when {
        isSystem -> Color(0xFF1E001E)
        isIncoming -> Color(0xFF0D1B2A)
        else -> Color(0xFF1B263B)
    }

    val alignment = if (isIncoming) Alignment.Start else Alignment.End
    val shape = if (isIncoming) RoundedCornerShape(2.dp, 16.dp, 16.dp, 16.dp) else RoundedCornerShape(16.dp, 2.dp, 16.dp, 16.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isIncoming) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.Bottom
    ) {
        if (isIncoming) {
            SovereignAvatar(event.senderId?.take(1) ?: "?", Color.Cyan)
            Spacer(Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = alignment,
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Text(
                text = if (isIncoming) "PEER: ${event.senderId?.take(8)}" else "YOU [${myId.take(8)}]",
                color = accentColor.copy(alpha = 0.6f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 4.dp, start = if (isIncoming) 4.dp else 0.dp, end = if (!isIncoming) 4.dp else 0.dp)
            )

            Surface(
                color = bubbleColor,
                shape = shape,
                border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.3f)),
                shadowElevation = 4.dp
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isVoice) {
                            Icon(Icons.Default.PlayArrow, null, tint = accentColor, modifier = Modifier.size(24.dp).clickable { shadowMesh.playLastVoice() })
                            Spacer(Modifier.width(8.dp))
                        }
                        Column {
                            Text(
                                text = when {
                                    isSystem -> "SYSTEM PROTOCOL"
                                    isVoice -> "VOICE STREAM"
                                    isFile -> "DATA STREAM"
                                    else -> "DECRYPTED PACKET"
                                }, 
                                color = accentColor, 
                                fontSize = 8.sp, 
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (isVoice) "VOICE PACKET [TAP TO PLAY]" else event.description, 
                                color = Color.White, 
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    
                    Row(
                        modifier = Modifier.padding(top = 6.dp).align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = timeStr, color = Color.Gray.copy(alpha = 0.7f), fontSize = 9.sp)
                        if (!isIncoming && !isSystem) {
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Default.Check, null, tint = Color.Green.copy(alpha = 0.7f), modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }

        if (!isIncoming) {
            Spacer(Modifier.width(8.dp))
            SovereignAvatar("U", if(isSystem) Color.Gray else Color.Magenta)
        }
    }
}







