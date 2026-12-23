#!/usr/bin/env bash
# Runs backend + client networking end to end. Needs Node 22, JDK 21 and a gson jar (GSON=path).
set -euo pipefail
cd "$(dirname "$0")"
GSON=${GSON:-/usr/share/java/gson.jar}
out=$(mktemp -d)
javac -Xlint:all -d "$out" -cp "$GSON" common/src/main/java/online/friend/core/*.java common/test/RelayE2E.java
(cd backend && PORT=18080 DB_PATH="$out/test.db" exec node server.js) & pid=$!
trap 'kill $pid; rm -rf "$out"' EXIT
sleep 1.5
timeout 90 java -cp "$out:$GSON" RelayE2E http://127.0.0.1:18080
