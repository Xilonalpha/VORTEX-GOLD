package com.chemscanner.omniscient.marrow.services
// COMPILE-ONLY fixtures for neighboring application services. Not part of runtime.
class BlockchainNotaryService { fun registerNodeIdentity(nodeId: String, publicKeyBase64: String): Unit = error("compile fixture") }
class StarlinkService
class StarlinkMeshService { fun setShadowMeshReference(ref: ShadowMeshService): Unit = error("compile fixture") }
class LiFiService { fun transmitData(payload: String): Unit = error("compile fixture") }
class HeliosSyncService
class QuantumIotBridge
