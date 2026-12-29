#!/usr/bin/env bash
# Bootstrap Gradle 8.10.2 from the official, SHA-256-pinned distribution.
set -euo pipefail
cd "$(dirname "$0")"
version=8.10.2
sha=31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26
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
