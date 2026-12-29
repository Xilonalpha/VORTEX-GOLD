#!/usr/bin/env bash
# Partial Kotlin compilation using real Android SDK + external libs; fixtures for application neighbors.
set -euo pipefail
cd "$(dirname "$0")/.."
G="${1:?Gradle 8.10.2 lib directory}"
SDK="${2:?Android 35 android.jar}"
DEPS="${3:?Directory containing coroutines, dagger, hilt, timber, core, annotation jars}"
BC="${4:?Verified bcprov 1.80 jar}"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
base=app/src/main/java/com/chemscanner/omniscient
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -cp "$BC" -d "$tmp" "$base"/security/*.java "$base"/optical/OpticalReceipt.java
cp="$SDK:$BC:$tmp:$G/kotlin-stdlib-1.9.24.jar:$G/annotations-24.0.1.jar:$G/javax.inject-1.jar"
for n in coroutines dagger hilt timber core annotation; do cp="$cp:$DEPS/$n.jar"; done
java -cp "$G/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$cp" -d "$tmp/kotlin" \
 "$base"/security/SecretStore.kt "$base"/marrow/services/{SovereignP2PEngine,ShadowMeshService,SovereignVoiceEngine}.kt tools/compile-fixtures/*.kt
echo 'Partial Kotlin compile passed (fixtures; NOT whole Android build)'

