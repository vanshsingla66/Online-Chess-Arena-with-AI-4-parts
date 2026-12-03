#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ] && [ "$(uname -s)" = Darwin ]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21)
  export JAVA_HOME
fi
version=3.9.11
maven=".tooling/apache-maven-$version/bin/mvn"
if [ ! -x "$maven" ]; then
  mkdir -p .tooling
  archive=$(mktemp)
  trap 'rm -f "$archive"' EXIT HUP INT TERM
  base="https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.tar.gz"
  curl -fsSL "$base" -o "$archive"
  expected=$(curl -fsSL "$base.sha512")
  actual=$(shasum -a 512 "$archive" | cut -d ' ' -f 1)
  [ "$actual" = "$expected" ] || { echo 'Maven archive checksum mismatch.' >&2; exit 1; }
  tar -xzf "$archive" -C .tooling
fi
exec "$maven" -Dmaven.repo.local="$PWD/.tooling/m2" "$@"
