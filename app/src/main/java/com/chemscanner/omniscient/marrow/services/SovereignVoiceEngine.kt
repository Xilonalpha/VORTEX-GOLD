package com.chemscanner.omniscient.marrow.services

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Build
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SOVEREIGN VOICE ENGINE v4.3 - OMEGA STABILITY
 * MISSION: Multi-peer synchronized voice streaming with modern API compatibility.
 * AUTHORITY: ARCHITECT XILON.
 */
@Singleton
class SovereignVoiceEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val globalKnowledge: GlobalKnowledgeRepository,
    private val shadowMesh: Lazy<ShadowMeshService>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    private val sampleRate = 16000
    private val channelIn = AudioFormat.CHANNEL_IN_MONO
    private val channelOut = AudioFormat.CHANNEL_OUT_MONO
    private val encoding = AudioFormat.ENCODING_PCM_16BIT
    private val bufferSize = AudioRecord.getMinBufferSize(sampleRate, channelIn, encoding)

    private var audioRecord: AudioRecord? = null
    private val _isShadowLinkActive = MutableStateFlow(false)
    val isShadowLinkActive: StateFlow<Boolean> = _isShadowLinkActive

    private val activeAudioTracks = ConcurrentHashMap<String, AudioTrack>()
    private val playbackSlots = Semaphore(4)
    @Volatile private var selectedVoiceRoute: String? = null
    fun acceptsVoiceRoute(route: String): Boolean = _isShadowLinkActive.value && selectedVoiceRoute == route

    private var mediaRecorder: MediaRecorder? = null
    private var audioFile: File? = null

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startShadowVoiceLink(secret: String, groupId: String? = null) {
        if (_isShadowLinkActive.value) return
        
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            globalKnowledge.logEvent("VOICE_ROOM", "Permission Denied: RECORD_AUDIO", 1)
            return
        }

        selectedVoiceRoute = groupId ?: "GLOBAL"
        _isShadowLinkActive.value = true

        scope.launch {
            try {
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelIn,
                    encoding,
                    bufferSize
                )

                if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    globalKnowledge.logEvent("VOICE_ROOM", "Mic Initialization Failed", 1)
                    stopShadowVoiceLink()
                    return@launch
                }

                audioRecord?.startRecording()
                globalKnowledge.logEvent("VOICE_ROOM", "Connected to Sovereign Voice Channel", 5)

                val buffer = ByteArray(bufferSize)
                while (_isShadowLinkActive.value && isActive) {
                    val read = audioRecord?.read(buffer, 0, buffer.size) ?: 0
                    if (read < 0) { stopShadowVoiceLink(); break }
                    if (read > 0) {
                        val pcmChunk = buffer.copyOfRange(0, read)
                        shadowMesh.get().sendVoiceStreamChunk(pcmChunk, secret, groupId)
                    }
                }
            } catch (e: SecurityException) {
                Timber.e(e, "Security Exception in Voice Room")
                globalKnowledge.logEvent("VOICE_ROOM", "Security Exception: ${e.message}", 1)
                stopShadowVoiceLink()
            } catch (e: Exception) {
                Timber.e(e, "Voice Room Failure")
                stopShadowVoiceLink()
            }
        }
    }

    fun receiveVoiceStreamChunk(senderId: String, pcmData: ByteArray) {
        if (!_isShadowLinkActive.value || pcmData.size !in 2..16384 || !playbackSlots.tryAcquire()) return
        scope.launch {
            try {
                val track = synchronized(activeAudioTracks) {
                    if (!_isShadowLinkActive.value || (!activeAudioTracks.containsKey(senderId) && activeAudioTracks.size >= 4)) return@launch
                    activeAudioTracks.getOrPut(senderId) {
                    AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                        .setAudioFormat(AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelOut)
                            .build())
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build().apply { play() }
                    }
                }
                track.write(pcmData, 0, pcmData.size)
            } catch (e: Exception) {
                Timber.e(e, "Playback Error for peer $senderId")
            } finally { playbackSlots.release() }
        }
    }

    fun stopShadowVoiceLink() {
        _isShadowLinkActive.value = false
        selectedVoiceRoute = null
        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Timber.d("AudioRecord stop failed: ${e.message}")
        }
        audioRecord?.release()
        audioRecord = null
        
        synchronized(activeAudioTracks) { activeAudioTracks.values.forEach { 
            try {
                it.stop()
            } catch (e: Exception) {
                Timber.d("AudioTrack stop failed: ${e.message}")
            }
            it.release() 
        }
        activeAudioTracks.clear() }
        globalKnowledge.logEvent("VOICE_ROOM", "Disconnected from Voice Room", 3)
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startRecording() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            globalKnowledge.logEvent("RECORDER", "Permission Denied: RECORD_AUDIO", 1)
            return
        }

        try {
            audioFile = File(context.cacheDir, "sovereign_voice_temp.m4a")
            mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(audioFile?.absolutePath)
                prepare()
                start()
            }
        } catch (e: SecurityException) {
            Timber.e(e, "Security Exception during recording")
        } catch (e: Exception) { 
            Timber.e(e) 
        }
    }

    fun stopRecording(): File? {
        return try {
            mediaRecorder?.apply { stop(); release() }
            mediaRecorder = null
            audioFile
        } catch (e: Exception) { 
            Timber.e(e, "Stop recording failed")
            null 
        }
    }

    fun playLastVoice() {
        // FIX: Sincronizat extensia la .m4a pentru a se potrivi cu fișierul real salvat de ShadowMeshService
        val lastVoice = File(context.cacheDir, "last_voice_recv.m4a")
        if (lastVoice.exists()) {
            try {
                MediaPlayer().apply {
                    setDataSource(lastVoice.absolutePath)
                    prepare()
                    start()
                    setOnCompletionListener { release() }
                }
            } catch (e: Exception) {
                Timber.e(e, "Error playing last voice")
            }
        }
    }
}
