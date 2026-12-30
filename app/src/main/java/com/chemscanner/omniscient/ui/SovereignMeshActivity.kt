package com.chemscanner.omniscient.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.provider.Settings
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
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
import com.chemscanner.omniscient.transport.NearbyRoute
import com.chemscanner.omniscient.transport.NtnPolicy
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
    @Inject lateinit var directCalls: DirectCallService
    @Inject lateinit var torManager: TorManager

    private var pickingNearbyFile=false
    private var restoreLocalRoute:NearbyRoute?=null
    private val pickerHandler=android.os.Handler(android.os.Looper.getMainLooper())
    private val pickerTimeout=Runnable{if(pickingNearbyFile){pickingNearbyFile=false;shadowMesh.nearby.stop()}}
    fun beginNearbyPicker(){pickingNearbyFile=true;pickerHandler.removeCallbacks(pickerTimeout);pickerHandler.postDelayed(pickerTimeout,120000)}
    fun finishNearbyPicker(){pickingNearbyFile=false;pickerHandler.removeCallbacks(pickerTimeout)}
    override fun onDestroy(){finishNearbyPicker();shadowMesh.nearby.stop();shadowMesh.resumeLocalDiscovery();super.onDestroy()}
    override fun onStart(){
        super.onStart()
        restoreLocalRoute?.let{ route ->
            restoreLocalRoute=null
            if(globalKnowledge.shadowMeshStatus.value.isDarkRelayActive){shadowMesh.pauseLocalDiscovery();shadowMesh.nearby.start(route)}
        }
    }
    override fun onStop() {
        if(!pickingNearbyFile && shadowMesh.nearby.status.value.route !in listOf(NearbyRoute.SATELLITE,NearbyRoute.INTERNET_TEST)){
            val route=shadowMesh.nearby.status.value.route
            restoreLocalRoute=route.takeIf{it==NearbyRoute.AUTO_LOCAL||it==NearbyRoute.WIFI_AWARE}
            shadowMesh.nearby.stop()
        }
        lifiService.toggleOpticalLink(false)
        voiceEngine.stopShadowVoiceLink()
        directCalls.hangup()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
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
                        directCalls = directCalls,
                        torManager = torManager
                    ) { finish() }
                }
            }
        }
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
                    visualTransformation = if(secret) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = if(secret) KeyboardOptions(keyboardType=KeyboardType.Password) else KeyboardOptions.Default,
                    enabled = enabled
                )
            }
        }
    }
}

