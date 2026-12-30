# VORTEX GOLD — Original reconstruction R03
Restart from the original GOLD source (src(1).zip), not CE. This is a separate debug development edition, not ready for deployment or commercial distribution. Original P2P automatic Wi-Fi/hotspot discovery UDP 9991 and TCP 9992 retained. No server/IP setup is required for LAN. Existing optional public broker is explicitly opt-in; its metadata is not anonymous. Full optical, VPN, satellite, and independent physical transport/security validation remain outstanding.

## Build
Java 17, Android SDK 35, Gradle 8.10.2. Run `bash gradlew --no-daemon :app:assembleDebug`.
The supplied bootstrap downloads and verifies Gradle SHA-256. No private Firebase configuration or credentials are included. Debug license mode only; release licensing requires an authorized issuer public key. See docs/AI_HANDOFF.md.
