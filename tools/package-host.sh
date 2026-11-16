#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
jar="$root/host/build/phone-pc-host.jar"
out="$root/dist"

if [ ! -f "$jar" ]; then
  echo 'Build the host first: sh host/build.sh --self-test' >&2
  exit 1
fi

if [ "$(uname -s)" != Darwin ]; then
  echo 'This package script builds the macOS app image and DMG on macOS.' >&2
  exit 1
fi

command -v jpackage >/dev/null || { echo 'JDK 17+ jpackage is required.' >&2; exit 1; }
mkdir -p "$out"
image="$out/PhonePC.app"
if [ -e "$image" ]; then
  echo "Remove the previous package before rebuilding: $image" >&2
  exit 1
fi
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
cp "$jar" "$stage/"

jpackage --type app-image \
  --name PhonePC \
  --app-version 1.0.0 \
  --input "$stage" \
  --main-jar phone-pc-host.jar \
  --main-class com.phonepc.host.Main \
  --dest "$out" \
  --mac-package-identifier com.phonepc.host \
  --add-modules java.desktop,java.logging,jdk.httpserver,jdk.crypto.ec \
  --java-options '--add-modules=jdk.httpserver' \
  --jlink-options '--strip-debug --no-man-pages --no-header-files'

if [ ! -x "$image/Contents/runtime/Contents/Home/bin/keytool" ]; then
  echo 'Package is missing runtime keytool; TLS identity cannot be created.' >&2
  exit 1
fi

jpackage --type dmg --name PhonePC --app-version 1.0.0 --app-image "$image" --dest "$out"
mv "$out/PhonePC-1.0.0.dmg" "$out/PhonePC-v0.1.0-alpha.1-macos.dmg"
echo "Created $image and $out/PhonePC-v0.1.0-alpha.1-macos.dmg (unsigned)."
