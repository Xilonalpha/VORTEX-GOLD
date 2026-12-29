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
import com.chemscanner.omniscient.transport.WifiDirectLinkSession
import com.chemscanner.omniscient.transport.WifiDirectWire
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import javax.inject.Inject

@AndroidEntryPoint
class WifiDirectActivity : ComponentActivity() {
    @Inject lateinit var shadowMesh: ShadowMeshService
    @Inject lateinit var repository: GlobalKnowledgeRepository
    private lateinit var link: WifiDirectLinkSession
    private var started by mutableStateOf(false)
    private var result by mutableStateOf("")
    private var closed=false
    private val request=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        if(!closed && ::link.isInitialized && link.hasPermissions()) start()
        else result="Wi-Fi Direct permissions denied"
    }
    private fun start(){
        if(closed || started)return
        started=true
        lifecycleScope.launch {if(!link.start())result="Discovery failed; close and reopen to retry"}
    }

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(!repository.checkInitialLicenseState()){finish();return}
        val secret=repository.activeSovereignSecret.value
        val group=repository.activeGroupId.value ?: "GLOBAL"
        val root=WireGuard.secret(secret)
        if(root==null || !repository.shadowMeshStatus.value.isDarkRelayActive){root?.fill(0);finish();return}
        link=try{WifiDirectLinkSession(this,root){envelope,receipt->
            shadowMesh.decryptAndHandle(envelope,ShadowMeshService.MessageSource.WIFI_DIRECT,
                onResult={accepted->runOnUiThread{if(!closed)result=if(accepted)"Verified Wi-Fi Direct message accepted" else "Incoming envelope rejected"}},
                onDirectReceipt=receipt, directSecret=secret,directRoute=group)
        }}finally{root.fill(0)}
        setContent{
            MaterialTheme(colorScheme=darkColorScheme()){
                Surface(Modifier.fillMaxSize()){
                    val peers by link.peers.collectAsState()
                    val ready by link.ready.collectAsState()
                    val status by link.status.collectAsState()
                    val enabled by repository.shadowMeshStatus.collectAsState()
                    val currentSecret by repository.activeSovereignSecret.collectAsState()
                    val currentGroup by repository.activeGroupId.collectAsState()
                    LaunchedEffect(enabled.isDarkRelayActive,currentSecret,currentGroup){
                        if(!enabled.isDarkRelayActive || currentSecret!=secret || (currentGroup?:"GLOBAL")!=group){link.stop();finish()}
                    }
                    var selected by remember{mutableStateOf<String?>(null)}
                    var connecting by remember{mutableStateOf(false)}
                    var draft by remember{mutableStateOf("")}
                    var sending by remember{mutableStateOf(false)}
                    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Text("Wi-Fi Direct · P2P group",style=MaterialTheme.typography.titleLarge)
                        Text("Start discovery on both phones with the same chat key. Select one peer on either phone and approve Android’s connection prompt. The socket is bound to the P2P interface; no Internet fallback.")
                        Text(status)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Button(enabled=!started&&!closed,onClick={if(link.hasPermissions())start() else request.launch(WifiDirectLinkSession.permissions())}){Text("Start discovery")}
                            OutlinedButton(onClick={link.stop();finish()}){Text("Close")}
                        }
                        LazyColumn(Modifier.weight(1f)){
                            items(peers,key={it}){address->
                                Row{RadioButton(selected==address,onClick={selected=address},enabled=!ready&&!connecting);Text(address,Modifier.padding(top=12.dp))}
                            }
                        }
                        Button(enabled=started&&!ready&&!connecting&&selected?.let{it in peers}==true,onClick={
                            val peer=selected ?: return@Button
                            connecting=true
                            lifecycleScope.launch{try{if(!link.connect(peer))result="Connection not started"}finally{connecting=false}}
                        }){Text("Connect selected peer")}
                        OutlinedTextField(draft,{if(it.length<=16000)draft=it},label={Text("Chat message")},modifier=Modifier.fillMaxWidth(),maxLines=4)
                        Button(modifier=Modifier.fillMaxWidth(),enabled=ready&&!sending&&draft.isNotBlank(),onClick={
                            val text=draft;sending=true
                            lifecycleScope.launch{
                                try{
                                    val delivery=withContext(Dispatchers.IO){
                                        val envelope=shadowMesh.encrypt("G_MSG|$group|$text",secret)
                                        val k=WireGuard.secret(secret)
                                        if(envelope=="ERROR_ENCRYPTING"||k==null)WifiDirectLinkSession.Delivery.FAILED
                                        else{
                                            val expected=try{WifiDirectWire.receipt(k,envelope)}finally{k.fill(0)}
                                            try{link.send(envelope,expected)}finally{expected.fill(0)}
                                        }
                                    }
                                    result=when(delivery){
                                        WifiDirectLinkSession.Delivery.CONFIRMED->"Group-key receipt verified; message accepted"
                                        WifiDirectLinkSession.Delivery.UNCONFIRMED->"Delivery unknown; draft retained; retry may duplicate"
                                        WifiDirectLinkSession.Delivery.FAILED->"Not submitted; draft retained"
                                    }
                                    if(delivery==WifiDirectLinkSession.Delivery.CONFIRMED){
                                        repository.logEvent("MESH_SEND",text,2,group,shadowMesh.getMyNodeId())
                                        if(draft==text)draft=""
                                    }
                                }catch(e:CancellationException){throw e}
                                catch(_:Exception){result="Wi-Fi Direct transfer failed; draft retained"}
                                finally{sending=false}
                            }
                        }){Text(if(sending)"Sending…" else "Send via Wi-Fi Direct")}
                        if(result.isNotEmpty())Text(result)
                    }
                }
            }
        }
    }
    override fun onStop(){super.onStop();if(started&&::link.isInitialized){closed=true;link.stop();finish()}}
    override fun onDestroy(){closed=true;if(::link.isInitialized)link.stop();super.onDestroy()}
}
