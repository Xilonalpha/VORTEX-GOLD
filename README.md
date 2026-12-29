# VORTEX GOLD — Commercial Edition / Alpha 1.0.2
29 decembrie 2026 — XilonDev

**Prototip de cercetare și testare, nu produs de securitate validat. Nu instala pe date sensibile.**
Bază: OFICIALCHAT.apk (1.0.0-VORTEX-GOLD) + sursele src(1).zip.
Toolkit Android Kotlin + Java, VORTEX P2P ENGINE v5.4 conservat la nivel de descoperire TCP/UDP și integrare locală.
Nu înlocuiește APK-ul original: noul applicationId este com.sovergeinchat.vortexce (debug: .debug). Semnarea originală nu este disponibilă.
Protocolul CE v2 NU este compatibil cu pachetele vechi; pentru test sunt necesare două instalări ale noii versiuni și aceeași cheie de grup.

## Compilare (pe PC / CI autorizat)
Instalează JDK 17 complet, Android SDK 35 + Build Tools 35.0.0 și setează ANDROID_HOME sau local.properties cu sdk.dir. Necesită acces Google Maven, Maven Central, Gradle Plugin Portal. Fără chei ori Firebase configurate.
```bash
./gradlew --version
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```
Gradlew este un bootstrap local care descarcă și verifică SHA-256 pentru Gradle 8.10.2; NU este wrapper JAR upstream. Alternativ folosește direct Gradle 8.10.2 oficial și regenerează wrapperul cu `gradle wrapper --gradle-version 8.10.2 --distribution-type bin`. Nu publica automat. Buildul debug permite testarea fără licență; release cere licență semnată.

## Teste independente (JDK)
```bash
./tools/test-jvm.sh
./tools/test-pq.sh /cale/verificata/bcprov-jdk18on-1.80.jar
```
Al doilea script compilează chiar clasa PqEnvelope folosită de ShadowMeshService. Rezultatele incluse sunt JVM, nu Android instrumentat.
După obținerea APK: instalează pe două telefoane, dezactivează datele mobile și internetul, păstrează hotspot/Wi-Fi local. Generează cheia pe primul, copiaz-o privat pe al doilea, verifică mesaje în ambele sensuri, fișiere/audio, grupuri și repornire. Repetă cu cheie diferită (niciun mesaj acceptat). Testează rețele cu izolarea clienților (comunicarea poate fi blocată). Nu testa date reale de client. Testează pe API 26, 34, 35 și 36 unde dispozitivele permit.

## Licențe comerciale offline
Nu mai există codurile master comune; release este blocat fără cheia publică a emitentului. Nu trimite cheia privată în acest proiect.
```bash
python tools/license-tool.py create /cale/privata/vortex-issuer.pem
python tools/license-tool.py public /cale/privata/vortex-issuer.pem
python tools/license-tool.py issue /cale/privata/vortex-issuer.pem --customer customer01 --days 365
./gradlew -PvortexLicensePublicKey=CHEIE_PUBLICA_BASE64 :app:assembleRelease
```
Release necesită semnare Android separată, key management și verificări. Tokenurile sunt offline, pe produs și expirare, nu sunt device-bound, nu oferă revocare online sau protecție împotriva modificării APK și a ceasului local. Nu sunt un serviciu de plată.

## Stare
- Vortex local: logică păstrată, parser limitat, descoperire și framing; loopback JVM validat, Android nu.
- PqEnvelope: grup cu cheie aleatorie de 32 octeți, HMAC-SHA256, ML-KEM-1024 și AES-GCM, Dilithium5 obligatoriu. Semnături acoperă envelope complet și timestamp. Cheie derivată de grup, fără forward secrecy; identitate de sesiune nu este identitate personală certificată. Nu este Signal/PQXDH/MLS.
- VPN, public MQTT, Firebase/Helios, Tor neintegrat, transport satelitar: nevalidate / inactive în alpha; codul lor este păstrat. Nu activa în producție. Li-Fi experimental manual, nu IEEE 802.11bb.
- Date de fișier și audio: limite și sanitizare, fără garanție de livrare; teste hardware necesare. Fișiere în storage privat; UI de export încă necesar.
- Backendul Rust original este păstrat separat în arhiva privată; nu este integrat în buildul Android.
- Inventarul și logurile de audit, rapoartele tehnice și arhivele originale sunt păstrate privat. Testele reproductibile sunt în tools/. Nicio promisiune de audit independent.

Rapoartele tehnice detaliate sunt păstrate în arhiva cumulativă privată.

## Lot 02
Versiune 1.0.2 CE Alpha. Consultați raportul privat Lot02 pentru rezultatele cumulative (73 verificări JVM/loopback, compilare Kotlin izolată, APK complet încă neobținut). Build privat: tools/verify-android.sh.

## CI public
GitHub Actions compilează un APK debug, verifică semnătura și îl oferă ca artefact al rulării. Nicio semnare comercială sau publicare în magazine de aplicații. Codul este experimental; nu utilizați date sensibile.
