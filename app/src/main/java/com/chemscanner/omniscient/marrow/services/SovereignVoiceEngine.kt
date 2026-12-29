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
    private var voiceJob: Job? = null
    @Volatile private var voiceGeneration = 0L
    private val _isShadowLinkActive = MutableStateFlow(false)
    val isShadowLinkActive: StateFlow<Boolean> = _isShadowLinkActive

    private val activeAudioTracks = ConcurrentHashMap<String, AudioTrack>()
    private val playbackSlots = Semaphore(4)
    @Volatile private var selectedVoiceRoute: String? = null
    fun acceptsVoiceRoute(route: String): Boolean = _isShadowLinkActive.value && selectedVoiceRoute == route

    private var mediaRecorder: MediaRecorder? = null
    private var audioFile: File? = null

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    @Synchronized fun startShadowVoiceLink(secret: String, groupId: String? = null) {
        if (voiceJob?.isActive == true || audioRecord != null || mediaRecorder != null || !shadowMesh.get().localMediaAllowed()) return
        if (bufferSize <= 0 || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            globalKnowledge.logEvent("VOICE_ROOM", "Microphone unavailable or permission denied", 1)
            return
        }
        val generation = ++voiceGeneration
        voiceJob = scope.launch {
            var recorder: AudioRecord? = null
            try {
                val local = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channelIn, encoding, bufferSize)
                recorder = local
                synchronized(this@SovereignVoiceEngine) {
                    if (generation != voiceGeneration || !shadowMesh.get().localMediaAllowed()) return@launch
                    check(local.state == AudioRecord.STATE_INITIALIZED)
                    local.startRecording()
                    check(local.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    audioRecord = local
                    selectedVoiceRoute = groupId ?: "GLOBAL"
                    _isShadowLinkActive.value = true
                }
                globalKnowledge.logEvent("VOICE_ROOM", "Microphone recording active (local mesh)", 3)
                val buffer = ByteArray(minOf(bufferSize, 16384))
                while (isActive && generation == voiceGeneration && shadowMesh.get().localMediaAllowed()) {
                    val read = local.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    if (read > 0 && generation == voiceGeneration) shadowMesh.get().sendVoiceStreamChunk(buffer.copyOfRange(0, read), secret, groupId)
                }
            } catch (e: Exception) {
                Timber.w(e, "Voice recording stopped")
            } finally {
                synchronized(this@SovereignVoiceEngine) {
                    if (audioRecord === recorder) audioRecord = null
                    if (generation == voiceGeneration) {
                        _isShadowLinkActive.value = false; selectedVoiceRoute = null
                        releasePlayback()
                    }
                    runCatching { recorder?.stop() }
                    runCatching { recorder?.release() }
                }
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

    @Synchronized fun stopShadowVoiceLink() {
        voiceGeneration++
        _isShadowLinkActive.value = false
        selectedVoiceRoute = null
        voiceJob?.cancel()
        runCatching { audioRecord?.stop() } // unblocks read; owning coroutine releases recorder
        releasePlayback()
    }

    private fun releasePlayback() {
        synchronized(activeAudioTracks) {
            activeAudioTracks.values.forEach { track ->
                runCatching { track.stop() }
                runCatching { track.release() }
            }
            activeAudioTracks.clear()
        }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    @Synchronized fun startRecording(): Boolean {
        if (voiceJob?.isActive == true || audioRecord != null || mediaRecorder != null || !shadowMesh.get().localMediaAllowed() ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        var local: MediaRecorder? = null
        var file: File? = null
        return try {
            val target = File.createTempFile("vortex_voice_", ".m4a", context.cacheDir)
            file = target
            local = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            local.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(target.absolutePath)
                setMaxDuration(120000)
                prepare()
                start()
            }
            audioFile = file; mediaRecorder = local
            true
        } catch (e: Exception) {
            runCatching { local?.release() }; file?.delete()
            Timber.w(e, "Recording start failed")
            false
        }
    }

    @Synchronized fun stopRecording(): File? {
        val recorder = mediaRecorder ?: return null
        val file = audioFile
        mediaRecorder = null; audioFile = null
        return try {
            recorder.stop()
            file?.takeIf { it.length() > 0 } ?: run { file?.delete(); null }
        } catch (e: Exception) {
            file?.delete(); Timber.w(e, "Recording stop failed"); null
        } finally { runCatching { recorder.release() } }
    }

    fun cancelRecording() { stopRecording()?.delete() }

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

