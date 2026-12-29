# VORTEX Ultimate — matrice de prezență (Lot U01)

Coloanele sunt toate cele 11 fișiere originale, în ordinea de mai jos. S = fișier sursă cu numele indicat sau declarație de clasă/obiect; D = definiție de clasă DEX (nu doar șir de text); — = nu a fost găsit prin acest criteriu nominal, **nu dovedește inexistența**. Nu este o matrice de validare runtime. Clasele interne și bibliotecile terțe nu sunt incluse.

- G: `src(1).zip`
- O: `OFICIALCHAT.apk`
- A: `asovergei2.zip`
- C: `chaat.apk`
- V: `VERS.apk`
- S2: `Sov2re.apk`
- S: `sovergein.apk`
- K: `src.zip`
- KA: `app-debug.zip`
- F: `SovereignMesh_v1.0.zip`
- F2: `SovereignMesh_v1.0(1).zip`

| Funcție | G | O | A | C | V | S2 | S | K | KA | F | F2 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| P2P TCP/UDP | S | D | S | D | D | D | — | — | — | — | — |
| Shadow messages/files | S | D | S | D | D | D | D | — | — | — | — |
| Multi-transport routing | — | — | — | — | — | D | — | S | D | S | S |
| BLE | — | — | — | — | — | D | — | S | D | — | — |
| WiFi Direct | — | — | — | — | — | — | — | S | D | — | — |
| Optical torch | S | D | S | D | D | D | D | — | — | — | — |
| Acoustic | — | — | — | — | — | D | — | S | D | S | S |
| Kinetic handshake | — | — | — | — | — | D | — | — | — | — | — |
| LoRa | — | — | — | — | — | D | — | — | — | — | — |
| Satellite | S | D | S | D | D | D | D | S | D | — | — |
| Onion | S | D | — | — | — | D | — | — | — | — | — |
| VPN | S | D | S | D | D | D | D | — | — | S | S |
| MQTT/IoT | S | D | S | D | D | D | D | — | — | — | — |
| Helios | S | D | S | D | D | D | D | — | — | — | — |
| Voice | S | D | S | D | D | D | — | — | — | — | — |
| Voice/video call | — | — | — | — | — | D | — | S | D | S | S |
| Relay/broker | — | — | — | — | — | — | — | S | D | S | S |
| PQ primitive/JNI | — | — | — | — | — | — | — | S | D | S | S |
| PQ ratchet | — | — | — | — | — | — | — | S | D | S | S |
| Individual identity/trust | — | — | — | — | — | — | — | S | D | S | S |
| Seed backup | — | — | — | — | — | — | — | S | D | — | — |
| Ring LWE | — | — | — | — | — | — | — | S | D | — | — |
| SQLCipher storage | — | — | — | — | — | — | — | S | D | S | S |
| Notary | S | D | S | D | D | D | D | — | — | — | — |
| QR contacts | — | — | — | — | — | D | — | S | D | — | — |
| NFC contacts | — | — | — | — | — | — | — | S | D | — | — |
| Panic/biometric | — | — | — | — | — | — | — | S | D | S | S |
| Lens | — | — | S | D | D | — | D | — | — | — | — |
| AI | — | — | — | — | — | — | D | — | — | — | — |
| Text to speech | — | — | — | — | — | D | D | — | — | — | — |
| External app bridge | S | D | — | — | — | D | — | — | — | — | — |
| WebSocket/gRPC | — | — | — | — | — | D | — | — | — | — | — |
| Ghost/input shield | — | — | — | — | — | D | — | — | — | — | — |
| Message service | — | — | — | — | — | — | — | S | D | S | S |

## Dovezi pe funcție (nume de fișiere/clase)

