# CE 1.0.5 — functional privacy transport restoration

Base: 45d339ed9647b8c2b49f33452f35ec2092189f05. The previous CE 1.0.4 Android CI run 52482103935 passed APK assembly, signature, unit test and lint (0 errors, 51 warnings).
No VORTEX P2P v5.4 source modifications; original disabled legacy VPN code remains in repository; no reactivation of invalid IPv6/packet relay. No changes to PQ envelope, optical transport, native satellite transport or existing local voice/attachments except explicit route isolation.

## Onion mode
Actual local SOCKS5 no-auth connection, domain-type CONNECT to a user-provided v3 .onion host, port 9992. Proxy address is IPv4 loopback only; no direct DNS resolution or automatic transport fallback. Uses unchanged VORTEX TCP frame: writeUTF("MESH_MSG"), 32-bit length, encrypted payload. Matching receiver must expose its existing VORTEX TCP listener via an independently configured Tor onion service. The app does not bundle Tor, automatically host onion services or attest the SOCKS proxy identity. Existing local UDP discovery and identity traffic remain active; this is NOT whole-device anonymity. Media remains local-only, disabled while explicit nonlocal text route selected.
Use: configure/start Orbot or another trusted local Tor SOCKS5 proxy on sender, configure onion service on recipient to forward virtual TCP 9992 to localhost:9992, start both VORTEX meshes and use matching shared key. Open shield, enter onion host (56 base32 chars + .onion) and localhost proxy port, select, then Test route. A SOCKS CONNECT response tests reachability but not recipient authentication; sending reports only socket write. The ordinary PQ receiver verifies envelope and key. No physical Tor test performed.

## Platform VPN
New real Android VpnManager IKEv2/IPsec from API 30, requires FEATURE_IPSEC_TUNNELS. Uses operator-provided hostname, IKE identity, EAP username/password, valid trusted server CA certificate (no trust-all). Android consent requested, OS provisions and starts, stops or deletes own profile; API 33+ status reported from VpnProfileState. API 30–32 cannot verify own session via this API; directs user to system VPN settings. Password in UI memory only, cleared after provision; profile credentials are managed by Android. No app-enforced kill switch, no self-hosted server provided, no PQ claim for the VPN, no live server test. Old experimental VPN service stays disabled and source unchanged.

## Verification
Local 294 JVM assertions: previous 274 plus 20 actual loopback socket assertions for SOCKS5 CONNECT, remote onion domain bytes, exact VORTEX wire frame, response address types, malformed/refused response, authentication refusal, invalid onion syntax and connection-only probe. The loopback server is a fixture, not a Tor relay. Android compile and lint pending at commit creation; physical Tor/VPN/satellite/optical validation still requires compatible endpoints/devices.

Official Android API references:
- https://developer.android.com/reference/android/net/VpnManager
- https://developer.android.com/reference/android/net/Ikev2VpnProfile.Builder
- https://developer.android.com/reference/android/net/VpnProfileState
