#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
jar="$(realpath "${1:?Pass independently verified bcprov-jdk18on-1.80.jar}")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 17 -target 17 -cp "$jar" -d "$tmp" app/src/main/java/com/chemscanner/omniscient/security/{WireGuard,PqEnvelope,ChunkAssembler}.java tools/PqTests.java tools/PeerIntegrationTests.java
java -cp "$jar:$tmp" PqTests
java -cp "$jar:$tmp" PeerIntegrationTests
