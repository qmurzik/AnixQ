#!/usr/bin/env bash
# Robolectric 4.14.1 uses these three Android runtime jars. One verified download
# per version replaces many simultaneous downloads by individual test sandboxes.
set -euo pipefail
dir="${1:?Usage: prepare-robolectric.sh CACHE_DIR}"
mkdir -p "$dir"
repo=https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented
for v in 9-robolectric-4913185-2-i7 14-robolectric-10818077-i7 15-robolectric-12650502-i7; do
  name="android-all-instrumented-$v.jar"
  base="$repo/$v/$name"
  jar="$dir/$name"
  checksum="$jar.sha1"
  verify() {
    [ -s "$jar" ] && [ -s "$checksum" ] &&
    [[ "$(tr -d '[:space:]' < "$checksum")" =~ ^[[:xdigit:]]{40}$ ]] &&
    printf '%s  %s\n' "$(tr -d '[:space:]' < "$checksum")" "$jar" | sha1sum -c --status
  }
  if verify; then
    echo "Verified cached runtime $v"
    continue
  fi
  rm -f "$jar" "$checksum" "$jar.part" "$checksum.part"
  # Retry the official upstream on transient errors/rate limiting with bounded backoff.
  curl --fail --location --show-error --silent --retry 5 --retry-max-time 420 --connect-timeout 15 --max-time 300 "$base.sha1" -o "$checksum.part"
  curl --fail --location --show-error --silent --retry 5 --retry-max-time 420 --connect-timeout 15 --max-time 300 "$base" -o "$jar.part"
  mv "$checksum.part" "$checksum"
  mv "$jar.part" "$jar"
  if ! verify; then
    rm -f "$jar" "$checksum"
    echo "::error::Runtime checksum mismatch: $v"
    exit 1
  fi
  echo "Verified runtime $v"
done
