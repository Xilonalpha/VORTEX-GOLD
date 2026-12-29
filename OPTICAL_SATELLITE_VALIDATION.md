# VORTEX GOLD CE 1.0.3 — Optical / satellite repair

Base: 6ee29744d9ce2e637b06d57374f69c66e9152fc1.

## Optical
The prior torch pulse encoder and lux-transition receiver are removed. A 128-character limit could not carry the full PQ envelope. The replacement is visible-light screen/camera QR transfer (not IEEE 802.11bb Li-Fi, not torch Li-Fi). No torch is activated. Each page contains version, whole-envelope SHA-256, page index/count, length, CRC32 and base64url chunk. The receiver accepts out-of-order pages and duplicates, rejects malformed/conflicting pages, enforces 128 KiB and a 240-second assembly limit, and delivers only complete digest-matching envelopes to the unchanged PQ signature/shared-key/replay/route validation. A 240-second sender window respects the existing five-minute envelope freshness window subject to clock skew. No automatic LAN fallback for optical text. Receiver displays actual validation result; sender does not receive a cryptographic ACK. The user may pause or repeat pages.

Two-device test: on both phones keep the local engine active and set the matching shared key; on receiver tap bulb then Scan pages; on sender tap bulb then Enable optical; send a short text; align display with receiver camera until all pages are accepted. Test with airplane mode and Wi-Fi off (mesh must remain active), then longer text, missed pages, invalid key, cancel and retry. A successful sender QR display is not delivery confirmation. No physical test has been performed here.

## Satellite
Removed inactive multicast/MQTT orbital path and false telemetry. Native detection on Android API 35+ uses visible NetworkCapabilities.TRANSPORT_SATELLITE, INTERNET, VALIDATED and NOT_RESTRICTED. With explicit numeric peer IP, text goes through a socket created by that specific satellite Network to TCP 9992 using the existing VORTEX framing. No ordinary-network fallback. Connect timeout 7 seconds, close deadline 15 seconds. Only a socket write is reported, not delivery. A reachable peer and operator-provided general Internet are required; carrier NAT, filtering and restricted emergency messaging can prevent use. Starlink Wi-Fi is indistinguishable from normal Wi-Fi at this API and can carry ordinary IP when the peer is reachable. No SpaceX ISL, modem control, or invented orbit data. No satellite hardware test performed.

## Validation
Local Java compiler test: 208 optical framing assertions passed (synthetic envelope, Unicode, max frame, shuffled/duplicate pages, invalid CRC, mixed transfer, expiry, altered content with recomputed CRC, malformed bounds). CI executes these alongside existing JVM tests and Android build/lint. Android camera/satellite end-to-end remains unvalidated until a real device test.

Dependency: ZXing Android Embedded 4.3.0 (Apache-2.0; upstream https://github.com/journeyapps/zxing-android-embedded). The original PQ envelope/engine remain unchanged. Voice toolbar requests microphone permission and passes current group route. Screenshot protection remains enabled.



## CE 1.0.4 follow-up
CI run 52434034063: APK assembled, v2 signature verified, actual PQ/ZXing integration test passed (1/1). Lint failed on two errors (unprotected Tor receiver, missing optional camera feature declarations). No physical device testing.
- Tor placeholder broadcast removed; this CE build does not provide verified Tor routing. No anonymous-routing claim.
- Optional camera/microphone hardware declared; broad media permissions removed because attachments use system picker and app-private files.
- Optical return receipt: MAC-SHA256 with shared chat key, bound to SHA-256 of exact ciphertext. Receiver displays only after PQ/route acceptance; sender scans before expiry. This is shared-key confirmation, NOT an independent receiver identity signature; any key-holder with the envelope can create it. No hardware camera test.
- Local attachments/live voice cannot be selected in optical or satellite text modes; the service checks the selected route again during transfers. Existing local P2P discovery and identity traffic remain active when the mesh is active. No claim of radio silence.
- Voice icon reflects actual AudioRecord recording state, release owned by recording coroutine, temporary clip cancellation/deletion, stop on leaving screen/channel. Failed text submission retains draft. Delete requires confirmation. Satellite route cancellation invalidates stale status updates; VPN paths excluded from native-satellite selection.
- Local optical framing/receipt tests: 208 + 13 passed; full CI of 1.0.4 pending.
