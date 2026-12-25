#!/usr/bin/env bash
# Sets versionName in a Gradle build file and raises versionCode by one when the name changes.
# Usage: set-version.sh <build.gradle.kts> <version, e.g. 0.1.4 or v0.1.4>
set -euo pipefail

file=$1
version=${2#v}
if ! printf '%s' "$version" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  echo "::error::Android 版版本号格式应如 v0.1.4"
  exit 1
fi

name=$(sed -n 's/^ *versionName = "\([^"]*\)".*/\1/p' "$file")
code=$(sed -n 's/^ *versionCode = \([0-9][0-9]*\).*/\1/p' "$file")
if [ -z "$name" ] || [ -z "$code" ]; then
  echo "::error::无法从 $file 读取版本号"
  exit 1
fi

if [ "$name" != "$version" ]; then
  sed -i "s/^\( *versionName = \)\"[^\"]*\"/\1\"$version\"/; s/^\( *versionCode = \)[0-9][0-9]*/\1$((code + 1))/" "$file"
fi
