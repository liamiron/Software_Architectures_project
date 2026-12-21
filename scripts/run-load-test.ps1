# Runs the k6 last-60-seconds spike test inside Docker (zero host k6 installation required).
param(
    [ValidateSet('local', 'spec')]
    [string]$Profile = 'local',
    [string]$AuctionId = ''
)

$ErrorActionPreference = 'Stop'
$RepoRoot = (Resolve-Path "$PSScriptRoot\..").Path

# Seed a fresh dedicated open auction for the load test if no AuctionId was provided,
# so load-test bids never pollute the user's curated gallery lots.
if (-not $AuctionId) {
    $AuctionId = [guid]::NewGuid().ToString()
    $start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
    $end = (Get-Date).ToUniversalTime().AddMinutes(10).ToString('yyyy-MM-ddTHH:mm:ssZ')
    $seedPayload = "{`"auctionId`":`"$AuctionId`",`"artistId`":`"artist-k6`",`"startingPrice`":100.00,`"reservePrice`":100.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
    $seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
    if (($seedOut | Select-Object -Last 1).Trim() -ne '201') {
        throw "Failed to seed load-test auction: $seedOut"
    }
    Write-Host "Seeded dedicated k6 auction: $AuctionId" -ForegroundColor Cyan
}

Write-Host "Running k6 load test (PROFILE=$Profile, AUCTION_ID=$AuctionId)..." -ForegroundColor Cyan
docker run --rm --network art-auction_edge `
    -e "BASE_URL=http://api-gateway:8080" `
    -e "PROFILE=$Profile" `
    -e "AUCTION_ID=$AuctionId" `
    -v "${RepoRoot}\load-tests:/scripts:ro" `
    grafana/k6:0.56.0 run /scripts/last-60s-spike.js
exit $LASTEXITCODE
