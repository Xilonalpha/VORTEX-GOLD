# VORTEX GOLD — Original reconstruction R04
Restart from the original GOLD source (src(1).zip), not CE. This is a separate debug development edition, not ready for deployment or commercial distribution. Original P2P automatic Wi-Fi/hotspot discovery UDP 9991 and TCP 9992 retained. No server/IP setup is required for LAN. Existing optional public broker is explicitly opt-in; its metadata is not anonymous. Full optical, VPN, satellite, and independent physical transport/security validation remain outstanding.

## Build
Java 17, Android SDK 35, Gradle 8.10.2. Run `bash gradlew --no-daemon :app:assembleDebug`.
The supplied bootstrap downloads and verifies Gradle SHA-256. No private Firebase configuration or credentials are included. Debug license mode only; release licensing requires an authorized issuer public key. See docs/AI_HANDOFF.md.

## R04 nearby routes
Select Original mesh, Wi-Fi Direct or BLE in the existing chat. On both phones choose the same nearby route, grant Android nearby permissions and use the same existing secret. Select the discovered VORTEX peer. No IP or server configuration.

Nearby links transmit original encrypted identity + text envelopes; they do not prove application-level receipt. Nearby file, voice and optical links remain separate work; original mesh retains them. Physical two-phone Wi-Fi Direct/BLE verification outstanding.
