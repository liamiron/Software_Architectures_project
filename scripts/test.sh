#!/usr/bin/env bash
# Runs the full automated test suite inside a JDK 21 container (only Docker is required).
# Usage: ./scripts/test.sh [extra gradle args, e.g. :bidding-service:test]
set -euo pipefail
REPO="$(cd "$(dirname "$0")/.." && pwd)"
if [ "$#" -eq 0 ]; then set -- test; fi

docker run --rm \
  -v "${REPO}:/workspace" -w /workspace \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -v art-auction-gradle-cache:/root/.gradle \
  --add-host=host.docker.internal:host-gateway \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  eclipse-temurin:21-jdk \
  bash ./gradlew --no-daemon --project-cache-dir /tmp/gradle-project-cache "$@"
