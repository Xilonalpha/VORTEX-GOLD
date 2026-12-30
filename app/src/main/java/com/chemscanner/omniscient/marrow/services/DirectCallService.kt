package com.chemscanner.omniscient.marrow.services

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.webrtc.*
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DirectCallState(val id:String="",val peer:String="",val video:Boolean=false,
    val phase:String="idle",val muted:Boolean=false,val camera:Boolean=true)

/** Recovered original WebRTC Camera2/SDP path, host ICE only.
 * Call invitations/signaling use R06 individually encrypted, signed P2P packets.
 * DTLS-SRTP is WebRTC's standard implementation, not PQ-SRTP. */
@Singleton
class DirectCallService @Inject constructor(@ApplicationContext private val context:Context,
    private val mesh:Lazy<ShadowMeshService>){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val _state=MutableStateFlow(DirectCallState())
    val state=_state.asStateFlow()
    private val _remote=MutableStateFlow<VideoTrack?>(null)
    val remote=_remote.asStateFlow()
    private val _local=MutableStateFlow<VideoTrack?>(null)
    val local=_local.asStateFlow()
    private var factory:PeerConnectionFactory?=null
    private var egl:EglBase?=null
    val eglContext:EglBase.Context? get()=egl?.eglBaseContext
    private var pc:PeerConnection?=null
    private var audioSource:AudioSource?=null
    private var audioTrack:AudioTrack?=null
    private var videoSource:VideoSource?=null
    private var capturer:VideoCapturer?=null
    private var texture:SurfaceTextureHelper?=null
    private var offer:String?=null
    private var sessionJob:Job?=null
    private var expiry:Job?=null
    private fun permitted(video:Boolean)=ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED &&
        (!video||ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)
    private fun initFactory():PeerConnectionFactory{
        factory?.let{return it}
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        val e=EglBase.create();egl=e
        return PeerConnectionFactory.builder()
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext,true,true))
            .createPeerConnectionFactory().also{factory=it}
    }
    fun start(peer:String,video:Boolean){
        scope.launch{
            if(_state.value.phase!="idle"||!permitted(video)||!mesh.get().individualAvailable(peer))return@launch
            _state.value=DirectCallState(UUID.randomUUID().toString(),peer,video,"calling")
            sessionJob=launch{
                try{
                    val connection=createConnection(_state.value)
                    val localOffer=createSdp(connection,true)
                    setSdp(connection,localOffer,true)
                    val sdp=gather(connection)
                    if(!signal("offer",sdp))error("signaling")
                    armTimeout()
                }catch(e:CancellationException){throw e}
                catch(_:Exception){end(false)}
            }
        }
    }
    fun receive(peer:String,json:String){
        scope.launch{
            try{
                val j=JSONObject(json);val id=j.getString("id")
                if(id.length!=36||runCatching{UUID.fromString(id)}.isFailure)return@launch
                val type=j.getString("type");val s=_state.value
                if(type=="offer"){
                    if(s.phase!="idle")return@launch
                    val text=j.getString("sdp")
                    if(text.length !in 1..24000)return@launch
                    offer=text;_state.value=DirectCallState(id,peer,j.getBoolean("video"),"ringing")
                    armTimeout()
                }else if(s.id==id&&s.peer==peer){
                    when(type){
                        "answer"->if(s.phase=="calling"){
                            val c=pc?:return@launch
                            val text=j.getString("sdp");if(text.length !in 1..24000)return@launch
                            setSdp(c,SessionDescription(SessionDescription.Type.ANSWER,text),false)
                            _state.value=s.copy(phase="connecting");armTimeout()
                        }
                        "hangup"->end(false)
                    }
                }
            }catch(_:Exception){if(_state.value.peer==peer)end(false)}
        }
    }
    fun answer(){
        scope.launch{
            val s=_state.value
            if(s.phase!="ringing"||!permitted(s.video))return@launch
            val remoteOffer=offer?:return@launch
            _state.value=s.copy(phase="connecting")
            sessionJob=launch{
                try{
                    val c=createConnection(s)
                    setSdp(c,SessionDescription(SessionDescription.Type.OFFER,remoteOffer),false)
                    val a=createSdp(c,false);setSdp(c,a,true)
                    if(!signal("answer",gather(c)))error("signaling")
                    armTimeout()
                }catch(e:CancellationException){throw e}
                catch(_:Exception){end(false)}
            }
        }
    }
    private fun armTimeout(){
        expiry?.cancel()
        expiry=scope.launch{delay(45000);if(_state.value.phase!="connected")end(true)}
    }
    private suspend fun signal(type:String,sdp:String=""):Boolean{
        val s=_state.value
        if(s.phase=="idle")return false
        return mesh.get().sendIndividualSignal(s.peer,JSONObject().put("id",s.id).put("type",type).put("video",s.video).put("sdp",sdp).toString())
    }
    private fun createConnection(s:DirectCallState):PeerConnection{
        val f=initFactory()
        val cfg=PeerConnection.RTCConfiguration(emptyList()).apply{
            sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy=PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }
        val c=f.createPeerConnection(cfg,object:PeerConnection.Observer{
            override fun onIceCandidate(candidate:IceCandidate?){}
            override fun onIceConnectionChange(state:PeerConnection.IceConnectionState?){
                scope.launch{
                    if(_state.value.id!=s.id)return@launch
                    when(state){
                        PeerConnection.IceConnectionState.CONNECTED,PeerConnection.IceConnectionState.COMPLETED->{
                            _state.value=_state.value.copy(phase="connected");expiry?.cancel()
                        }
                        PeerConnection.IceConnectionState.FAILED,PeerConnection.IceConnectionState.CLOSED->end(false)
                        else->Unit
                    }
                }
            }
            override fun onTrack(t:RtpTransceiver?){
                val track=t?.receiver?.track() as? VideoTrack
                if(track!=null)scope.launch{if(_state.value.id==s.id)_remote.value=track}
            }
            override fun onAddTrack(r:RtpReceiver?,streams:Array<out MediaStream>?){
                val track=r?.track() as? VideoTrack
                if(track!=null)scope.launch{if(_state.value.id==s.id)_remote.value=track}
            }
            override fun onSignalingChange(x:PeerConnection.SignalingState?){}
            override fun onIceConnectionReceivingChange(x:Boolean){}
            override fun onIceGatheringChange(x:PeerConnection.IceGatheringState?){}
            override fun onIceCandidatesRemoved(x:Array<out IceCandidate>?){}
            override fun onAddStream(x:MediaStream?){}
            override fun onRemoveStream(x:MediaStream?){}
            override fun onDataChannel(x:DataChannel?){}
            override fun onRenegotiationNeeded(){}
            override fun onConnectionChange(x:PeerConnection.PeerConnectionState?){}
            override fun onSelectedCandidatePairChanged(x:CandidatePairChangeEvent?){}
            override fun onIceCandidateError(x:IceCandidateErrorEvent?){}
        })?:error("PeerConnection")
        pc=c
        audioSource=f.createAudioSource(MediaConstraints())
        audioTrack=f.createAudioTrack("vortex-audio",audioSource)
        c.addTrack(audioTrack,listOf("vortex"))
        if(s.video){
            val enumerator=Camera2Enumerator(context)
            val name=enumerator.deviceNames.firstOrNull{enumerator.isFrontFacing(it)}?:enumerator.deviceNames.firstOrNull()?:error("camera")
            capturer=enumerator.createCapturer(name,null)?:error("camera")
            videoSource=f.createVideoSource(false)
            texture=SurfaceTextureHelper.create("VortexCallCamera",eglContext)
            capturer!!.initialize(texture,context,videoSource!!.capturerObserver)
            capturer!!.startCapture(640,480,24)
            val track=f.createVideoTrack("vortex-video",videoSource);_local.value=track
            c.addTrack(track,listOf("vortex"))
        }
        return c
    }
    private suspend fun gather(c:PeerConnection):String=withTimeout(12000){
        while(c.iceGatheringState()!=PeerConnection.IceGatheringState.COMPLETE)delay(100)
        c.localDescription?.description?:error("local SDP")
    }
    private suspend fun createSdp(c:PeerConnection,isOffer:Boolean):SessionDescription=withTimeout(12000){
        suspendCancellableCoroutine{cont->
            val o=object:SdpObserver{
                override fun onCreateSuccess(s:SessionDescription?){if(cont.isActive){if(s!=null)cont.resume(s)else cont.resumeWithException(IllegalStateException("SDP"))}}
                override fun onCreateFailure(e:String?){if(cont.isActive)cont.resumeWithException(IllegalStateException(e))}
                override fun onSetSuccess(){}
                override fun onSetFailure(e:String?){}
            }
            if(isOffer)c.createOffer(o,MediaConstraints())else c.createAnswer(o,MediaConstraints())
        }
    }
    private suspend fun setSdp(c:PeerConnection,s:SessionDescription,local:Boolean)=withTimeout(12000){
        suspendCancellableCoroutine<Unit>{cont->
            val o=object:SdpObserver{
                override fun onCreateSuccess(s:SessionDescription?){}
                override fun onCreateFailure(e:String?){}
                override fun onSetSuccess(){if(cont.isActive)cont.resume(Unit)}
                override fun onSetFailure(e:String?){if(cont.isActive)cont.resumeWithException(IllegalStateException(e))}
            }
            if(local)c.setLocalDescription(o,s)else c.setRemoteDescription(o,s)
        }
    }
    fun mute(){scope.launch{val v=!_state.value.muted;audioTrack?.setEnabled(!v);_state.value=_state.value.copy(muted=v)}}
    fun camera(){scope.launch{val v=!_state.value.camera;_local.value?.setEnabled(v);_state.value=_state.value.copy(camera=v)}}
    fun hangup(){scope.launch{end(true)}}
    private fun end(notify:Boolean){
        val s=_state.value
        if(s.phase=="idle")return
        if(notify)scope.launch{mesh.get().sendIndividualSignal(s.peer,JSONObject().put("id",s.id).put("type","hangup").put("video",s.video).toString())}
        _state.value=DirectCallState()
        expiry?.cancel();sessionJob?.cancel();expiry=null;sessionJob=null;offer=null
        val local=_local.value;_local.value=null;_remote.value=null
        runCatching{capturer?.stopCapture()};runCatching{capturer?.dispose()};capturer=null
        runCatching{pc?.close()};runCatching{pc?.dispose()};pc=null
        runCatching{local?.dispose()};runCatching{audioTrack?.dispose()};audioTrack=null
        runCatching{videoSource?.dispose()};videoSource=null;runCatching{audioSource?.dispose()};audioSource=null
        runCatching{texture?.dispose()};texture=null
    }
}
