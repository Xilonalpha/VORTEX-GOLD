package com.chemscanner.omniscient.marrow.repository

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.parcelize.Parcelize
import java.util.UUID

/**
 * SOVEREIGN CHAT CORE DATA STRUCTURES - v2.4
 * AUTHORITY: ARCHITECT XILON.
 */

@Keep
@Parcelize
data class ShadowMeshStatus(
    val ghostNodes: Int = 0,
    val encryptionLevel: String = "Standard",
    val isDarkRelayActive: Boolean = false,
    val nodes: Int = 0,
    val throughput: Float = 0f,
    val latency: Float = 0f
) : Parcelable

@Keep
@Parcelize
@Entity(tableName = "system_events")
data class SystemEvent(
    @PrimaryKey(autoGenerate = true) val eventId: Long = 0,
    val module: String,
    val description: String,
    val timestamp: Long = System.currentTimeMillis(),
    val importance: Int = 1,
    val groupId: String? = null,
    val senderId: String? = null
) : Parcelable

@Keep
@Parcelize
data class SovereignGroup(
    val groupId: String,
    val groupName: String,
    val sharedSecret: String,
    val inviteCode: String = UUID.randomUUID().toString().take(6).uppercase()
) : Parcelable

@Keep
@Parcelize
data class EnvironmentalSignals(
    val emfIntensity: Float = 0f,
    val barometricPressure: Float = 1013.25f,
    val ambientLuminosity: Float = 0f,
    val acousticResonance: Float = 0f,
    val seismicIntensity: Float = 0f
) : Parcelable

@Keep
@Parcelize
data class StarlinkMeshStatus(
    val activeNodes: Int = 0,
    val signalCoherence: Float = 0f,
    val virtualApertureKm: Double = 0.0,
    val laserLinkActive: Boolean = false,
    val networkLatencyMs: Int = 0,
    val meshAnomalyDetected: Boolean = false,
    val currentCoordinates: String = "SEARCHING...",
    val lastSatelliteName: String = "NONE"
) : Parcelable

@Keep
@Parcelize
data class OmegaState(
    val evolutionLevel: Int = 50,
    val realityIntegrity: Float = 1.0f,
    val multiverseCoherence: Float = 1.0f,
    val isOmegaProtocolActive: Boolean = true
) : Parcelable

@Keep
@Parcelize
data class IoTNode(
    val id: String, 
    val status: String, 
    val lastPulse: Long
) : Parcelable

@Keep
@Parcelize
data class SatelliteOrbit(
    val name: String, 
    val latitude: Double, 
    val longitude: Double, 
    val altitude: Double, 
    val velocityKms: Double
) : Parcelable

@Keep
@Parcelize
data class VoiceState(
    val isListening: Boolean = false, 
    val mode: VoiceMode = VoiceMode.ACTIVE, 
    val pendingAction: String? = null
) : Parcelable

@Keep
enum class VoiceMode { ACTIVE, SILENT, WAITING_FOR_DECISION }
@Keep
enum class MasterLockState { LOCKED, VOICE_RECOGNITION_PENDING, UNLOCKED }

@Keep
@Parcelize
data class ModelDownloadStatus(
    val fileName: String, 
    val progress: Float, 
    val isDownloading: Boolean = false
) : Parcelable

@Keep
@Parcelize
data class MinerState(
    val hashrate: Double = 0.0, 
    val totalRevenue: Double = 0.0, 
    val isActive: Boolean = false
) : Parcelable

@Keep
@Parcelize
data class ServiceState(
    val isVeraRubinActive: Boolean = false,
    val isDsnActive: Boolean = false,
    val isStarlinkActive: Boolean = false,
    val isJwstActive: Boolean = false,
    val isCernActive: Boolean = false,
    val isCopernicusActive: Boolean = false,
    val isSentinel2Active: Boolean = false,
    val isSolarActive: Boolean = false,
    val isHubbleActive: Boolean = false,
    val isTessActive: Boolean = false,
    val isIssActive: Boolean = false,
    val isPlanetaryDefenseActive: Boolean = false,
    val isDragonLinkActive: Boolean = false
) : Parcelable

@Keep
@Parcelize
data class OrbitalObject(
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitude: Double = 0.0,
    val velocityKms: Double = 0.0
) : Parcelable

@Keep
@Parcelize
data class WatchSyncStatus(
    val isConnected: Boolean = false,
    val externalHeartRate: Int = 0,
    val bloodOxygen: Float = 0f,
    val stressIndex: Float = 0f
) : Parcelable

@Keep
@Parcelize
data class BiometricVitality(
    val heartRate: Int = 70,
    val stressLevel: Float = 0.2f
) : Parcelable

@Keep
@Parcelize
data class NeuralAvatarState(
    val isManifested: Boolean = false,
    val auraColor: String = "#FFD700"
) : Parcelable

@Keep @Parcelize data class BrainActivity(val timestamp: Long = System.currentTimeMillis()) : Parcelable
@Keep @Parcelize data class VoidState(val isCoherent: Boolean = true) : Parcelable
@Keep @Parcelize data class DsnSignal(val antenna: String = "") : Parcelable
@Keep @Parcelize data class NeoObject(val id: String = "") : Parcelable
@Keep @Parcelize data class PharmaGenome(val drugName: String = "") : Parcelable
@Keep @Parcelize data class TerahertzScan(val targetId: String = "") : Parcelable
@Keep @Parcelize data class GnssGravimetryState(val timestamp: Long = System.currentTimeMillis()) : Parcelable
@Keep @Parcelize data class CosmicAlert(val timestamp: Long = System.currentTimeMillis()) : Parcelable
@Keep @Parcelize data class SpaceWeather(val statusMessage: String = "OK") : Parcelable
@Keep @Parcelize data class CopernicusData(val status: String = "OK") : Parcelable
@Keep @Parcelize data class Sentinel2Data(val status: String = "OK") : Parcelable
@Keep @Parcelize data class SolarObservatoryData(val status: String = "OK") : Parcelable
@Keep @Parcelize data class GalacticObservatoryData(val status: String = "OK") : Parcelable
@Keep @Parcelize data class IssStationData(val status: String = "OK") : Parcelable
@Keep @Parcelize data class PlanetaryDefenseData(val neoList: List<NeoObject> = emptyList()) : Parcelable
@Keep @Parcelize data class ChineseSatelliteData(val status: String = "OK") : Parcelable
@Keep @Parcelize data class TemporalState(val summary: String = "") : Parcelable
@Keep @Parcelize data class SovereignMetrics(val speed: String = "OK") : Parcelable
@Keep @Parcelize data class HiveStatus(val connectedNodes: Int = 0) : Parcelable
@Keep @Parcelize data class NeuralSoulFragment(val timestamp: Long = System.currentTimeMillis()) : Parcelable
@Keep @Parcelize data class IotNodeStatus(val id: String = "", val status: String = "") : Parcelable
@Keep @Parcelize data class XenoStatus(val isFirstContactActive: Boolean = false) : Parcelable

@Keep
enum class UniversalLaw { QUANTUM_TUNNELING, PROBABILITY_COLLAPSE, DIMENSIONAL_SHIFT }
