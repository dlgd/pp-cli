#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# pp — inspect, change and verify Portfolio Performance XML files headlessly (Linux, macOS; pp.cmd on Windows).
#
# Runs pp-cli.jar: the one next to this script in a release, else build/libs/pp-cli.jar of a source checkout, rebuilt
# with Gradle when the sources changed. Java: $PP_JAVA, else the one bundled with Portfolio Performance, else
# $JAVA_HOME, else java on the PATH (21 or newer). The jar finds PP itself ($PP_PLUGINS overrides).
# Put it on your PATH: ln -s "$PWD/pp" ~/.local/bin/pp
set -eu

# This script's real folder, following symlinks (no readlink -f: older macOS lacks it).
self=$0
while [ -L "$self" ]; do
  link=$(readlink "$self")
  case $link in
    /*) self=$link ;;
    *) self=$(dirname "$self")/$link ;;
  esac
done
here=$(cd "$(dirname "$self")" && pwd)

if [ -f "$here/pp-cli.jar" ]; then
  jar=$here/pp-cli.jar
else
  jar=$here/build/libs/pp-cli.jar
  if [ ! -f "$jar" ] \
      || [ -n "$(find "$here/src/main" "$here/build.gradle.kts" -newer "$jar" -print 2>/dev/null | head -n 1)" ]; then
    (cd "$here" && ./gradlew --quiet --console=plain assemble) >&2 || { echo "pp: build failed" >&2; exit 1; }
  fi
fi

# Java bundled in a PP plugins folder ($1), if any.
bundled_java() {
  for java in "$1"/name.abuchen.zulu.jre.*/jre/bin/java "$1"/name.abuchen.zulu.jre.*/jre/Contents/Home/bin/java; do
    if [ -x "$java" ]; then
      printf '%s\n' "$java"
      return 0
    fi
  done
  return 1
}

find_java() {
  if [ -n "${PP_JAVA:-}" ]; then
    printf '%s\n' "$PP_JAVA"
    return 0
  fi
  if [ -n "${PP_PLUGINS:-}" ] && bundled_java "$PP_PLUGINS"; then
    return 0
  fi
  for plugins in "$HOME/.local/share/portfolio/plugins" /opt/portfolio/plugins /opt/PortfolioPerformance/plugins \
      /opt/portfolio-performance-bin/plugins \
      /Applications/PortfolioPerformance.app/Contents/Eclipse/plugins \
      "$HOME/Applications/PortfolioPerformance.app/Contents/Eclipse/plugins"; do
    if bundled_java "$plugins"; then
      return 0
    fi
  done
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    printf '%s\n' "$JAVA_HOME/bin/java"
    return 0
  fi
  command -v java
}

java=$(find_java) || {
  echo "pp: no Java found: install Java 21 or newer, or set PP_JAVA to a java executable" >&2
  exit 1
}
exec "$java" -jar "$jar" "$@"
