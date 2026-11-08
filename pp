#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# pp — inspect, change and verify Portfolio Performance XML files headlessly.
#
# Runs build/libs/pp-cli.jar against the jars of the local Portfolio Performance installation
# (PP_PLUGINS, default ~/.local/share/portfolio/plugins). Rebuilds with Gradle when the sources,
# the build script or the PP installation changed. Symlink it onto your PATH: ln -s "$PWD/pp" ~/.local/bin/pp
set -euo pipefail

HERE="$(cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")" && pwd)"
PLUGINS="${PP_PLUGINS:-$HOME/.local/share/portfolio/plugins}"
JAR="$HERE/build/libs/pp-cli.jar"
CLASSPATH_FILE="$HERE/build/pp-cli.classpath"

stale() {
  [ ! -f "$JAR" ] || [ ! -f "$CLASSPATH_FILE" ] && return 0
  [ "$PLUGINS" -nt "$CLASSPATH_FILE" ] && return 0
  [ -n "$(find "$HERE/src/main" "$HERE/build.gradle.kts" -newer "$JAR" -print -quit)" ]
}

if stale; then
  (cd "$HERE" && ./gradlew --quiet --console=plain assemble) >&2 || { echo "pp: build failed" >&2; exit 1; }
fi

# PP logs harmless warnings (missing OSGi platform) on stderr: drop them.
exec java -cp "$JAR:$(cat "$CLASSPATH_FILE")" ppcli.Main "$@" \
  2> >(grep --line-buffered -v -E 'WARNING|Status INFO' >&2)
