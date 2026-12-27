#!/usr/bin/env sh
set -eu

gateway_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$gateway_root"
mvn -B -ntp -f "$gateway_root/../obs-tls/pom.xml" install -DskipTests
exec mvn -B -ntp verify "$@"
