package com.chemscanner.omniscient.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.marrow.services.DirectCallService
import org.webrtc.EglBase
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun CallPanel(service:DirectCallService,peer:String?,enabled:Boolean){
    val s by service.state.collectAsState()
    val remote by service.remote.collectAsState()
    val local by service.local.collectAsState()
    val context=LocalContext.current
    var pending by remember{mutableStateOf("")}
    var video by remember{mutableStateOf(false)}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ grants->
        if(grants.values.all{it}&&grants.isNotEmpty()){
            if(pending=="answer"&&enabled)service.answer() else if(pending.isNotEmpty()&&pending==peer&&enabled)service.start(pending,video)
        }
        pending=""
    }
    fun request(p:String,v:Boolean){
        val permissions=if(v)arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA)else arrayOf(Manifest.permission.RECORD_AUDIO)
        if(permissions.all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED}){
            if(p=="answer")service.answer()else service.start(p,v)
        }else{pending=p;video=v;launcher.launch(permissions)}
    }
    if(s.phase=="idle"&&peer!=null&&enabled){
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            OutlinedButton(onClick={request(peer,false)}){Text("Audio call")}
            OutlinedButton(onClick={request(peer,true)}){Text("Video call")}
        }
    }else if(s.phase!="idle"){
        Column(Modifier.fillMaxWidth().padding(4.dp)){
            Text("${s.phase.uppercase()} · ${s.peer} · local WebRTC")
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                if(s.phase=="ringing")OutlinedButton(enabled=enabled,onClick={request("answer",s.video)}){Text("Accept")}
                OutlinedButton(onClick={service.hangup()}){Text(if(s.phase=="ringing")"Reject" else "Hang up")}
                if(s.phase=="connected"){OutlinedButton(onClick={service.mute()}){Text(if(s.muted)"Unmute" else "Mute")}
                    if(s.video)OutlinedButton(onClick={service.camera()}){Text(if(s.camera)"Camera off" else "Camera on")}}
            }
            if(s.video){
                Row(Modifier.fillMaxWidth()){
                    service.eglContext?.let{egl->
                        VideoSurface(remote,egl,Modifier.weight(1f).height(160.dp))
                        VideoSurface(local,egl,Modifier.weight(1f).height(160.dp))
                    }
                }
            }
        }
    }
}
@Composable private fun VideoSurface(track:VideoTrack?,egl:EglBase.Context,modifier:Modifier){
    if(track==null)return
    val context=LocalContext.current
    val renderer=remember(track){SurfaceViewRenderer(context).apply{init(egl,null)}}
    DisposableEffect(track,renderer){track.addSink(renderer);onDispose{runCatching{track.removeSink(renderer)};renderer.release()}}
    AndroidView(factory={renderer},modifier=modifier)
}
