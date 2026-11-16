#!/bin/sh
set -eu
cd "$(dirname "$0")"
mkdir -p build/classes
javac -encoding UTF-8 --release 17 --add-modules jdk.httpserver -d build/classes $(find src -name '*.java')
jar --create --file build/phone-pc-host.jar --main-class com.phonepc.host.Main -C build/classes .
if [ "${1:-}" = "--self-test" ]; then
  mkdir -p build/test-classes
  javac -encoding UTF-8 --release 17 --add-modules jdk.httpserver -cp build/classes -d build/test-classes $(find test -name '*.java')
  case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) classpath='build/classes;build/test-classes' ;;
    *) classpath='build/classes:build/test-classes' ;;
  esac
  java --add-modules jdk.httpserver -cp "$classpath" com.phonepc.host.HostSelfTest
fi
