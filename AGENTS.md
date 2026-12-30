# VORTEX GOLD — mandat permanent pentru agenți AI
Actualizat 2026-12-29. Proprietar: XilonDev.
## Obiectiv
Construiește VORTEX GOLD ULTIMATE prin selecția comparativă a celor mai bune implementări din toate versiunile originale, nu prin simplificarea CE. Păstrează originalele și corecțiile demonstrate. Lucrează cumulativ în loturi mari. Nu modifica alte depozite.
## Baseline
main: CE 1.0.5, commit de referință 59a03139938d0b332ab094aa5cb98abb9e6fb695. CI 52483976874: raport anterior 294/294 verificări JVM, test PQ/QR, APK debug semnat, lint 0 erori/51 avertismente. Verifică din nou dovezile înainte de a le cita. Nu confunda build cu validarea fizică.
## Inventar original (de recuperat din biblioteca proprietarului)
6 APK: OFICIALCHAT.apk (VORTEX GOLD), chaat.apk, VERS.apk, Sov2re.apk, sovergein.apk, APK din app-debug.zip.
5 arhive sursă: src.zip, src(1).zip (GOLD), asovergei2.zip, SovereignMesh_v1.0.zip, SovereignMesh_v1.0(1).zip. app-debug.zip este containerul APK. Numele și corespondențele trebuie confirmate prin hash și inventar. APK decompilat nu echivalează cu sursă originală. Nu publica arhivele private, cheile, secretele sau datele utilizatorilor. Repo public.
## Stare și limite
- P2P TCP/UDP: teste locale, utilizatorul a raportat comunicare între telefoane în versiunile originale; regresia CE trebuie testată.
- PQ: ML-KEM/Dilithium/AES-GCM utilizate; secret comun de grup, fără forward secrecy demonstrată; audit independent absent.
- Optic: CE a înlocuit blitzul cu QR ecran-cameră; test digital PQ/QR, nu test fizic. Recuperează și repară canalul blitz separat; nu numi QR standard Li-Fi.
- Satelit: Android API35 detectare transport și TCP legat de rețea; necesită serviciu/rețea compatibilă, fără dovadă orbitală. Nu simula Starlink.
- Tor: SOCKS5 test local; necesită proxy Tor și destinatar onion, fără anonimat certificat.
- VPN: IKEv2/IPsec Android, necesită server; nu este VPN PQ original. Recuperează tunelul original și auditează-l.
- Voce, fișiere, IoT, notariat, AI, Lens, mesh, LoRa, XSonic, XKinetic, Phantom Relay: inventariază și verifică individual, nu presupune funcționalitate din nume.
## Parcurs obligatoriu
1. Conservare: hash SHA256, inventar original, manifest, ABI, dependențe, permisiuni, surse și proveniență. Dacă lipsesc fișiere, cere exact acelea; nu inventa.
2. Matrice comparativă pe funcție și metodă: versiune, cale, implementare, dependențe, defecte, teste, alegere motivată. Distinge sursă, APK, placeholder și funcție verificată.
3. Creează ramură ultimate-integration din baseline verificat; păstrează main stabil. Nu șterge funcții sau înlocui transporturi fără păstrarea implementării originale și justificare. Nu activa cod defect doar pentru paritate.
4. Integrează motorul de transport cu contract comun: capabilități reale, stări, rutare explicită, anulare, retry, ACK, deduplicare, limite, protecție la replay; fără fallback neautorizat. Compară SmartTransportRouter din Sov2re cu P2P GOLD. Hardware extern pentru LoRa/satelit unde este necesar.
5. Integrează securitatea: identități individuale, autentificare obligatorie, management chei, protocol versionat, migrare, teste negative, audit; fără afirmații comerciale nevalidate.
6. Recuperează voce/video, fișiere, Lens, IoT și celelalte module dovedite; verifică licențe și dependențe. Nu introduce servicii plătite fără aprobare.
7. Teste cumulative JVM, Android instrumentat, lint, APK, matrice de regresie și teste fizice pe două telefoane (offline, LAN, Bluetooth, optic, voce, fișiere, întreruperi). Tor/VPN/satelit necesită infrastructura reală. Raportează blocajele.
8. Livrează APK debug, raport cu SHA, teste și limitări. Nu publica release/Play Store fără aprobare. Nu declara produs final dacă funcții lipsesc sau nu sunt validate.
## Handoff obligatoriu după fiecare lot
Actualizează docs/AI_HANDOFF.md cu data, branch, SHA, fișiere modificate/adăugate/șterse, funcții recuperate, decizii, rezultate exacte, linkuri CI, regresii, blocaje, următorul lot. Nu confunda test local cu test fizic. Nu inventa progres sau procente. Păstrează istoricul.

## Scope decision — 2026-12-29 (owner authorized)
Local artificial intelligence and Mentor Council AI are explicitly OUT OF SCOPE for VORTEX GOLD ULTIMATE. Do not recover, integrate, or allocate development lots to these modules. Preserve original archives and historical evidence unchanged. Prior plans mentioning AI recovery are superseded. Focus on secure communications, identity, transport, messaging, files, voice/video and offline reliability. Other modules remain subject to the existing audit mandate.

## Restart R03 — mandat ulterior al proprietarului
Reconstruiește din surse originale, nu din UE/CE. Păstrează main și ultimate-integration; noua ramură original-rebuild. Descoperire automată, fără configurare manuală a adreselor, fără AI. Nu publica secrete/arhive/versiuni comerciale. Corecțiile validate din CE se recuperează punctual, fără schimbarea arhitecturii originale.
