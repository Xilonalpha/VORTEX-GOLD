package com.chemscanner.omniscient.transport

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.security.AcousticModem
import com.chemscanner.omniscient.security.PhysicalFrames
import com.chemscanner.omniscient.security.NearbyReceipt
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reconstructed original AudioRecord/AudioTrack path; audible, not ultrasonic steganography. */
class AcousticTransport(private val context: Context, private val report:(NearbyStatus)->Unit,
    private val incoming:suspend(ByteArray)->ByteArray?): NearbyAdapter {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val tx=Mutex()
    private val receiver=PhysicalFrames.Receiver()
    @Volatile private var closed=false
    @Volatile private var transmitting=false
    @Volatile private var recorder:AudioRecord?=null
    @Volatile private var waiting:CompletableDeferred<ByteArray?>?=null
    private fun status(detail:String,ready:Boolean=true)=report(NearbyStatus(detail=detail,ready=ready))
    @SuppressLint("MissingPermission")
    override fun start(){
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            status("Microphone permission missing",false);return
        }
        scope.launch {
            val rate=AcousticModem.RATE
            val min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
            if(min<=0){status("48 kHz microphone unavailable",false);return@launch}
            var local:AudioRecord?=null
            try {
                val record=AudioRecord(MediaRecorder.AudioSource.MIC,rate,AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,maxOf(8192,min*2))
                local=record;recorder=record
                if(record.state!=AudioRecord.STATE_INITIALIZED)error("AudioRecord")
                record.startRecording()
                status("Acoustic listening • audible • experimental hardware")
                fun decoder()=AcousticModem.Decoder { frame ->
                    val batch=receiver.accept(frame,android.os.SystemClock.elapsedRealtime())
                    if(batch!=null && !closed && !transmitting) {
                        if(batch.size==NearbyReceipt.SIZE) waiting?.complete(batch)
                        else if(waiting==null) scope.launch {
                            val receipt=incoming(batch)
                            if(receipt!=null && !closed) {
                                delay(1000)
                                runCatching { emit(receipt) }
                                if(!closed)status("Acoustic receipt emitted; listening")
                            }
                        }
                    }
                }
                var d=decoder()
                val buf=ShortArray(2048)
                while(isActive&&!closed){
                    val n=record.read(buf,0,buf.size)
                    if(n<0)error("AudioRecord read $n")
                    if(transmitting){d=decoder();receiver.reset()}
                    else if(n>0)d.push(buf,n)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(!closed)status("Acoustic unavailable: ${e.javaClass.simpleName}",false)}
            finally{recorder=null;runCatching{local?.stop()};runCatching{local?.release()}}
        }
    }
    override fun select(id:String){}
    override suspend fun send(batch:ByteArray):ByteArray?=withContext(Dispatchers.IO){
        if(closed||batch.size>PhysicalFrames.MAX||waiting!=null)return@withContext null
        val reply=CompletableDeferred<ByteArray?>()
        waiting=reply
        try{
            emit(batch)
            if(closed)return@withContext null
            status("Acoustic: waiting for authenticated receipt")
            withTimeoutOrNull(25000){reply.await()}
        }finally{waiting=null;if(!closed)status("Acoustic listening")}
    }
    private suspend fun emit(data:ByteArray)=tx.withLock{
        if(closed)return@withLock
        val rate=AcousticModem.RATE
        val min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
        require(min>0)
        val track=AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min*2,8192)).setTransferMode(AudioTrack.MODE_STREAM).build()
        transmitting=true
        try {
            check(track.state==AudioTrack.STATE_INITIALIZED)
            track.play()
            var samples=0L
            val frames=PhysicalFrames.split(data)
            for((index,frame) in frames.withIndex()){
                currentCoroutineContext().ensureActive()
                if(closed)return@withLock
                status("Acoustic transmitting ${index+1}/${frames.size}")
                val pcm=AcousticModem.encode(frame)
                var p=0
                while(p<pcm.size){
                    currentCoroutineContext().ensureActive()
                    if(closed)return@withLock
                    val n=track.write(pcm,p,minOf(pcm.size-p,2048),AudioTrack.WRITE_BLOCKING)
                    check(n>0);p+=n;samples+=n
                }
            }
            withTimeout(5000){while((track.playbackHeadPosition.toLong() and 0xffffffffL)<samples){delay(20)}}
        }finally{
            runCatching{track.stop()};track.release();transmitting=false
        }
    }
    override fun close(){closed=true;waiting?.complete(null);runCatching{recorder?.stop()};scope.cancel()}
}
