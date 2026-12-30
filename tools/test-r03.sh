#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bc="${1:?Supply bcprov-jdk18on-1.80.jar path}"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
base=app/src/main/java/com/chemscanner/omniscient/security
javac --release 17 -cp "$bc" -d "$out" "$base/WireGuard.java" "$base/SignedLicense.java" "$base/OriginalOmegaCodec.java" tools/OriginalRecoveryChecks.java
java -cp "$out:$bc" OriginalRecoveryChecks
