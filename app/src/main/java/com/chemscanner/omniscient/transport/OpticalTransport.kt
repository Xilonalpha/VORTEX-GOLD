package com.chemscanner.omniscient.transport

import android.util.Base64
import com.chemscanner.omniscient.security.PhysicalFrames
import com.chemscanner.omniscient.security.NearbyReceipt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class OpticalUi(val mode:String="idle",val code:String="",val detail:String="Open camera to receive")
/** Real QR screen/camera framing. Manual direction reversal for acknowledgment. */
class OpticalTransport(private val ui:MutableStateFlow<OpticalUi>,private val report:(NearbyStatus)->Unit,
    private val incoming:suspend(ByteArray)->ByteArray?):NearbyAdapter{
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private val receiver=PhysicalFrames.Receiver()
    @Volatile private var closed=false
    @Volatile private var waiting:CompletableDeferred<ByteArray?>?=null
    @Volatile private var accepting=false
    override fun start(){ui.value=OpticalUi();report(NearbyStatus(detail="QR optical ready • point camera at other screen",ready=true))}
    override fun select(id:String){}
    fun scan(){if(!closed&&!accepting)ui.value=OpticalUi("scan",detail=if(waiting!=null)"Scan authenticated receipt" else "Scan incoming frames")}
    fun idle(){if(!closed&&waiting==null&&!accepting){receiver.reset();ui.value=OpticalUi()}}
    fun accept(text:String){
        if(closed||ui.value.mode!="scan"||text.length>900)return
        try{
            if(text.startsWith("VG6A:")&&waiting!=null){
                val tag=Base64.decode(text.substring(5),Base64.NO_WRAP)
                if(tag.size==NearbyReceipt.SIZE)waiting?.complete(tag)
            }else if(text.startsWith("VG6D:")&&waiting==null&&!accepting){
                val batch=receiver.accept(Base64.decode(text.substring(5),Base64.NO_WRAP),android.os.SystemClock.elapsedRealtime())
                if(batch!=null){
                    accepting=true
                    scope.launch {
                        try{
                            val tag=incoming(batch)
                            if(!closed)ui.value=if(tag==null)OpticalUi(detail="Frame received but authentication failed") else
                                OpticalUi("receipt","VG6A:"+Base64.encodeToString(tag,Base64.NO_WRAP),"Show receipt to sender")
                        }finally{accepting=false}
                    }
                }else if(receiver.count()>0)ui.value=ui.value.copy(detail="Received ${receiver.received()}/${receiver.count()} frames")
            }
        }catch(_:Exception){}
    }
    override suspend fun send(batch:ByteArray):ByteArray?{
        if(closed||waiting!=null||accepting||batch.size>PhysicalFrames.MAX)return null
        val reply=CompletableDeferred<ByteArray?>()
        waiting=reply
        val frames=PhysicalFrames.split(batch).map{"VG6D:"+Base64.encodeToString(it,Base64.NO_WRAP)}
        ui.value=OpticalUi("send",frames[0],"Show screen to receiver • 1/${frames.size}")
        try{
            return coroutineScope {
                val animation=launch{
                    var i=0
                    while(isActive&&!closed&&ui.value.mode=="send"){
                        ui.value=OpticalUi("send",frames[i],"Show screen to receiver • ${i+1}/${frames.size}")
                        i=(i+1)%frames.size;delay(800)
                    }
                }
                try{withTimeoutOrNull(300000){reply.await()}}
                finally{animation.cancelAndJoin()}
            }
        }finally{waiting=null;if(!closed)ui.value=OpticalUi(detail="Transfer ended")}
    }
    override fun close(){closed=true;waiting?.complete(null);scope.cancel();receiver.reset();ui.value=OpticalUi()}
}