### P2P TCP/UDP
- G: `SovereignP2PEngine`
- O: `SovereignP2PEngine`
- A: `SovereignP2PEngine`
- C: `SovereignP2PEngine`
- V: `SovereignP2PEngine`
- S2: `SovereignP2PEngine`
### Shadow messages/files
- G: `ShadowMeshService`
- O: `ShadowMeshService`
- A: `ShadowMeshService`
- C: `ShadowMeshService`
- V: `ShadowMeshService`
- S2: `ShadowMeshService`
- S: `ShadowMeshService`
### Multi-transport routing
- S2: `SmartTransportRouter`
- K: `TransportMatrix`
- KA: `TransportMatrix`
- F: `TransportMatrix`, `transport_matrix`
- F2: `TransportMatrix`, `transport_matrix`
### BLE
- S2: `BluetoothMeshService`
- K: `BleMeshTransport`
- KA: `BleMeshTransport`
### WiFi Direct
- K: `WifiDirectTransport`
- KA: `WifiDirectTransport`
### Optical torch
- G: `LiFiService`
- O: `LiFiService`
- A: `LiFiService`
- C: `LiFiService`
- V: `LiFiService`
- S2: `LiFiService`
- S: `LiFiService`
### Acoustic
- S2: `XSonicService`
- K: `AcousticSteganography`, `AcousticTransport`
- KA: `AcousticTransport`
- F: `acoustic_steganography`
- F2: `acoustic_steganography`
### Kinetic handshake
- S2: `XKineticService`
### LoRa
- S2: `LoRaService`
### Satellite
- G: `StarlinkMeshService`, `StarlinkService`
- O: `StarlinkMeshService`, `StarlinkService`
- A: `StarlinkMeshService`, `StarlinkService`
- C: `StarlinkMeshService`, `StarlinkService`
- V: `StarlinkMeshService`
- S2: `SovereignSatelliteUplink`, `SovereignStarlinkDirect`, `StarlinkMeshService`, `StarlinkService`
- S: `StarlinkMeshService`
- K: `SatelliteSmsReceiver`, `StarlinkDTCTransport`
- KA: `SatelliteSmsReceiver`, `StarlinkDTCTransport`
### Onion
- G: `TorManager`
- O: `TorManager`
- S2: `TorManager`, `TorService`
### VPN
- G: `SovereignVpnService`
- O: `SovereignVpnService`
- A: `SovereignVpnService`
- C: `SovereignVpnService`
- V: `SovereignVpnService`
- S2: `SovereignVpnService`
- S: `SovereignVpnService`
- F: `pq_mesh_vpn`
- F2: `pq_mesh_vpn`
### MQTT/IoT
- G: `QuantumIotBridge`
- O: `QuantumIotBridge`
- A: `QuantumIotBridge`
- C: `QuantumIotBridge`
- V: `QuantumIotBridge`
- S2: `QuantumIotBridge`
- S: `QuantumIotBridge`
### Helios
- G: `HeliosSyncService`
- O: `HeliosSyncService`
- A: `HeliosSyncService`
- C: `HeliosSyncService`
- V: `HeliosSyncService`
- S2: `HeliosSyncService`
- S: `HeliosSyncService`
### Voice
- G: `SovereignVoiceEngine`
- O: `SovereignVoiceEngine`
- A: `SovereignVoiceEngine`
- C: `SovereignVoiceEngine`
- V: `SovereignVoiceEngine`
- S2: `SovereignAudioService`, `SovereignVoiceEngine`
### Voice/video call
- S2: `SovereignVideoService`
- K: `CallService`
- KA: `CallService`
- F: `CallService`, `call_service`
- F2: `CallService`, `call_service`
### Relay/broker
- K: `PhantomRelayTransport`
- KA: `PhantomRelayTransport`
- F: `PhantomRelayTransport`, `phantom_relay`
- F2: `PhantomRelayTransport`, `phantom_relay`
### PQ primitive/JNI
- K: `LibOQS`, `PQCryptoCore`, `SovereignCryptoEngine`
- KA: `LibOQS`, `SovereignCryptoEngine`
- F: `SovereignCryptoEngine`, `pq_crypto_core`
- F2: `SovereignCryptoEngine`, `pq_crypto_core`
### PQ ratchet
- K: `PQDoubleRatchet`, `PQX3DH`
- KA: `PQDoubleRatchet`, `PQX3DH`
- F: `PQDoubleRatchet`, `PQX3DH`, `pq_double_ratchet`
- F2: `PQDoubleRatchet`, `PQX3DH`, `pq_double_ratchet`
### Individual identity/trust
- K: `IdentityManager`
- KA: `IdentityManager`
- F: `IdentityManager`, `identity_manager`
- F2: `IdentityManager`, `identity_manager`
### Seed backup
- K: `MnemonicUtils`
- KA: `MnemonicUtils`
### Ring LWE
- K: `RONAQCI`
- KA: `RONAQCI`
### SQLCipher storage
- K: `DatabaseManager`, `SovereignStorage`
- KA: `DatabaseManager`, `SovereignStorage`
- F: `SovereignStorage`, `sovereign_storage`
- F2: `SovereignStorage`, `sovereign_storage`
### Notary
- G: `BlockchainNotaryService`
- O: `BlockchainNotaryService`
- A: `BlockchainNotaryService`
- C: `BlockchainNotaryService`
- V: `BlockchainNotaryService`
- S2: `BlockchainNotaryService`
- S: `BlockchainNotaryService`
### QR contacts
- S2: `QrCodeService`
- K: `QRGenerator`, `QRScanner`
- KA: `QRGenerator`
### NFC contacts
- K: `NFCContactActivity`
- KA: `NFCContactActivity`
### Panic/biometric
- K: `HardwareSecurityManager`, `PanicManager`, `SecurityFeatures`
- KA: `HardwareSecurityManager`, `PanicManager`
- F: `security_features`
- F2: `security_features`
### Lens
- A: `SovereignLensService`
- C: `SovereignLensService`
- V: `SovereignLensService`
- S: `SovereignLensService`
### AI
- S: `GeminiService`, `LocalNeuralEngine`, `MentorCouncilService`, `ModelProvider`
### Text to speech
- S2: `TextToSpeechService`
- S: `TextToSpeechService`
### External app bridge
- G: `ExternalBridgeService`
- O: `ExternalBridgeService`
- S2: `ExternalBridgeService`
### WebSocket/gRPC
- S2: `QuantumGrpcService`, `WebSocketService`
### Ghost/input shield
- S2: `SovereignGhostService`, `SovereignInputShield`, `SovereignSecurityGuard`
### Message service
- K: `MessageService`
- KA: `MessageService`
- F: `MessageService`, `message_service`
- F2: `MessageService`, `message_service`

