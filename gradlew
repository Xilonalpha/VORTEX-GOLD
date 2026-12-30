#!/usr/bin/env bash
# Bootstrap Gradle 8.11.1 from the official, SHA-256-pinned distribution.
set -euo pipefail
cd "$(dirname "$0")"
version=8.11.1
sha=f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/vortex-bootstrap"
mkdir -p "$cache"
zip="$cache/gradle-$version-bin.zip"
install="$cache/gradle-$version"
if [ ! -x "$install/bin/gradle" ]; then
  if [ ! -f "$zip" ]; then
    tmp="$(mktemp "$cache/download.XXXXXX")"; trap 'rm -f "$tmp"' EXIT
    curl --fail --location --connect-timeout 10 --max-time 300 "https://services.gradle.org/distributions/gradle-$version-bin.zip" -o "$tmp"
    printf '%s  %s\n' "$sha" "$tmp" | sha256sum -c -
    mv "$tmp" "$zip"
  fi
  printf '%s  %s\n' "$sha" "$zip" | sha256sum -c -
  unzip -q "$zip" -d "$cache"
fi
exec "$install/bin/gradle" "$@"
