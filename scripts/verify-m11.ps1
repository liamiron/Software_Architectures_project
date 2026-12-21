# Milestone 11 final verification:
#   1. Validates k8s/ manifests (Deployments >= 2 replicas, probes, HPA on bidding-service)
#   2. Runs live 2-replica automated failover test (< 10s recovery, 0% bid data loss)
#   3. Runs k6 spike load test (enforcing p95 < 200ms bid, p95 < 500ms browse, 0% 5xx)
#   4. Enforces aggregated JaCoCo coverage gate (>= 85% overall, >= 95% bidding & payment)
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Validate Kubernetes manifests (k8s/)"
$k8sServices = Get-Content 'k8s\20-services.yaml' -Raw
$k8sHpa = Get-Content 'k8s\30-hpa.yaml' -Raw
$replicaMatches = ([regex]::Matches($k8sServices, 'replicas:\s*2')).Count
Check "k8s/20-services.yaml configures replicas: 2 for all 6 deployments" ($replicaMatches -eq 6) "(found $replicaMatches)"
Check "k8s/20-services.yaml includes readinessProbe and livenessProbe" ($k8sServices -match 'readinessProbe:' -and $k8sServices -match 'livenessProbe:')
Check "k8s/30-hpa.yaml targets bidding-service (2..10 replicas)" ($k8sHpa -match 'kind:\s*HorizontalPodAutoscaler' -and $k8sHpa -match 'name:\s*bidding-service' -and $k8sHpa -match 'maxReplicas:\s*10')

Write-Host "2. Live multi-replica failover test (< 10s continuity & 0% data loss)"
docker compose -f docker-compose.yml -f docker-compose.ha.yml up -d --wait --scale bidding-service=2 | Out-Null
$biddingIds = @(docker compose ps -q bidding-service)
Check "Scaled bidding-service to 2 live healthy replicas" ($biddingIds.Count -eq 2) "(count: $($biddingIds.Count))"

if ($biddingIds.Count -eq 2) {
    $auctionId = [guid]::NewGuid().ToString()
    $start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
    $end = (Get-Date).ToUniversalTime().AddMinutes(5).ToString('yyyy-MM-ddTHH:mm:ssZ')
    $seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-ha`",`"startingPrice`":100.00,`"reservePrice`":100.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
    $seedPayload | docker exec -i $biddingIds[0] curl -sS -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-' | Out-Null

    $bidBefore = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"failover-1","amount":150.00}'
    Check "Bid #1 persisted before replica crash (150.00)" ($bidBefore.amount -eq 150)

    # Kill one bidding-service replica hard (SIGKILL) and measure time until next bid succeeds.
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    docker kill $biddingIds[0] | Out-Null

    $recovered = $false
    $bidAfter = $null
    while ($sw.Elapsed.TotalSeconds -lt 10 -and -not $recovered) {
        try {
            $bidAfter = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"failover-2","amount":200.00}' -TimeoutSec 3
            if ($bidAfter -and $bidAfter.amount -eq 200) { $recovered = $true }
        } catch {
            Start-Sleep -Milliseconds 250
        }
    }
    $sw.Stop()
    $elapsedSec = [math]::Round($sw.Elapsed.TotalSeconds, 2)
    Check "Automated failover succeeded in < 10s ($($elapsedSec)s)" ($recovered -and $elapsedSec -lt 10.0)
    Check "Zero data loss after crash (sequence #2 follows #1 cleanly)" ($bidAfter -and $bidAfter.sequenceNumber -eq 2)
}

# Restore standard single-replica dev stack cleanly (restores local Swagger on :8082).
docker compose up -d --wait | Out-Null

Write-Host "3. Run k6 spike load test (enforcing p95 < 200ms bid, p95 < 500ms browse, 0% 5xx)"
& "$PSScriptRoot\run-load-test.ps1" -Profile local
Check "k6 load test passed all latency & error thresholds" ($LASTEXITCODE -eq 0)

Write-Host "4. Verify aggregated JaCoCo coverage gate"
& "$PSScriptRoot\verify-coverage.ps1"
Check "Aggregated JaCoCo coverage gate PASSED (>= 85% overall, >= 95% bidding & payment)" ($LASTEXITCODE -eq 0)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 11 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 11 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
