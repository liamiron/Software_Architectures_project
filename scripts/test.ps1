# Runs the full automated test suite inside a JDK 21 container (only Docker is required).
# Integration tests use Testcontainers against REAL PostgreSQL/RabbitMQ containers, so the
# Docker socket is mounted and Testcontainers is told how to reach sibling containers.
# Usage: .\scripts\test.ps1 [extra gradle args, e.g. :bidding-service:test]
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot\..").Path
[string[]]$gradleArgs = if ($args.Count -gt 0) { $args } else { @('test') }

docker run --rm `
  -v "${repo}:/workspace" -w /workspace `
  -v /var/run/docker.sock:/var/run/docker.sock `
  -v art-auction-gradle-cache:/root/.gradle `
  --add-host=host.docker.internal:host-gateway `
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal `
  eclipse-temurin:21-jdk `
  bash ./gradlew --no-daemon --project-cache-dir /tmp/gradle-project-cache @gradleArgs
exit $LASTEXITCODE
