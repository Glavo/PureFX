#!/usr/bin/env bash
set -euo pipefail

# Concurrent cold builds can hit Maven Central's rate limit.
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for delay in 15 30; do
    if bash gradlew "$@" 2>&1 | tee "$log"; then
        exit 0
    else
        status=$?
    fi
    if ! grep -Eq "Could not (GET|HEAD) 'https?://" "$log" ||
       ! grep -Fq 'Received status code 429 from server' "$log" ||
       grep -Eq '^> Task .* FAILED|There were failing tests' "$log"; then
        exit "$status"
    fi
    echo "::warning::Dependency download rate limited (HTTP 429). Retrying in ${delay}s."
    sleep "$delay"
done
bash gradlew "$@"
