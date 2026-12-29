# VORTEX GOLD ULTIMATE — U01: conservare, inventar și selecție inițială

Data: 2026-12-29. Ramură: ultimate-integration. Bază: 3652083b0cb9a37a82458776a2d235b732f127bf (CE 1.0.5, 59a03139938d0b332ab094aa5cb98abb9e6fb695 + două commituri exclusiv documentare).

Toate cele 11 fișiere au fost recuperate în spațiul privat; total 314.398.723 bytes. SHA-256 calculat local și test CRC ZIP trecut pentru toate cele 11 containere. Originalele nu au fost modificate; doar copii de lucru au fost citite. Nu au fost încărcate APK-urile, arhivele, cheile sau conținutul sursă privat în repo.

| Fișier | Bytes | SHA-256 | Intrări ZIP |
|---|---:|---|---:|
| Sov2re.apk | 26937444 | `b60aa18a82e6b6ecbb3ebfad798cf806e3dbc6e06efcd113985f7e77012c21f3` | 842 |
| app-debug.zip | 34796001 | `e094fa530992c7931f8d908310e5b5b69108e57b76e9d2f6b08bacc3308d617f` | 1 |
| OFICIALCHAT.apk | 17913077 | `531c930ed1936d9343900996072c4e34ac699bfbcf0bfba8935fa11a544d363d` | 989 |
| VERS.apk | 25050570 | `bed340a8895b6bf83ad87837a339e60618a03924aa24a410fbd389f92453e222` | 1012 |
| SovereignMesh_v1.0.zip | 79324 | `5a91ad3abfc3ec4742fb003cd64df519ee9e97792d3012a3d2bcde031b094de5` | 47 |
| asovergei2.zip | 131985067 | `d71d900d88795647b539af48ab0d803d71d56b3c80693236dc628051f9283764` | 2973 |
| src.zip | 81963 | `f25f86d9e0f18a176f5065d87ac7a14b24826c121730e5e1884cd22530e6de7f` | 66 |
| sovergein.apk | 21235515 | `c156eb34ad8f3b5b7d6ce15ad9b6e86e3ccd2bcd99c7c7e5df8cdd66f096009e` | 1003 |
| SovereignMesh_v1.0(1).zip | 31187516 | `caab288be0fb168401c422f7f00ae3bb657d378c1220275e905a19c7d4197560` | 421 |
| src(1).zip | 65305 | `f478d093bdaca350e005cee82668750870720af244c7abfef722460c41066935` | 64 |
| chaat.apk | 25066941 | `5298e90929e97d62556952377aaa1c9c6df94a28d8b347377fc5142377ddfc02` | 1012 |

## APK-uri: manifest binar, DEX și biblioteci native

| APK | Package / versionName | min/target | ABI native | Clase proprii top-level / metode definite | Permisiuni declarate |
|---|---|---|---|---|---:|
| Sov2re.apk | com.sovergeinchat2 / 1.0-SOVEREIGN | 26/34 | arm64-v8a, armeabi-v7a, x86, x86_64 | 116/1049 | 19 |
| app-debug.zip | net.sovereignmesh / 1.0.0-alpha | 29/34 | arm64-v8a, x86_64 | 64/1122 | 24 |
| OFICIALCHAT.apk | com.SovergeinChat / 1.0.0-VORTEX-GOLD | 26/35 | arm64-v8a, armeabi-v7a, x86, x86_64 | 114/1420 | 20 |
| VERS.apk | com.chemscanner.omniscient / 1.0-SOVERGEIN | 26/34 | none | 107/1170 | 10 |
| sovergein.apk | com.chemscanner.omniscient / 1.0-SOVEREIGN | 26/34 | none | 107/1207 | 9 |
| chaat.apk | com.chemscanner.omniscient / 1.0-SOVERGEIN | 26/34 | none | 111/1258 | 11 |