@SuppressLint("MissingPermission") // Nearby permissions checked before radio operations.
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
    directCalls: DirectCallService,
    torManager: TorManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val meshMessages by globalKnowledge.chatMessages.collectAsState()
    val activeSecret by globalKnowledge.activeSovereignSecret.collectAsState()
    val isLiFiActive by lifiService.isLinkActive.collectAsState()
    val isStarlinkActive by starlinkMesh.isMeshActive.collectAsState()
    val gridActive by iotBridge.gridActive.collectAsState()
    val meshStatus by globalKnowledge.shadowMeshStatus.collectAsState()
    val nearbyStatus by shadowMesh.nearby.status.collectAsState()
    val originalRoute = nearbyStatus.route == NearbyRoute.ORIGINAL
    val ntnRoute = nearbyStatus.route==NearbyRoute.SATELLITE || nearbyStatus.route==NearbyRoute.INTERNET_TEST
    val ntnQueued by shadowMesh.ntnQueued.collectAsState()
    val omniRoute=nearbyStatus.route==NearbyRoute.AUTO_LOCAL
    val relayQueued by shadowMesh.relayQueued.collectAsState()
    val relayContacts by shadowMesh.relayContacts.collectAsState()
    val relayExhausted by shadowMesh.relayExhausted.collectAsState()
    val omniQueued by shadowMesh.omniQueued.collectAsState()
    val queuedRoute=ntnRoute||omniRoute
    val physicalRoute = nearbyStatus.route == NearbyRoute.OPTICAL || nearbyStatus.route == NearbyRoute.ACOUSTIC || queuedRoute || nearbyStatus.route==NearbyRoute.SATELLITE_MULTICAST
    var consentRoute by remember { mutableStateOf<NearbyRoute?>(null) }
    var allowCharged by remember { mutableStateOf(false) }
    var pendingRoute by remember { mutableStateOf(NearbyRoute.ORIGINAL) }
    var sendingNearby by remember { mutableStateOf(false) }
    val bluetoothEnable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode==Activity.RESULT_OK)shadowMesh.nearby.start(NearbyRoute.BLE)
        else Toast.makeText(context,"Bluetooth remains off",Toast.LENGTH_SHORT).show()
    }
    val wifiSettings=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        if(pendingRoute==NearbyRoute.WIFI_DIRECT||pendingRoute==NearbyRoute.WIFI_AWARE)shadowMesh.nearby.start(pendingRoute)
    }
    fun beginRoute(route:NearbyRoute){
        if(route==NearbyRoute.BLE){
            val bt=context.getSystemService(BluetoothManager::class.java)?.adapter
            if(bt!=null&&!bt.isEnabled){
                runCatching{bluetoothEnable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))}
                    .onFailure{Toast.makeText(context,"Enable Bluetooth in Settings, then retry",Toast.LENGTH_LONG).show()}
                return
            }
        }
        if(route==NearbyRoute.WIFI_DIRECT||route==NearbyRoute.WIFI_AWARE){
            val wifi=context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            if(wifi?.isWifiEnabled==false){
                runCatching{wifiSettings.launch(Intent(Settings.ACTION_WIFI_SETTINGS))}
                return
            }
            val location=context.getSystemService(android.location.LocationManager::class.java)
            val enabled=if(Build.VERSION.SDK_INT>=28)location?.isLocationEnabled==true else
                runCatching{Settings.Secure.getInt(context.contentResolver,Settings.Secure.LOCATION_MODE)!=Settings.Secure.LOCATION_MODE_OFF}.getOrDefault(false)
            if(!enabled&&(route==NearbyRoute.WIFI_DIRECT||Build.VERSION.SDK_INT<33)){
                Toast.makeText(context,"Android Wi-Fi discovery requires Location enabled",Toast.LENGTH_LONG).show()
                runCatching{wifiSettings.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))}
                return
            }
        }
        shadowMesh.nearby.start(route)
    }
    val nearbyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val route=pendingRoute
        if(route==NearbyRoute.AUTO_LOCAL||shadowMesh.nearby.permissions(route).all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED}) beginRoute(route)
        else Toast.makeText(context, "Nearby permissions denied", Toast.LENGTH_SHORT).show()
    }
    fun selectRoute(route: NearbyRoute) {
        if (route == NearbyRoute.ORIGINAL) { shadowMesh.nearby.stop();shadowMesh.resumeLocalDiscovery(); return }
        if(route==NearbyRoute.SATELLITE||route==NearbyRoute.INTERNET_TEST){allowCharged=false;consentRoute=route;return}
        if(route!=NearbyRoute.AUTO_LOCAL&&route!=NearbyRoute.SATELLITE_MULTICAST&&route!=NearbyRoute.WIFI_AWARE)shadowMesh.resumeLocalDiscovery()
        if (!meshStatus.isDarkRelayActive) shadowMesh.activateShadowMesh("NEARBY")
        if(route==NearbyRoute.AUTO_LOCAL||route==NearbyRoute.SATELLITE_MULTICAST||route==NearbyRoute.WIFI_AWARE)shadowMesh.pauseLocalDiscovery()
        lifiService.toggleOpticalLink(false)
        voiceEngine.stopShadowVoiceLink()
        pendingRoute = route
        val required = shadowMesh.nearby.permissions(route)
        if (required.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) beginRoute(route)
        else nearbyPermission.launch(required)
    }


    
    val sovereignGroups by globalKnowledge.sovereignGroups.collectAsState()
    val activeGroupId by globalKnowledge.activeGroupId.collectAsState()
    val individualPeer=activeGroupId?.takeUnless{it.startsWith("GRP_")}
    val callState by directCalls.state.collectAsState()
    val torDetail by torManager.detail.collectAsState()
    val knownPeers by blockchainNotary.activePeers.collectAsState()
    
    val licenseType by globalKnowledge.licenseType.collectAsState()
    val remainingTrialDays = globalKnowledge.getRemainingTrialDays()
    val myId = remember { shadowMesh.getMyNodeId() }

    var showCreateGroup by remember { mutableStateOf(false) }
    var showJoinGroup by remember { mutableStateOf(false) }
    var inviteCodeInput by remember { mutableStateOf("") }
    var joinSecretInput by remember { mutableStateOf("") }
    var newGroupName by remember { mutableStateOf("") }
    var newGroupSecret by remember { mutableStateOf("") }

    var messageText by remember { mutableStateOf("") }
    var sovereignSecret by remember(activeSecret) { mutableStateOf(activeSecret) }
    var transferProgress by remember { mutableStateOf(0f) }
    var isRecording by remember { mutableStateOf(false) }
    var vpnEnabled by remember { mutableStateOf(false) }
    
    val shadowLinkActive by voiceEngine.isShadowLinkActive.collectAsState()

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

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val liveVoicePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && sovereignSecret.length >= 4) voiceEngine.startShadowVoiceLink(sovereignSecret, activeGroupId)
        else Toast.makeText(context, "Microphone unavailable", Toast.LENGTH_SHORT).show()
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            vpnEnabled = true
            context.startService(Intent(context, SovereignVpnService::class.java))
        } else {
            vpnEnabled = false
            Toast.makeText(context, "VPN Permission Denied", Toast.LENGTH_SHORT).show()
        }
    }


    var pickerRoute by remember { mutableStateOf(NearbyRoute.ORIGINAL) }
    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        (context as? SovereignMeshActivity)?.finishNearbyPicker()
        uri?.let {
            if (sovereignSecret.isNotBlank()) {
                if(pickerRoute==NearbyRoute.ORIGINAL)shadowMesh.sendSovereignFile(it, sovereignSecret, activeGroupId) { progress: Float ->
                    transferProgress = progress
                } else {
                    sendingNearby=true;transferProgress=0f
                    shadowMesh.sendNearbyAttachment(it,null,sovereignSecret,activeGroupId,pickerRoute,{transferProgress=it}){ok->
                        sendingNearby=false;transferProgress=0f
                        Toast.makeText(context,if(ok)"File accepted by receiving group member" else "File transfer not confirmed",Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(sovereignSecret) {
        // FIX: Actualizăm Master Secret doar dacă NU suntem într-un grup fix
        if (sovereignSecret != activeSecret && (activeGroupId == null || !activeGroupId!!.startsWith("GRP_"))) {
            globalKnowledge.updateSovereignSecret(sovereignSecret)
        }
    }

    consentRoute?.let{chosen->
        AlertDialog(onDismissRequest={consentRoute=null},
            title={Text("NTN / Internet test transport")},
            text={Column{
                Text("Uses the existing free public EMQX test broker with TLS and encrypted VORTEX packets. Both phones must choose NTN or Internet test and use the same strong random room secret. Do not send sensitive data. Broker sees connection metadata; no production guarantee.")
                Spacer(Modifier.height(8.dp))
                Text(shadowMesh.nearby.satelliteDiagnostic(),fontSize=12.sp)
                Text("Default: only Android unmetered, non-roaming networks. Operator access and zero charges are not guaranteed.")
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=allowCharged,onCheckedChange={allowCharged=it});Text("Allow metered / roaming data (operator may charge)")}
            }},
            confirmButton={TextButton(onClick={
                consentRoute=null
                if(!meshStatus.isDarkRelayActive)shadowMesh.activateShadowMesh("NTN_TEST")
                shadowMesh.pauseLocalDiscovery()
                lifiService.toggleOpticalLink(false);voiceEngine.stopShadowVoiceLink()
                shadowMesh.nearby.start(chosen,allowCharged)
            }){Text("Start test")}},
            dismissButton={TextButton(onClick={consentRoute=null}){Text("Cancel")}}
        )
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
                    SovereignTerminalInput(newGroupSecret, { newGroupSecret = it }, "GROUP SECRET (PQ-CORE)", Color.Yellow, secret=true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newGroupName.isNotBlank()) {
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
                    SovereignTerminalInput(inviteCodeInput, { inviteCodeInput = it }, "PASTE INVITE CODE", Color.Cyan, secret=true)
                    Spacer(Modifier.height(8.dp))
                    SovereignTerminalInput(joinSecretInput, { joinSecretInput = it }, "ENTER GROUP SECRET", Color.Yellow, secret=true)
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
                            Text("SOVEREIGN MESH v13.1", color = Color.Cyan, fontSize = 15.sp, fontWeight = FontWeight.Black)
                            val displayStatus = if (meshStatus.isDarkRelayActive) {
                                "P2P ON | PEERS: ${knownPeers.count { it != myId }} | ID: ${myId.take(8)}"
                            } else "P2P OFF"
                            Text(displayStatus, color = if(meshStatus.isDarkRelayActive) Color.Green else Color.Red, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Black)
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.SpaceEvenly) {
                        IconButton(onClick = { 
                            if (meshStatus.isDarkRelayActive) shadowMesh.deactivateShadowMesh() 
                            else shadowMesh.activateShadowMesh("USER_MANUAL")
                        }) {
                            Icon(Icons.Default.Waves, null, tint = if (meshStatus.isDarkRelayActive) Color.Green else Color.Red)
                        }

                        IconButton(enabled = originalRoute && individualPeer==null && callState.phase=="idle", onClick = {
                            if (!shadowLinkActive) {
                                if (sovereignSecret.length >= 4) {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voiceEngine.startShadowVoiceLink(sovereignSecret, activeGroupId)
                                    else liveVoicePermission.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    Toast.makeText(context, "XILON KEY REQUIRED", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                voiceEngine.stopShadowVoiceLink()
                            }
                        }) {
                            Icon(Icons.Default.RecordVoiceOver, null, tint = if (shadowLinkActive) Color.Magenta else Color.Gray)
                        }

                        IconButton(enabled = originalRoute, onClick = { lifiService.toggleOpticalLink(!isLiFiActive) }) {
                            Icon(Icons.Default.Lightbulb, "Torch probe receiver (not PQ chat)", tint = if (isLiFiActive) Color.Yellow else Color.Gray)
                        }
                        
                        IconButton(enabled=callState.phase=="idle"&&!sendingNearby, onClick = { selectRoute(NearbyRoute.SATELLITE) }) {
                            Icon(Icons.Default.SatelliteAlt, "Satellite network status", tint = if (isStarlinkActive) Color.Cyan else Color.Gray)
                        }

                        IconButton(enabled = originalRoute, onClick = { iotBridge.toggleGrid() }) {
                            Icon(Icons.Default.Cloud, "Optional public MQTT broker", tint = if (gridActive) Color.Cyan else Color.Gray)
                        }
                        IconButton(onClick = {
                            Toast.makeText(context, "Original VPN relay not validated; system traffic unchanged.", Toast.LENGTH_LONG).show()
                        }) {
                            Icon(Icons.Default.Security, "VPN relay status", tint = Color.Gray)
                        }

                        IconButton(onClick = { directCalls.hangup(); shadowMesh.deactivateShadowMesh(); globalKnowledge.purgeAllSovereignData() }) {
                            Icon(Icons.Default.DeleteForever, null, tint = Color.Red)
                        }
                }
                
                var routeMenu by remember { mutableStateOf(false) }
                fun routeName(route:NearbyRoute)=when(route){
                    NearbyRoute.AUTO_LOCAL -> "OMNILINK • Automatic local"
                    NearbyRoute.ORIGINAL -> "Original mesh"
                    NearbyRoute.WIFI_DIRECT -> "Wi-Fi Direct"
                    NearbyRoute.WIFI_AWARE -> "Wi-Fi Aware (Android 10+)"
                    NearbyRoute.BLE -> "Bluetooth BLE"
                    NearbyRoute.ACOUSTIC -> "Acoustic"
                    NearbyRoute.OPTICAL -> "QR optical"
                    NearbyRoute.SATELLITE -> "NTN / Satellite test"
                    NearbyRoute.INTERNET_TEST -> "Internet peer test"
                    NearbyRoute.SATELLITE_MULTICAST -> "Satellite multicast (legacy)"
                }
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){
                        OutlinedButton(onClick={routeMenu=true},enabled=!sendingNearby&&!isRecording&&callState.phase=="idle",modifier=Modifier.fillMaxWidth()){
                            Text(routeName(nearbyStatus.route));Icon(Icons.Default.ArrowDropDown,"Choose transport")
                        }
                        DropdownMenu(expanded=routeMenu,onDismissRequest={routeMenu=false}){
                            (listOf(NearbyRoute.AUTO_LOCAL)+NearbyRoute.values().filter{it!=NearbyRoute.AUTO_LOCAL}).forEach{route->
                                DropdownMenuItem(text={Text(routeName(route)+(if(route==NearbyRoute.SATELLITE&&!shadowMesh.nearby.satelliteAvailable())" (waiting for network)" else ""))},
                                    onClick={routeMenu=false;selectRoute(route)})
                            }
                        }
                    }
                    if(!originalRoute)TextButton(onClick={selectRoute(nearbyStatus.route)},enabled=!sendingNearby&&!isRecording&&callState.phase=="idle"){Text("Retry")}
                }
                if (originalRoute && isLiFiActive) {
                    OutlinedButton(onClick={lifiService.transmitData("VG")}) { Text("Send short torch probe") }
                }
                if (!originalRoute) {
                    Text(nearbyStatus.detail, color = if (nearbyStatus.ready) Color.Green else Color.Yellow,
                        fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp))
                    LazyRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(nearbyStatus.peers) { peer ->
                            FilterChip(selected = nearbyStatus.selected == peer.id,
                                onClick = { shadowMesh.nearby.select(peer.id) }, label = { Text(peer.label) },
                                enabled = !sendingNearby)
                        }
                    }
                    if (nearbyStatus.route == NearbyRoute.OPTICAL) OpticalPanel(shadowMesh.nearby)
                    if(omniRoute)Text("Queued: $omniQueued • max 512 UTF-8 bytes • 24h sealed queue",color=Color.Cyan,fontSize=11.sp,modifier=Modifier.padding(horizontal=12.dp))
                    if(ntnRoute)Text("Queued: $ntnQueued • max 512 UTF-8 bytes • 24h sealed queue • public test relay",color=Color.Cyan,fontSize=11.sp,modifier=Modifier.padding(horizontal=12.dp))
                    Text(if(omniRoute)"Automatic Wi-Fi Direct / BLE / Aware • local only • group ACK or signed private ACK • no server" else if(ntnRoute)"Experimental test only • explicit authorized network • receipt required" else if (physicalRoute) "Experimental text only • no broker fallback • receipt required" else "Nearby text / file / voice note • authenticated group receipt • no broker fallback",
                        color = Color.Gray, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp))
                }

                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={torManager.startTor()}){Text("Check Tor")}
                    TextButton(onClick={if(!torManager.openTorApp())Toast.makeText(context,"Optional Orbot app not installed",Toast.LENGTH_SHORT).show()}){Text("Open Tor")}
                    Text(torDetail,fontSize=10.sp,color=Color.Gray,modifier=Modifier.weight(1f))
                }
                if(omniRoute)Text("Private relay pending: $relayQueued • retry limit: $relayExhausted • master room",color=Color.Cyan,fontSize=11.sp,modifier=Modifier.padding(horizontal=12.dp))
                if(individualPeer!=null)Text("Peer ID: $individualPeer • compare on both devices",fontSize=10.sp,color=Color.Cyan,modifier=Modifier.padding(horizontal=8.dp))
                CallPanel(directCalls,individualPeer,originalRoute&&!shadowLinkActive&&!isRecording)
                if (licenseType == "TRIAL") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { 
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/cozkai"))
                            context.startActivity(intent)
                        },
                        color = if (remainingTrialDays <= 1) Color.Red.copy(alpha = 0.2f) else Color.Yellow.copy(alpha = 0.1f)
                    ) {
                        Text(
                            text = "TRIAL MODE: $remainingTrialDays DAYS REMAINING. TAP TO GO PREMIUM.",
                            color = if (remainingTrialDays <= 1) Color.Red else Color.Yellow,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }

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

                    items((knownPeers+(if(omniRoute)relayContacts else emptyList())).distinct().filter { it != myId }) { peerId ->
                        SovereignChip(
                            text = if(omniRoute&&peerId in relayContacts) "CARD: ${peerId.take(6)}" else "PEER: ${peerId.take(6)}",
                            isSelected = activeGroupId == peerId,
                            color = if(omniRoute&&peerId in relayContacts) Color.Cyan else Color.Green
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
                        placeholder = if(isInGroup) "GROUP KEY (PROTECTED)" else "ENTER XILON KEY (PQ-AUTH)...",
                        accentColor = if(isInGroup) Color.Gray else Color.Yellow,
                        textColor = if(isInGroup) Color.Gray else Color(0xFFFFFF00),
                        icon = if(isInGroup) Icons.Default.Https else Icons.Default.Lock,
                        enabled = !isInGroup,
                        secret = true
                    )
                    
                    Spacer(Modifier.height(12.dp))
                    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = !sendingNearby && !physicalRoute && individualPeer==null && callState.phase=="idle" && (originalRoute || nearbyStatus.ready), onClick = {
                            pickerRoute=nearbyStatus.route
                            if(!originalRoute)(context as? SovereignMeshActivity)?.beginNearbyPicker()
                            fileLauncher.launch("*/*")
                        }) { Icon(Icons.Default.AttachFile, null, tint = Color.Cyan) }
                        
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
                                enabled = !sendingNearby && !physicalRoute && individualPeer==null && callState.phase=="idle" && (originalRoute || nearbyStatus.ready),
                                modifier = Modifier.pointerInteropFilter {
                                    if (physicalRoute || individualPeer!=null || callState.phase!="idle" || sendingNearby || (!originalRoute && !nearbyStatus.ready && !isRecording)) return@pointerInteropFilter false
                                    when (it.action) {
                                        MotionEvent.ACTION_DOWN -> {
                                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                                isRecording = true
                                                voiceEngine.startRecording()
                                            } else { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                                        }
                                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                            if (isRecording) {
                                                isRecording = false
                                                val file = voiceEngine.stopRecording()
                                                if (file != null && sovereignSecret.isNotBlank()) {
                                                    if(originalRoute)shadowMesh.sendSovereignVoice(file, sovereignSecret, activeGroupId)
                                                    else{
                                                        sendingNearby=true;transferProgress=0f
                                                        shadowMesh.sendNearbyAttachment(null,file,sovereignSecret,activeGroupId,nearbyStatus.route,{transferProgress=it}){ok->
                                                            sendingNearby=false;transferProgress=0f
                                                            Toast.makeText(context,if(ok)"Voice note accepted by receiving group member" else "Voice transfer not confirmed",Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                }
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
                                    if (messageText.isNotBlank() && sovereignSecret.isNotBlank()) {
                                        if (queuedRoute && individualPeer==null) {
                                            val attempted=messageText
                                            sendingNearby=true
                                            shadowMesh.enqueueNtnText(attempted,sovereignSecret,activeGroupId){ok->
                                                sendingNearby=false
                                                if(ok&&messageText==attempted)messageText=""
                                                Toast.makeText(context,if(ok)"Queued securely; not delivered yet" else "Queue full, text too long or strong room secret required",Toast.LENGTH_LONG).show()
                                            }
                                        } else if (omniRoute && individualPeer!=null) {
                                            val attempted=messageText
                                            sendingNearby=true
                                            shadowMesh.enqueueRelayText(attempted,individualPeer,sovereignSecret){ok->
                                                sendingNearby=false
                                                if(ok&&messageText==attempted)messageText=""
                                                Toast.makeText(context,if(ok)"Private ciphertext queued; awaiting signed recipient ACK" else "Recipient card unavailable, queue full or invalid key",Toast.LENGTH_LONG).show()
                                            }
                                        } else if (individualPeer!=null) {
                                            val attempted=messageText
                                            sendingNearby=true
                                            shadowMesh.sendIndividualText(attempted,individualPeer,sovereignSecret){ok->
                                                sendingNearby=false
                                                if(ok&&messageText==attempted)messageText=""
                                                Toast.makeText(context,if(ok)"Individual ciphertext submitted; receipt unknown" else "Individual key unavailable or route not original; no message sent",Toast.LENGTH_LONG).show()
                                            }
                                        } else if (originalRoute) {
                                            shadowMesh.sendSovereignMessage(messageText, sovereignSecret, false, false, activeGroupId)
                                            messageText = ""
                                        } else {
                                            val attempted = messageText
                                            sendingNearby = true
                                            shadowMesh.sendNearbyText(attempted, sovereignSecret, activeGroupId, nearbyStatus.route) { ok ->
                                                sendingNearby = false
                                                if (ok && messageText == attempted) messageText = ""
                                                Toast.makeText(context, if (ok) "Authenticated group receipt received" else "Receipt not verified; message retained (delivery uncertain)", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                },
                                enabled = !sendingNearby && (if(queuedRoute) (individualPeer==null||omniRoute) && sovereignSecret.length>=16 && messageText.toByteArray(Charsets.UTF_8).size<=NtnPolicy.MAX_TEXT else sovereignSecret.length >= 4 && (originalRoute || nearbyStatus.ready))
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, null, tint = if (sovereignSecret.length >= 4) Color.Cyan else Color.Gray)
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
                            if(event.module=="MESH_SEND_SIGNED"){
                                Icon(Icons.Default.Check, "Signed recipient receipt", tint = Color.Green, modifier = Modifier.size(12.dp))
                                Text(" SIGNED ACK",color=Color.Green,fontSize=9.sp)
                            }else if(event.module=="MESH_SEND_ACK"){
                                Icon(Icons.Default.Check, "Authenticated group receipt", tint = Color.Green, modifier = Modifier.size(12.dp))
                                Text(" ACK",color=Color.Green,fontSize=9.sp)
                            }else Text("Submitted • unconfirmed",color=Color.Gray,fontSize=9.sp)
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
