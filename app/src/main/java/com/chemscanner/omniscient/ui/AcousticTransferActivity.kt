package com.chemscanner.omniscient.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.marrow.services.ShadowMeshService
import com.chemscanner.omniscient.security.WireGuard
import com.chemscanner.omniscient.transport.AcousticFrames
import com.chemscanner.omniscient.transport.AcousticLinkSession
import com.chemscanner.omniscient.transport.AcousticModem
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import org.json.JSONObject
import javax.inject.Inject

@AndroidEntryPoint
class AcousticTransferActivity:ComponentActivity(){
    @Inject lateinit var shadowMesh:ShadowMeshService
    @Inject lateinit var repository:GlobalKnowledgeRepository
    private val link by lazy { AcousticLinkSession(this) }
    private var job:Job?=null
    private var busy by mutableStateOf(false)
    private var result by mutableStateOf("")
    private var progress by mutableStateOf("")
    private var pending by mutableStateOf<ByteArray?>(null)
    private var pendingText:String?=null
    private var receipt by mutableStateOf<ByteArray?>(null)
    private var draft by mutableStateOf("")
    private var closed=false
    private var secret=""
    private var group="GLOBAL"
    private val request=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted&&!closed)listen() else result="Microphone permission denied"
    }
    private fun current()=!closed&&repository.shadowMeshStatus.value.isDarkRelayActive&&
        repository.activeSovereignSecret.value==secret&&(repository.activeGroupId.value?:"GLOBAL")==group
    private fun launchOperation(block:suspend ()->Unit){
        if(busy||!current())return
        busy=true;progress=""
        job=lifecycleScope.launch{
            try{block()}catch(e:CancellationException){throw e}
            catch(_:Exception){if(!closed)result="Audio operation failed; no delivery confirmed"}
            finally{link.stop();busy=false;progress=""}
        }
    }
    private fun report(i:Int,n:Int){runOnUiThread{if(!closed&&busy)progress="Frames: $i/$n"}}
    private fun sendData(){
        val text=draft
        if(text.isBlank()||pending!=null)return
        launchOperation{
            val raw=withContext(Dispatchers.IO){
                val envelope=shadowMesh.encrypt("G_MSG|$group|$text",secret)
                if(envelope=="ERROR_ENCRYPTING")throw IllegalStateException("Encryption failed")
                Base64.decode(JSONObject(envelope).getString("payload"),Base64.NO_WRAP)
            }
            if(raw.size !in 1..AcousticFrames.MAX_DATA){result="Encrypted envelope exceeds 12 KiB acoustic limit";return@launchOperation}
            if(!current())return@launchOperation
            val key=WireGuard.secret(secret)?:return@launchOperation
            pending=try{AcousticFrames.receipt(key,raw)}finally{key.fill(0)}
            pendingText=text
            val frameCount=AcousticFrames.frameCount(AcousticFrames.DATA,raw.size)
            val seconds=(AcousticModem.durationMs(frameCount)+999)/1000
            result="Playing audible encrypted transmission (~$seconds s). Receiver must be listening."
            val played=link.play(AcousticFrames.DATA,raw,::report)
            if(current())result=if(played)"Audio played. Start listening for receiver's acoustic receipt." else "Audio interrupted; delivery unknown. Draft retained."
        }
    }
    private fun listen(){
        launchOperation{
            result="Listening (maximum 150 seconds)…"
            while(current()){
                val transfer=link.listen(::report)
                if(transfer==null){result="No complete frame transfer; retry manually";return@launchOperation}
                if(!current())return@launchOperation
                if(transfer.kind==AcousticFrames.RECEIPT){
                    val expected=pending
                    if(AcousticFrames.matches(expected,transfer.bytes)){
                        val text=pendingText
                        if(text!=null){repository.logEvent("MESH_SEND",text,2,group,shadowMesh.getMyNodeId());if(draft==text)draft=""}
                        expected?.fill(0);pending=null;pendingText=null
                        result="Group-key receipt verified: message accepted"
                    }else result="Receipt not for pending message or wrong key"
                    return@launchOperation
                }
                val envelope=JSONObject().put("type","vortex-ce-v2").put("payload",Base64.encodeToString(transfer.bytes,Base64.NO_WRAP)).toString()
                val acknowledgement=CompletableDeferred<ByteArray?>()
                shadowMesh.decryptAndHandle(envelope,ShadowMeshService.MessageSource.ACOUSTIC,
                    directSecret=secret,directRoute=group,onAcousticReceipt={acknowledgement.complete(it)})
                val tag=withTimeoutOrNull(12_000){acknowledgement.await()}
                if(!current())return@launchOperation
                if(tag!=null){
                    receipt?.fill(0);receipt=tag
                    result="Verified PQ message accepted. Ask sender to listen, then transmit receipt."
                }else result="Envelope rejected, duplicate, wrong group or verification timeout"
                return@launchOperation
            }
        }
    }
    private fun sendReceipt(){
        val tag=receipt?.clone()?:return
        launchOperation{
            try{
                result="Playing authenticated receipt"
                if(link.play(AcousticFrames.RECEIPT,tag,::report)&&current())
                    result="Receipt audio played; sender must verify it (can repeat manually)"
                else result="Receipt interrupted; retry manually"
            }finally{tag.fill(0)}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(!repository.checkInitialLicenseState()){finish();return}
        secret=repository.activeSovereignSecret.value
        group=repository.activeGroupId.value?:"GLOBAL"
        if(!WireGuard.validSecret(secret)||!repository.shadowMeshStatus.value.isDarkRelayActive){finish();return}
        setContent{
            MaterialTheme(colorScheme=darkColorScheme()){
                Surface(Modifier.fillMaxSize()){
                    val state by repository.shadowMeshStatus.collectAsState()
                    val currentSecret by repository.activeSovereignSecret.collectAsState()
                    val currentGroup by repository.activeGroupId.collectAsState()
                    LaunchedEffect(state.isDarkRelayActive,currentSecret,currentGroup){if(!current()){link.stop();job?.cancel();finish()}}
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Text("Acoustic · audible modem",style=MaterialTheme.typography.titleLarge)
                        Text("Experimental direct audio, 1,200 raw bits/s. Built-in speaker and microphone only. No Internet fallback. Same chat key on both phones. Keep volume low, away from ears; sound is audible. A long message may take up to 118 seconds.")
                        Text("Receiver: tap Listen. Sender: enter text and send. Then sender listens and receiver transmits receipt. No automatic replay.")
                        OutlinedTextField(draft,{if(it.length<=2048)draft=it},enabled=!busy&&pending==null,label={Text("Message")},modifier=Modifier.fillMaxWidth(),maxLines=4)
                        Button(modifier=Modifier.fillMaxWidth(),enabled=!busy&&pending==null&&draft.isNotBlank(),onClick={sendData()}){Text("Send encrypted audio")}
                        Button(modifier=Modifier.fillMaxWidth(),enabled=!busy,onClick={
                            if(ContextCompat.checkSelfPermission(this@AcousticTransferActivity,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)listen()
                            else request.launch(Manifest.permission.RECORD_AUDIO)
                        }){Text("Listen for message or receipt")}
                        Button(modifier=Modifier.fillMaxWidth(),enabled=!busy&&receipt!=null,onClick={sendReceipt()}){Text("Transmit acceptance receipt")}
                        if(pending!=null)OutlinedButton(enabled=!busy,onClick={
                            pending?.fill(0);pending=null;pendingText=null
                            result="Pending receipt discarded. Delivery unknown; resending may duplicate."
                        }){Text("Discard pending receipt (delivery unknown)")}
                        if(busy)OutlinedButton(onClick={link.stop();job?.cancel();result="Stopped; delivery not confirmed"}){Text("Stop audio now")}
                        OutlinedButton(onClick={link.stop();job?.cancel();finish()}){Text("Close")}
                        if(progress.isNotEmpty())Text(progress)
                        if(result.isNotEmpty())Text(result)
                    }
                }
            }
        }
    }
    override fun onStop(){super.onStop();if(busy){link.stop();job?.cancel();finish()}}
    override fun onDestroy(){closed=true;link.stop();job?.cancel();pending?.fill(0);receipt?.fill(0);secret="";pendingText=null;super.onDestroy()}
}
