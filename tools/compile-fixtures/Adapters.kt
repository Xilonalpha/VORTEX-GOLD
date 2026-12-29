package com.chemscanner.omniscient.marrow.services
// COMPILE-ONLY fixtures for neighboring application services. Not part of runtime.
class BlockchainNotaryService { fun registerNodeIdentity(nodeId: String, publicKeyBase64: String): Unit = error("compile fixture") }
class StarlinkService
class StarlinkMeshService { val peer: kotlinx.coroutines.flow.StateFlow<String?> get() = error("compile fixture"); fun disable(): Unit = error("compile fixture"); suspend fun sendViaSatellite(payload: String, expectedPeer: String): Boolean = error("compile fixture") }
class LiFiService { val isLinkActive: kotlinx.coroutines.flow.StateFlow<Boolean> get() = error("compile fixture"); fun transmitData(payload: String, secret: String): Boolean = error("compile fixture"); fun toggleOpticalLink(active: Boolean): Unit = error("compile fixture") }
class HeliosSyncService
class QuantumIotBridge




class TorManager { class Route; val route: kotlinx.coroutines.flow.StateFlow<Route?> get() = error("compile fixture"); fun stopTor(): Unit = error("compile fixture"); suspend fun send(payload: String, selected: Route): Boolean = error("compile fixture") }
