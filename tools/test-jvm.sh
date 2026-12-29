#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 17 -target 17 -d "$tmp" app/src/main/java/com/chemscanner/omniscient/security/{WireGuard,SignedLicense,ChunkAssembler}.java tools/SecurityTests.java tools/TransportTests.java tools/ChunkTests.java app/src/main/java/com/chemscanner/omniscient/optical/OpticalFrames.java tools/OpticalTests.java app/src/main/java/com/chemscanner/omniscient/optical/OpticalReceipt.java tools/OpticalReceiptTests.java app/src/main/java/com/chemscanner/omniscient/transport/OnionSocksTransport.java tools/OnionSocksTests.java
java -cp "$tmp" SecurityTests
java -cp "$tmp" TransportTests
java -cp "$tmp" ChunkTests


java -cp "$tmp" OpticalTests


java -cp "$tmp" OpticalReceiptTests


java -cp "$tmp" OnionSocksTests

"${compiler[@]}" -source 17 -target 17 -d "$tmp" app/src/main/java/com/chemscanner/omniscient/transport/GattFragmentCodec.java tools/GattFragmentTests.java
java -cp "$tmp" com.chemscanner.omniscient.transport.GattFragmentTests

"${compiler[@]}" -source 17 -target 17 -cp "$tmp" -d "$tmp" app/src/main/java/com/chemscanner/omniscient/transport/{BleDeliveryReceipt,ExplicitTransportRouter}.java tools/BleReceiptTests.java
java -cp "$tmp" com.chemscanner.omniscient.transport.BleReceiptTests
"${compiler[@]}" -source 17 -target 17 -cp "$tmp" -d "$tmp" app/src/main/java/com/chemscanner/omniscient/transport/WifiDirectWire.java tools/WifiDirectWireTests.java
java -cp "$tmp" com.chemscanner.omniscient.transport.WifiDirectWireTests

"${compiler[@]}" -source 17 -target 17 -cp "$tmp" -d "$tmp" app/src/main/java/com/chemscanner/omniscient/transport/{AcousticFrames,AcousticModem}.java tools/AcousticModemTests.java
java -cp "$tmp" com.chemscanner.omniscient.transport.AcousticModemTests
"${compiler[@]}" -source 17 -target 17 -cp "$tmp" -d "$tmp" app/src/main/java/com/chemscanner/omniscient/optical/TorchProbe.java tools/TorchProbeTests.java
java -cp "$tmp" com.chemscanner.omniscient.optical.TorchProbeTests


"${compiler[@]}" -source 17 -target 17 -cp "$tmp" -d "$tmp" app/src/main/java/com/chemscanner/omniscient/security/ContactTrust.java tools/ContactTrustTests.java
java -cp "$tmp" com.chemscanner.omniscient.security.ContactTrustTests
