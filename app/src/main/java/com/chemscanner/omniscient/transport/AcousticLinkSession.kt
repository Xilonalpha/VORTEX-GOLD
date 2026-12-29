package com.chemscanner.omniscient.transport

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.os.SystemClock
import kotlinx.coroutines.*
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit foreground half-duplex audio. All PCM is ephemeral and bounded. */
@SuppressLint("MissingPermission")
class AcousticLinkSession(context:Context) {
    private val manager=context.applicationContext.getSystemService(AudioManager::class.java)
    private val busy=AtomicBoolean(false)
    private val stopped=AtomicBoolean(false)
    @Volatile private var record:AudioRecord?=null
    @Volatile private var track:AudioTrack?=null

    suspend fun play(kind:Int,raw:ByteArray,onProgress:(Int,Int)->Unit):Boolean=withContext(Dispatchers.IO){
        if(!busy.compareAndSet(false,true))return@withContext false
        stopped.set(false)
        var audio:AudioTrack?=null
        try{
            val speaker=manager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull{it.type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
                ?:return@withContext false
            val frames=AcousticFrames.encode(kind,raw,SecureRandom().nextLong())
            val min=AudioTrack.getMinBufferSize(AcousticModem.RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
            if(min<=0)return@withContext false
            val t=AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(AcousticModem.RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min,AcousticModem.RATE/5*2))
                .setTransferMode(AudioTrack.MODE_STREAM).build()
            audio=t;track=t
            if(stopped.get()||t.state!=AudioTrack.STATE_INITIALIZED)return@withContext false
            if(!t.setPreferredDevice(speaker))return@withContext false
            t.setVolume(0.5f)
            t.play()
            // Establish and inspect the actual Android route with silence before sending data.
            val silence=ShortArray(AcousticModem.RATE/10)
            var samples=0
            val routeDeadline=SystemClock.elapsedRealtime()+1500
            while(samples<silence.size){
                ensureActive()
                if(stopped.get()||SystemClock.elapsedRealtime()>=routeDeadline)return@withContext false
                val n=t.write(silence,samples,silence.size-samples,AudioTrack.WRITE_NON_BLOCKING)
                if(n<0)return@withContext false
                if(n==0){delay(8);continue}
                samples+=n
            }
            while(t.routedDevice==null&&SystemClock.elapsedRealtime()<routeDeadline){ensureActive();delay(15)}
            if(t.routedDevice?.type!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)return@withContext false
            val deadline=SystemClock.elapsedRealtime()+AcousticModem.durationMs(frames.size)+8000L
            for((index,frame) in frames.withIndex()){
                val pcm=AcousticModem.encode(frame)
                var at=0
                while(at<pcm.size){
                    ensureActive()
                    if(stopped.get()||SystemClock.elapsedRealtime()>=deadline||
                        t.routedDevice?.type!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)return@withContext false
                    // Nonblocking writes prevent a stuck audio device holding the foreground session.
                    val n=t.write(pcm,at,pcm.size-at,AudioTrack.WRITE_NON_BLOCKING)
                    if(n<0)return@withContext false
                    if(n==0){delay(8);continue}
                    at+=n;samples+=n
                }
                onProgress(index+1,frames.size)
            }
            // A successful write means queued PCM, not playback or delivery.
            while((t.playbackHeadPosition.toLong() and 0xffffffffL)<samples.toLong()){
                ensureActive()
                if(stopped.get()||SystemClock.elapsedRealtime()>=deadline||
                    t.routedDevice?.type!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)return@withContext false
                delay(20)
            }
            !stopped.get()
        }catch(e:CancellationException){throw e}
        catch(_:Exception){false}
        finally{
            track=null
            runCatching{audio?.pause()};runCatching{audio?.flush()};runCatching{audio?.release()}
            busy.set(false)
        }
    }

    suspend fun listen(onProgress:(Int,Int)->Unit):AcousticFrames.Transfer?=withContext(Dispatchers.IO){
        if(!busy.compareAndSet(false,true))return@withContext null
        stopped.set(false)
        var audio:AudioRecord?=null
        try{
            val mic=manager?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.firstOrNull{it.type==AudioDeviceInfo.TYPE_BUILTIN_MIC}
                ?:return@withContext null
            val min=AudioRecord.getMinBufferSize(AcousticModem.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
            if(min<=0)return@withContext null
            val r=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,AcousticModem.RATE,
                AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,AcousticModem.RATE/5*2))
            audio=r;record=r
            if(stopped.get()||r.state!=AudioRecord.STATE_INITIALIZED)return@withContext null
            val modem=AcousticModem.Decoder();val assembler=AcousticFrames.Assembler()
            var transfer:AcousticFrames.Transfer?=null
            val buffer=ShortArray(1920)
            if(!r.setPreferredDevice(mic))return@withContext null
            r.startRecording()
            if(r.recordingState!=AudioRecord.RECORDSTATE_RECORDING)return@withContext null
            val routeDeadline=SystemClock.elapsedRealtime()+1500
            while(r.routedDevice==null&&SystemClock.elapsedRealtime()<routeDeadline){ensureActive();delay(15)}
            if(r.routedDevice?.type!=AudioDeviceInfo.TYPE_BUILTIN_MIC)return@withContext null
            val deadline=SystemClock.elapsedRealtime()+AcousticFrames.TTL_MS
            var lastProgress=-1
            while(!stopped.get()&&SystemClock.elapsedRealtime()<deadline){
                ensureActive()
                if(r.routedDevice?.type!=AudioDeviceInfo.TYPE_BUILTIN_MIC)return@withContext null
                val n=r.read(buffer,0,buffer.size,AudioRecord.READ_NON_BLOCKING)
                if(n<0)return@withContext null
                if(n==0){delay(8);continue}
                modem.accept(buffer,n){frame->
                    if(transfer==null)transfer=assembler.accept(frame,SystemClock.elapsedRealtime())
                }
                if(transfer!=null)return@withContext transfer
                if(assembler.received()!=lastProgress){
                    lastProgress=assembler.received();onProgress(lastProgress,assembler.expected())
                }
            }
            null
        }catch(e:CancellationException){throw e}
        catch(_:Exception){null}
        finally{
            record=null;runCatching{audio?.stop()};runCatching{audio?.release()};busy.set(false)
        }
    }

    fun stop(){
        stopped.set(true)
        runCatching{record?.stop()};runCatching{track?.pause()};runCatching{track?.flush()}
    }
}