## Inventar DEX pe aplicație (metode definite, fără clase interne)

### O — OFICIALCHAT.apk
- classes.dex `BlockchainNotaryService`: loadRegistryFromStorage(114), updateActivePeers(78), notarizeDiscovery(36), notarizeEvent(31), registerNodeIdentity(83).
- classes.dex `ExternalBridgeService`: launchSignalPhantom(59), launchTelegramPhantom(59), launchWhatsAppPhantom(59), deployIdentityShield(16), initiatePhantomCall(26).
- classes.dex `HeliosSyncService`: attachGalacticListener(11), processIncomingGalacticPacket(15), initiateHeliosLink(53), injectSignalIntoFlux(21), isEnvironmentActive(3), onAccuracyChanged(1), onSensorChanged(47).
- classes.dex `LiFiService`: handleIncomingChar(77), isLinkActive(3), onAccuracyChanged(1), onSensorChanged(107), toggleOpticalLink(63), transmitData(44).
- classes.dex `QuantumIotBridge`: assemblePacket(55), clientId_delegate$lambda$0(36), executeVpnRelay(25), handleIncomingTraffic(18), handleLicenseRevocation(33), handleUserSpaceTcpFlow(32), monitorAndPublish(16), observeGroupChanges(15), observeSatelliteStatus(15), observeTimeSync(15), resubscribeAll(329), sendVpnResponse(143), startNodeWatchdog(16), startTopicRotationLoop(15), handleVpnRequestFromMesh(131), handleVpnResponseFromMesh(130), isConnected(14), publishSignal(93), subscribeToTopic(54), tunnelAiRequest(104), tunnelVpnPacket(166).
- classes.dex `RealityPulse`: fără metode non-boilerplate selectate.
- classes.dex `ShadowMeshService`: DeterministicRandom(6), applySecurityPadding(61), calculateSaltForWindow(55), createNotificationChannel(29), decryptAndHandle$default(15), decryptFinal(380), deriveKyberPrivateKey(59), deriveKyberPublicKey(59), deriveOMEGAKey(61), encrypt$write(50), handleFileChunk(198), handleIdentityPulse(58), handlePQ(15), handlePQ$default(9), handleVoiceChunk(169), handleVoiceLive(20), hashPayload(45), hashPayload$lambda$15(25), loadIdentity(150), monitorSatelliteConstellation(16), observeSecretChanges(16), removeSecurityPadding(46), sendIncomingNotification(132), sendSovereignMessage$default(28), startIdentityHeartbeat(27), syncPQKeys(74), unwrapSteganography(14), wrapInSteganography(36), activateShadowMesh(100), applyRomanianShuffler$app_release(77), broadcastMyIdentity(15), deactivateShadowMesh(65), decryptAndHandle(53), encrypt(261), playLastVoice(12), sendSovereignFile(38), sendSovereignMessage(33), sendSovereignVoice(32), sendVoiceStreamChunk(32).
- classes.dex `SovereignChatService`: acquireWakeLock(43), createNotification(64), createNotificationChannel(24), startLicenseHeartbeat(27), onBind(2), onCreate(10), onDestroy(31), onStartCommand(56), onTaskRemoved(14).
- classes.dex `SovereignP2PEngine`: acquireLocks(67), broadcastLocalPresence(15), generateBlindedId(98), generateBlindedId$lambda$2(25), handleTcpClient(15), sendTcpData(15), startDiscoveryLoop(15), startDiscoveryReceiver(15), startTcpServer(15), syncIdentityWithPeer(15), updatePeerActivity$default(9), broadcastMessage(45), registerPeer(99), startEngine(42), stopEngine(54), updatePeerActivity(29).
- classes.dex `SovereignVoiceEngine`: playLastVoice$lambda$4$lambda$3(4), startShadowVoiceLink$default(9), isShadowLinkActive(3), playLastVoice(58), receiveVoiceStreamChunk(26), startRecording(117), startShadowVoiceLink(69), stopRecording(30), stopShadowVoiceLink(142).
- classes.dex `SovereignVpnService`: applyTerrestrialObfuscation(39), createNotification(52), createNotificationChannel(27), observeSatelliteStatus(15), runRealVpnLoop(24), startSovereignForeground(22), startVpn(36), startVpn$lambda$0(11), stopVpn(23), writeResponseToTunnel(18), onCreate(13), onDestroy(7), onStartCommand(26), onTaskRemoved(14).
- classes.dex `StarlinkMeshService`: startActiveTelemetry(27), startConstellationWatch(15), startOrbitalListener(27), stopOrbitalListener(12), isMeshActive(3), sendViaSatellite(41), updateMeshStatus(38).
- classes.dex `StarlinkService`: connectToStarlink(74), startSatelliteMonitoring(15), isSatelliteActive(3).
- classes.dex `TorManager`: isTorReady(3), startTor(31), stopTor(50).
### C — chaat.apk
- classes5.dex `BlockchainNotaryService`: loadRegistryFromStorage(124), updateActivePeers(94), addAttestation(147), notarizeDiscovery(38), registerNodeIdentity(92).
- classes5.dex `HeliosSyncService`: attachGalacticListener(13), processIncomingGalacticPacket(18), initiateHeliosLink(59), injectSignalIntoFlux(23), isEnvironmentActive(3), onAccuracyChanged(1), onSensorChanged(48).
- classes5.dex `LiFiService`: handleIncomingChar(90), isLinkActive(3), onAccuracyChanged(1), onSensorChanged(183), toggleOpticalLink(55), transmitData(33).
- classes5.dex `QuantumIotBridge`: assemblePacket(59), executeVpnRelay(29), handleAiRequest(48), handleAiResponse(69), handleIncomingTraffic(24), handleUserSpaceTcpFlow(177), handleVpnResponse(139), monitorAndPublish(18), processVpnRelayRequest(141), sendVpnResponse(90), startNodeWatchdog(18), subscribeToAll(54), isConnected(14), publishQuantumSignal(11), publishSignal(60), tunnelAiRequest(48), tunnelVpnPacket(115).
- classes5.dex `RealityPulse`: fără metode non-boilerplate selectate.
- classes5.dex `ShadowMeshService`: applyRomanianShuffler(74), applySecurityPadding(53), assembleFile(25), calculateSaltForWindow(57), decryptFinal(417), encrypt$write(49), ensureMasterKeyExists(89), generateDynamicToken(195), handleFileChunk(138), handleIdentityPulse(72), handlePQ(18), initializeQuantumAI(80), loadIdentity(123), monitorRealityCoherence(18), monitorSatelliteConstellation(18), observeSecretChanges(18), observeSovereignTriggers(18), removeSecurityPadding(48), sendSovereignMessage$default(30), sendViaSatellite$default(9), startGhostSignalEmission(30), startQuantumKeyRotation(18), syncPQKeys(94), unwrapSteganography(22), wrapInSteganography(46), activateShadowMesh(93), broadcastMyIdentity(18), deactivateShadowMesh(50), decryptAndHandle(16), encrypt(336), playLastVoice(1), processQuantumAI(16), secureAiPrompt(158), sendQuantumAICommand(28), sendSovereignFile(40), sendSovereignMessage(36), sendSovereignVoice(34), sendViaSatellite(34), syncWithAtomicClock(67).
- classes5.dex `SovereignChatService`: createNotification(78), createNotificationChannel(28), onBind(2), onCreate(7), onDestroy(21), onStartCommand(28).
- classes5.dex `SovereignLensService`: fără metode non-boilerplate selectate.
- classes5.dex `SovereignP2PEngine`: broadcastLocalIdentity(63), fetchPublicIp(130), gossipMessage(54), handleIncomingConnection(18), publishGlobalIdentity(52), startGlobalDiscovery(30), startLocalDiscovery(18), startMaintenanceLoop(18), startServer(18), broadcastMessage(75), startEngine(36), stopEngine(27).
- classes5.dex `SovereignVoiceEngine`: playAudio$lambda$3$lambda$2(12), playAudio(103), startRecording(73), stopRecording(36).
- classes5.dex `SovereignVpnService`: createNotification(59), createNotificationChannel(30), runRealVpnLoop(28), startSovereignForeground(22), startVpn(41), stopVpn(25), writeResponseToTunnel(24), onCreate(10), onDestroy(7), onStartCommand(26).
- classes5.dex `StarlinkMeshService`: isMeshActive(3), sendViaSatellite(48), updateMeshStatus(36).
- classes5.dex `StarlinkService`: connectToStarlink(48).
### V — VERS.apk
- classes5.dex `BlockchainNotaryService`: loadRegistryFromStorage(70), updateActivePeers(94), notarizeDiscovery(52), registerNodeIdentity(92).
- classes5.dex `HeliosSyncService`: attachGalacticListener(13), processIncomingGalacticPacket(18), initiateHeliosLink(59), injectSignalIntoFlux(23), isEnvironmentActive(3), onAccuracyChanged(1), onSensorChanged(48).
- classes5.dex `LiFiService`: activateProactiveReception(26), handleIncomingChar(58), isLinkActive(3), onAccuracyChanged(1), onSensorChanged(112), toggleOpticalLink(55), transmitData(33).
- classes5.dex `QuantumIotBridge`: flushPackets(137), startVpnProcessingWorker(24), isConnected(14), publishSignal(64), tunnelVpnPacket(11).
- classes5.dex `RealityPulse`: fără metode non-boilerplate selectate.
- classes5.dex `ShadowMeshService`: calculateSalt(67), decryptFinal(426), encrypt(321), encrypt$default(10), encrypt$write(49), finalizeFile(30), handleFileChunk(263), handleIdentityPulse(48), handlePQ(24), handlePQ$default(14), loadIdentity(122), observeSecretChanges(18), sendSovereignFile$default(9), sendSovereignMessage$default(15), sendSovereignVoice$default(9), syncKeys(166), activateShadowMesh(20), broadcastMyIdentity(18), deactivateShadowMesh(91), decryptAndHandle(38), decryptVpnResponse(7), encryptVpnPacket(16), playLastVoice(17), sendSovereignFile(46), sendSovereignMessage(36), sendSovereignVoice(34).
- classes5.dex `SovereignChatService`: createNotification(77), createNotificationChannel(27), onBind(2), onCreate(7), onDestroy(21), onStartCommand(30).
- classes5.dex `SovereignLensService`: fără metode non-boilerplate selectate.
- classes5.dex `SovereignP2PEngine`: broadcastLocalIdentity(63), fetchPublicIp(130), gossipMessage(54), handleIncomingConnection(18), publishGlobalIdentity(52), startGlobalDiscovery(30), startLocalDiscovery(18), startMaintenanceLoop(18), startServer(18), broadcastMessage(62), startEngine(36), stopEngine(27).
- classes5.dex `SovereignVoiceEngine`: playAudio$lambda$3$lambda$2(12), playAudio(103), startRecording(73), stopRecording(36).
- classes5.dex `SovereignVpnService`: createNotification(53), createNotificationChannel(30), runRealVpnLoop(28), startSovereignForeground(22), startVpn(41), stopVpn(35), writeResponseToTunnel(34), onCreate(10), onDestroy(7), onStartCommand(26).
- classes5.dex `StarlinkMeshService`: updateMeshStatus(1).
### S2 — Sov2re.apk
- classes2.dex `BlockchainNotaryService`: generateTxHash(89), notarizeDiscovery(26).
- classes2.dex `BluetoothMeshService`: sendMessage(105).
- classes2.dex `ExternalBridgeService`: launchSignalPhantom(41), launchTelegramPhantom(41), launchWhatsAppPhantom(84), initiatePhantomCall(26).
- classes2.dex `HeliosSyncService`: attachGalacticListener(17), processIncomingGalacticPacket(15), initiateHeliosLink(56), injectSignalIntoFlux(26), isEnvironmentActive(3), onAccuracyChanged(1), onSensorChanged(81).
- classes2.dex `LiFiService`: sendBits(99), startReceiving(27), stopAllOperations(25), isLinkActive(3), onAccuracyChanged(1), onSensorChanged(64), toggleOpticalLink(41), transmitData(47).
- classes2.dex `LoRaService`: executeRfTransmission(15), sendMessage(21).
- classes2.dex `NasaSignalUtility`: byteToHamming(28), calculateCrc32(18), decodeHamming74(82), encodeHamming74(42).
- classes2.dex `QrCodeService`: deobfuscatePayload(69), generateQrCode$default(11), obfuscatePayload(70), createGroupInvitation(76), generateQrCode(100), parseGroupInvitation(86).
- classes2.dex `QuantumGrpcService`: attemptBridgeDocking(15), isReady(3), sendMessage(43).
- classes2.dex `QuantumIotBridge`: monitorSignalDynamic(15), observeSecretForMqtt(15), publishSignal$default(10), deliverVpnPacket(13), isConnected(14), publishSignal(83), tunnelVpnPacket(21).
- classes2.dex `ShadowMeshService`: applyRomanianShuffler(121), applySecurityPadding(51), calculateSaltForWindow(43), decryptAndHandle$readBytes(29), encrypt$write(47), handleIncomingVoice(22), initializePQSingularity(48), startIdentityPulse(15), startStaggeredBoot(15), wrapInSteganography(34), acceptCall(21), activateShadowMesh(33), deactivateShadowMesh(13), decryptAndHandle(475), encrypt(224), encryptBinaryStream(92), encryptForVpn(34), handleBinaryStream(137), initiateSovereignCall(21), playLastVoice(18), rejectCall(21), sendSovereignFile(38), sendSovereignMessage(34), sendSovereignVoice(32), syncWithAtomicClock(26).
- classes2.dex `SmartTransportRouter`: decideTransport(54), send$default(15), send(38).
- classes2.dex `SovereignAudioService`: playAudio$lambda$3$lambda$2(25), playAudio(54), secureDelete(21), startRecording(113), stopPlayback(11), stopRecording(28).
- classes2.dex `SovereignChatService`: createNotification(63), createNotificationChannel(34), executeEmergencyWipe(28), startEmergencyMonitor(27), onBind(2), onCreate(7), onDestroy(20), onStartCommand(68).
- classes2.dex `SovereignGhostService`: onBind(2), onStartCommand(2), onTaskRemoved(16).
- classes2.dex `SovereignInputShield`: isRooted(50), applyWindowProtection(27), auditIntegrity(182), autoPurgeClipboard(15), checkPersistenceStatus(26).
- classes2.dex `SovereignP2PEngine`: discoverServices(13), registerService(31), startTcpServer(15), startUdpBroadcastDiscovery(15), startUdpStreamListener(15), broadcastMessage(50), sendStreamPacket(21), startEngine(74), stopEngine(29).
- classes2.dex `SovereignSatelliteUplink`: executeRobustBurst(602), onAccuracyChanged(1), onSensorChanged(44), startOrbitalTargeting(21).
- classes2.dex `SovereignSecurityGuard`: shredFile(42), executeGhostProtocol(108), verifyKeyAccess(63).
- classes2.dex `SovereignStarlinkDirect`: detectStarlinkTopology(49), monitorOrbitalWindow(15), isOrbitalLinkActive(3), transmitOrbitalBurst(21).
- classes2.dex `SovereignVideoService`: encodeVideoFrame(144), startSovereignCall$lambda$2(122), startSovereignCall$lambda$2$lambda$1(21), onRemoteAudioPacket(32), onRemoteVideoPacket(96), startSovereignCall(79), startSovereignVoiceCall(23), stopCall(65), triggerIncomingCall(15).
- classes2.dex `SovereignVoiceEngine`: playVoiceFile$lambda$3$lambda$2(17), isShadowLinkActive(3), playVoiceFile(53), secureWipe(25), startRecording(80), startShadowVoiceLink(20), stopRecording(31), stopShadowVoiceLink(8).
- classes2.dex `SovereignVpnService`: createNotification(51), createNotificationChannel(24), runRealVpnLoop(22), startSovereignForeground(20), startVpn(36), stopVpn(23), writeResponseToTunnel(18), onCreate(10), onDestroy(7), onStartCommand(26).
- classes2.dex `StarlinkMeshService`: startSatelliteSyncProcess(15), updateMeshStatus(27).
- classes2.dex `StarlinkService`: connectToStarlink(56), isUsingStarlink(3).
- classes2.dex `TextToSpeechService`: speak$default(9), onInit(116), shutdown(32), speak(43).
- classes2.dex `TorManager`: checkLocalGateway(34), startHealthMonitor(15), isProxyRunning(3).
- classes2.dex `TorService`: sendMessage(50).
- classes2.dex `TransportType`: $values(21), valueOf(9), values(9).
- classes2.dex `WebSocketService`: resendPendingMessages(29), scheduleReconnect(52), connect(21), disconnect(19), onClosing(14), onFailure(29), onOpen(35), sendMessage(36).
- classes2.dex `XKineticService`: processMotionToSeed(197), stopRecording(89), onAccuracyChanged(1), onSensorChanged(53), startKineticHandshake(76).
- classes2.dex `XSonicService`: sendAcousticBits(66), sendChirp(58), startAcousticListener(21), stopListening(24), transmitAcoustic(21).
### S — sovergein.apk
- classes5.dex `BlockchainNotaryService`: notarizeDiscovery(52), notarizeEvent(33).
- classes5.dex `GeminiService`: attemptAlternativeAi(280), buildConsciousnessContext(123), callLocalGemma(40), createModel(17), executeGenericAiCall(249), generateContent$default(16), handleAiError(214), callAnthropic(19), callDeepSeek(17), callGrok(17), callNvidia(17), callOpenAI(17), generateContent(24).
- classes5.dex `HeliosSyncService`: attachGalacticListener(13), processIncomingGalacticPacket(18), initiateHeliosLink(47), injectSignalIntoFlux(23), onAccuracyChanged(1), onSensorChanged(48).
- classes5.dex `LiFiService`: activateProactiveReception(21), handleIncomingChar(58), isLinkActive(3), onAccuracyChanged(1), onSensorChanged(161), toggleOpticalLink(50), transmitData(33).
- classes5.dex `LocalNeuralEngine`: analyzeImageLocal(13), generateResponse(13).
- classes5.dex `MentorCouncilService`: fără metode non-boilerplate selectate.
- classes5.dex `ModelProvider`: fără metode non-boilerplate selectate.
- classes5.dex `QuantumIotBridge`: assemblePacket(59), handleAiRequest(194), handleAiResponse(69), handleIncomingTraffic(24), handleUserSpaceTcpFlow(236), handleVpnResponse(139), monitorAndPublish(18), processVpnRelayRequest(114), startNodeWatchdog(18), subscribeToAll(49), publishSignal(60), tunnelAiRequest(48), tunnelVpnPacket(115).
- classes5.dex `RealityPulse`: fără metode non-boilerplate selectate.
- classes5.dex `ShadowMeshService`: assembleFile(25), broadcastSovereignData$default(11), broadcastSovereignFile$default(11), calculateSaltForWindow(57), ensureMasterKeyExists(77), generateDynamicToken(195), handleFileChunk(130), observeSovereignTriggers(18), startGhostSignalEmission(30), startQuantumKeyRotation(18), activateShadowMesh(61), broadcastSovereignData(148), broadcastSovereignFile(304), deactivateShadowMesh(48), decryptAndHandle(35), secureAiPrompt(123), sendSovereignMessage(35), syncWithAtomicClock(63).
- classes5.dex `SovereignChatService`: createNotification(77), createNotificationChannel(27), onBind(2), onCreate(7), onDestroy(16), onStartCommand(25).
- classes5.dex `SovereignKeyVault`: isKeyFormatValid(21), reportKeyFailure(60).
- classes5.dex `SovereignLensService`: fără metode non-boilerplate selectate.
- classes5.dex `SovereignVpnService`: createNotification(59), createNotificationChannel(32), runRealVpnLoop(28), startSovereignForeground(22), startVpn(41), stopVpn(23), writeResponseToTunnel(24), onCreate(10), onDestroy(7), onStartCommand(26).
- classes5.dex `StarlinkMeshService`: updateMeshStatus(1).
- classes5.dex `TextToSpeechService`: _init_$lambda$0(28), speak(22).
### KA — app-debug.zip
- classes10.dex `AppLockManager`: authenticate(87), isBiometricAvailable(23), verifyPin(19).
- classes10.dex `HardwareSecurityManager`: createPrefs(23), decodeHex(109), encodeHex(23), encodeHex$lambda$2(29), isDecoyActive(16).
- classes10.dex `PanicManager`: triggerPanicWipe(26), dispose(11), initialize(53), onAccuracyChanged(1), onSensorChanged(95).
- classes10.dex `PanicMode`: $values(11), valueOf(9), values(9).
- classes10.dex `PanicModeManager`: executePanic$default(11), fullWipe(94), switchToDecoy(94), checkDuressPin(19), dispose(8), executePanic(70), startListening(25), stopListening(13).
- classes10.dex `PanicWipeStorage`: activateDecoyDatabase(0), clearPreferences(0), deleteAllFiles(0), destroyDatabaseKey(0), storeDuressPinHash(0), wipeMemory(0).
- classes10.dex `ScreenshotProtection`: disable(15), enable(17).
- classes4.dex `AcousticTransport`: bitsToBytes(48), bytesToInt4(30), embedData(289), extractData(196), fftInPlace(244), generateCoverTone(39), intToBytes4(26), isPermissionGranted(14), startReceiving(42), dispose(22), initialize(27), isAvailable(18), send(19).
- classes4.dex `BleMeshTransport`: performWrite(61), sendToDevice(110), startAdvertising(98), startGattServer(53), startScanning(60), dispose(72), initialize(126), isAvailable(83), send(19).
- classes4.dex `ChannelStatus`: fără metode non-boilerplate selectate.
- classes4.dex `PhantomRelayTransport`: startPolling(67), startPolling$lambda$0(27), dispose(12), initialize(32), isAvailable(6), send(19).
- classes4.dex `SatelliteSmsReceiver`: handleSovereignFragment(225), onReceive(76).
- classes4.dex `SovereignPacket`: isBeacon(3), serialize(106).
- classes4.dex `StarlinkDTCDetector`: checkHeuristics(43), isSatelliteLinkActive(109).
- classes4.dex `StarlinkDTCTransport`: pollRelay(282), sendViaSms(298), startPolling(58), startPolling$lambda$3(29), trySendData(171), trySendData$lambda$0(29), dispose(15), initialize(23), isAvailable(11), send(19).
- classes4.dex `TransportAdapter`: dispose(0), initialize(0), isAvailable(0), send(0).
- classes4.dex `TransportChannel`: $values(17), valueOf(9), values(9).
- classes4.dex `TransportMatrix`: handleIncomingPacket(224), handleIncomingPacket$lambda$1(27), send$default(10), startBeaconJob(18), startCollecting(18), startStatusMonitor(18), disableChannel(34), dispose(44), enableChannel(218), initialize(366), send(372).
- classes4.dex `WifiDirectTransport`: connectToPeer(46), discoverServices(42), discoverServices$lambda$1(45), discoverServices$lambda$2(1), handleDisconnect(10), handleIncomingClient(24), onConnectionInfoAvailable(57), startServer(24), dispose(55), initialize(57), isAvailable(12), send(19).
- classes5.dex `DatabaseManager`: handleDatabaseError(115), switchDatabase(54).
- classes5.dex `SovereignStorage`: cursorToStoredMessage(168), loadGroupMembers(79), recursiveShred(36), secureShred(74), updateMessageStatus$default(10), activateDecoyDatabase(9), clearPreferences(42), deleteAllFiles(44), destroyDatabaseKey(42), finalizeTempFile(19), loadEncryptedFile(19), loadGroup(19), loadGroups(19), loadMessages(19), loadSession(19), purgeExpiredMessages(19), saveEncryptedFile(19), saveGroup(28), saveMessage(19), saveSession(19), storeDuressPinHash(25), updateMessageStatus(24), wipeMemory(13).
- classes6.dex `Base58`: encode(86).
- classes6.dex `Blake3Utils`: hash(23), kdf(43).
- classes6.dex `EncryptedEnvelope`: serialize(190).
- classes6.dex `LibOQS`: dilithiumDerivePk(0), dilithiumKeypair(0), dilithiumKeypairFromSeed(0), dilithiumSign(0), dilithiumVerify(0), isLoaded(3), kyberDecaps(0), kyberDerivePk(0), kyberEncaps(0), kyberKeypair(0), kyberKeypairFromSeed(0).
- classes6.dex `MnemonicUtils`: bytesToMnemonic(179), generateEntropy(15), mnemonicToBytes(51).
- classes6.dex `PQDoubleRatchet`: aesGCMDecryptWithAAD(42), aesGCMEncryptWithAAD(42), buildHeader(45), parseHeader(18), performRatchetStep(125), skipMessageKeys(74), toHex(23), toHex$lambda$2(29), decrypt(75), encrypt(136), toJson(245).
- classes6.dex `PQKeyPair`: fără metode non-boilerplate selectate.
- classes6.dex `PQPreKeyBundle`: fără metode non-boilerplate selectate.
- classes6.dex `PQX3DH`: deriveMasterSecret(28), kdfRK(33), kyberDecaps(10), kyberEncaps(19), initiateSession(172), respondSession(55).
- classes6.dex `PQX3DHHandshake`: serialize(40).
- classes6.dex `PQX3DHResult`: fără metode non-boilerplate selectate.
- classes6.dex `QIDCard`: serialize(106), toFullBase64(16), toQRChunks(156).
- classes6.dex `RONAQCI`: polyAdd(20), polyMul(50), sampleError(10), decapsulate(58), encapsulate(130), generateKeyPair(67).
- classes6.dex `RatchetMessage`: fără metode non-boilerplate selectate.
- classes6.dex `SovereignCryptoEngine`: aesGCMDecrypt(38), aesGCMEncrypt(38), encryptMessage$default(10), decryptMessage(48), dilithiumSign(31), dilithiumVerify(27), encryptMessage(130), generateKeyPair(11), generateKeyPairFromSeed(130), restoreKeyPair(100), secureRandom(14).
- classes6.dex `IdentityManager`: addContact$default(11), loadContacts(28), parseQRContact$decodeData(122), updateFlows(163), acceptContact(28), addContact(28), createIdentity(19), declineContact(28), loadIdentity(19), parseQRContact(130), restoreIdentity(19), verifyContactCard(38).
- classes6.dex `QIdentity`: exportBackupSeed(16), toContactCard(62).
- classes6.dex `SecureIdentityStorage`: deleteContact(19), loadAllContactsWithTrust(19), loadIdentity(19), saveContact(19), storeIdentity(19).
- classes6.dex `TrustLevel`: $values(17), valueOf(9), values(9).
- classes7.dex `IncomingMessage`: fără metode non-boilerplate selectate.
- classes7.dex `MessageService`: deriveConvId(48), deserializeContentExtended(57), deserializeRatchetPayload(41), generateMsgId(24), handleIncomingPacket(28), handleReassembly(390), hexToBytes(74), jsonToMap(111), processEnvelope(814), resendMessage(139), sendContactResponse(61), sendDeliveryReceipt(36), sendFragmented(334), sendMessage$default(10), serializeContent(62), startCleanupJob(18), startReliabilityJob(18), createGroup(28), initialize(24), sendContactRequest(28), sendFile(24), sendGroupMessage(28), sendMessage(19).
- classes7.dex `MessageType`: $values(37), valueOf(9), values(9).
- classes7.dex `OutgoingMessage`: fără metode non-boilerplate selectate.
- classes7.dex `SovereignGroup`: fără metode non-boilerplate selectate.
- classes7.dex `StoredMessage`: fără metode non-boilerplate selectate.
- classes9.dex `CallService`: createAnswer(52), createOffer(52), createPeerConnection(24), createVideoCapturer(71), handleSignalingMessage(35), sendSignaling(94), answerCall(200), endCall(60), initialize(86), startCall(304).
- classes9.dex `CallSession`: isOutgoing(3).
- classes9.dex `CallState`: $values(21), valueOf(9), values(9).
- classes9.dex `CallType`: $values(9), valueOf(9), values(9).

Numerele între paranteze sunt unități DEX de cod (16 biți), nu număr de instrucțiuni sau măsură a calității. Metodele native/abstracte pot avea zero. Pentru semantica completă rămâne necesară decompilarea și urmărirea fluxului.