- `asovergei2.zip` conține chaat.apk identic byte-cu-byte cu atașamentul separat (SHA din tabel); mai conține APK androidTest de 6.391 bytes, nu o ediție de produs.
- `app-debug.zip` conține app-debug.apk de 108.980.314 bytes, SHA-256 `fcb9c08f940d882ffaba61f6d8d02449360ad4a5203060b9f92cc0f3de648eb2`. Native: libsovereign_oqs_jni.so, libjingle_peerconnection_so.so, libsqlcipher.so, libc++_shared.so, AndroidX și Camera. Nu s-au încărcat bibliotecile pe un dispozitiv.
- `OFICIALCHAT.apk` are Conscrypt și AndroidX native, nu liboqs JNI. `Sov2re.apk` are SQLCipher și Camera JNI; VERS, chaat și sovergein nu au fișiere lib/*.so. DEX-ul nu este cod sursă original, iar dimensiunea metodei nu dovedește funcționalitatea.
- 34 căi src/main comune între GOLD și asovergei2; 17 identice byte-cu-byte, 17 diferite. GOLD adaugă TorManager și ExternalBridgeService; versiunea asovergei2 are SovereignLensService (stub) și Gradle recuperabil.
- cele două Phantom Relay Rust sunt identice SHA-256 `ff43e23d05e7a574353a97af118303e938fd6ee733842240a297d04c1e0bce29`. F2 diferă de F și conține un proiect Flutter, nu o bază Kotlin superioară.

Matricea nominală pentru 35 funcții, toate cele 11 fișiere, plus metode DEX și dimensiuni: [ULTIMATE_MATRIX.md](ULTIMATE_MATRIX.md). Aceasta este inventar, nu audit semantic complet.

## Decizii de selecție și constatări concrete

| Domeniu | Sursă de recuperat | Defect/dovadă / criteriu de acceptare |
|---|---|---|
| P2P | GOLD src(1), CE v5.4 | SovereignP2PEngine.kt:85-147 UDP/TCP, 168-218 trimitere/discovery. asovergei2:115-157 Firebase + public IP, dependență externă; nu înlocui P2P local. Conservă CE și testează interoperabilitatea între telefoane. |
| Orchestrare | Sov2re SmartTransportRouter + src.zip TransportMatrix | Router DEX are decideTransport(54 unități), send(38). Nu e încă decompilat; compatibilitatea pachetelor și alegerea/fallback trebuie revizuite. |
| Bluetooth / WiFi Direct | src.zip BleMeshTransport.kt și WifiDirectTransport.kt | API GATT advertising/discovery/write și WiFi P2P service discovery/socket au implementări sursă; test permisiuni, MTU, adresare, coadă, ACK, două dispozitive, fără cloud. Sov2re BluetoothMeshService este candidat comparativ. |
| Optic | GOLD și asovergei2 LiFiService.kt + CE QR | GOLD: 80-108 TX 60 ms/bit; 114-138 RX adaugă bit doar la variație lux, nu la interval fix; secvențe consecutive pierdute; 2000 caractere limită. La 60 ms/bit chiar 1000 bytes = 480 s fără overhead. Reface separat protocolul optic burst cu sincronizare, timeout, anulare, integritate, confirmare, hardware; păstrează QR pentru mesaje mari. |
| Acustic | src.zip AcousticSteganography.kt + Sov2re XSonicService | FFT implementată, dar 102-133 maparea binurilor prin deplasare variabilă poate coliziona și suprascrie biți; trebuie permutare unică, sincronizare și control capacitate. Nu valida pe baza FFT singur. |
| Chei PQ | CE ML-KEM și semnare + src.zip PQCryptoCore.kt / cpp/oqs-jni.cpp | JNI real în APK, dar sursa cpp:94-123 metodele FromSeed folosesc keypair aleatoriu, nu seed. Kotlin 130-150 nu verifică coduri native. Nu promova recuperarea deterministă. Audit semnături/identitate/format înainte de integrare. |
| Ratchet | src.zip PQDoubleRatchet.kt și MessageService.kt, F/F2 | Fluxul ratchet este explicit în sursă (MessageService 77-82, 255-260, 318-334); necesită verificare transcript, chei unice, ordine, replays, concurență, persistență, teste negative. Nu afirma forward secrecy. |
| Backup seed | src.zip MnemonicUtils.kt:29-63 | Demo cu modulo în wordlist și SHA-256 al frazei la import, nu operație inversă; nu este recuperare fiabilă ori BIP39 conform. |
| RONAQCI | src.zip RONAQCI.kt | Experimental, fără audit formal; nu folosi pentru securitatea comercială. |
| Identitate / stocare / panic | src.zip IdentityManager, HardwareSecurityManager, DatabaseManager, SovereignStorage, PanicManager | APK conține SQLCipher/identitate/QR/NFC; trebuie migrat formatul, gestiunea cheilor și verificat fluxul. Nicio promisiune de wipe fizic. |
| Voice/file | GOLD SovereignVoiceEngine.kt:51-186, ShadowMeshService.kt; CE | Păstrează streaming/fișiere cu corecțiile CE; Android lifecycle și teste 2 telefoane. |
| Video / audio bidirecțional | src.zip CallService.kt / WebRTC, Sov2re SovereignVideoService | JNI WebRTC efectiv în APK net.sovereignmesh; Sov2re are encodeVideoFrame și setupVideoDecoder. Alege după decompilare/benchmark, ICE/TURN reale și autentificare signaling. Nu afirma PQ-SRTP. |
| Satelit | CE API Android + src.zip StarlinkDTCTransport.kt | GOLD StarlinkMeshService:52-64 generează coordonate Random pentru X-VORTEX-1/2, deci nu telemetrie orbitală reală. 89-136 încearcă socket legat de rețea. src.zip are API detectare/SMS/relay 26-125, necesită operator, permisiuni, consimțământ; fără emisie orbitală demonstrată. |
| LoRa/XKinetic | Sov2re LoRaService, XKineticService | DEX metode prezente, nu radio LoRa dovedit. Hardware și API real necesare; mișcarea nu înlocuiește RNG/chei sigure. |
| Tor/VPN | CE SOCKS5 + IKEv2; GOLD TorManager și SovereignVpnService; F VPN | Păstrează rutele explicite. VPN/TUN trebuie auditat separat pentru scurgeri, routing și server. Integrarea Tor efectivă presupune proxy și serviciu onion. |
| Phantom Relay | F/F2 phantom_relay.rs | Structuri mailbox și rate limiter există; main:301-321 doar afișează listening/ready, setup Axum comentat. Anti-replay read/insert separat: cursă posibilă. Reface endpointuri, autentificare, limite și concurență, teste HTTP înainte de distribuire. |
| Notariat/IoT/Helios | src(1), asovergei2 | asovergei2 BlockchainNotaryService:77-95 adaugă atestări fără verificare semnătură vizibilă; nu declara blockchain validat. MQTT/Firebase: audit broker, ACL, TLS, secrete, consimțământ; procesele cloud nu sunt offline. |
| Lens/AI | asovergei2 SovereignLensService.kt:11; sovergein DEX | Lens stub explicit; GeminiService/LocalNeuralEngine/MentorCouncilService apar în DEX, dar lipsa modelului local verificat și a sursei AI impune decompilare și test. Nu include date private/chei/API plătite. |
| Bridge/TTS/gRPC/WebSocket | GOLD ExternalBridgeService, Sov2re / sovergein DEX | Inventar înainte de selecție; interoperabilitate, autorizare, protecția metadatelor. |

## Licențe și reproducibilitate

- Nu a fost identificat un fișier LICENSE/NOTICE de proiect în cele cinci arhive de sursă prin scanarea nominală. Aceasta nu stabilește dreptul de redistribuire. asovergei2 are Gradle și dependențe Paho, Firebase, BC, Room și Compose; src.zip are native JNI C++/CMake; F/F2 au pubspec/Cargo. APK-urile nu reprezintă SBOM sau dovadă de licență. Înainte de release: inventar al dependențelor rezolvate, licențe și NOTICE pentru fiecare, versiune liboqs/WebRTC/SQLCipher și proveniență build; confirmă drepturile codului terț. Nicio cheie, configurație Firebase sau arhivă privată publicată.

## Testele executate efectiv

- 11/11 containere ZIP: CRC fără eroare, hash SHA-256 calculat; 6 APK-uri produs: manifest binar și tabele DEX citite. Nu s-a verificat criptografic semnătura APK-urilor originale în acest mediu; nu au fost instalate.
- CE CI 52483976874: job build 162365253948 success, inclusiv JVM, assembleDebug, apksigner/checksum, test/lint și artefacte. APK artifact 18128578793 (arhivă SHA-256 8d4f53197972a5945e5428911729c205eac1929a0cc2c163c2964e53590cce1c), diagnostics 18129431060. Digestul arhivei nu este digestul APK-ului interior.
- 15 fișiere CE extrase direct din commitul 3652083b, toate blob SHA Git recalculate identic. JVM rulat cu JDK local: 38 security + 2 TCP/UDP loopback + 13 chunk + 208 optic + 13 receipt + 20 SOCKS = **294 verificări PASS**; o avertizare javac module path. Nu sunt teste fizice.
- Android SDK/Gradle/JADX/androguard/Cargo indisponibile local. Nu s-a făcut decompilare completă DEX, build nou Android local, instrumental sau audit criptografic. Matricea este un inventar reproductibil, selecția semantică rămâne parțială.

## Următorul lot de implementare (U02)

1. Recuperează și urmărește codul routerului Sov2re, apoi integrează contract de transport explicit fără a altera CE P2P/QR/Tor/satelit. Alege BLE și WiFi Direct din Kotlin ca primele rute noi după verificarea compatibilității și limitelor.
2. Repară optic/alinierea acustică la nivel de cadre, păstrează separat QR; implementează autentificarea rutelor în protocolul comun.
3. Rezolvă cheile/identitatea/ratchet, inclusiv backup determinist și teste; securitatea de producție trebuie validată independent.
4. Integrează WebRTC, storage, notary și relay în loturi cu teste reale; modulele hardware rămân capabilități detectate, nu simulări.
5. Build și teste fizice; documentează fiecare funcție și nicio regresie a CE. Nu modifica main.
