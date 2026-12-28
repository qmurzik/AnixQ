#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
DIR="$(mktemp -d)"
trap 'rm -rf "$DIR"' EXIT
swiftc scripts/ios-id-tests/SyncDocStub.swift AnixQ/Stores/IDDocument.swift scripts/ios-id-tests/main.swift -o "$DIR/run"
"$DIR/run"
