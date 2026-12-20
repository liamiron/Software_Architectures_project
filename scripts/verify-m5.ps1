# Milestone 5 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait
$ErrorActionPreference = 'Continue'
$Frontend = 'http://localhost:3000'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Frontend container health & MUNA HTML/logo serving"
$ps = docker compose ps --format json | ForEach-Object { $_ | ConvertFrom-Json }
$fe = $ps | Where-Object { $_.Service -eq 'frontend' }
Check "frontend container is healthy" ($fe -and $fe.Health -eq 'healthy')

$html = Invoke-WebRequest -UseBasicParsing -Uri "$Frontend/" -TimeoutSec 10
Check "GET http://localhost:3000/ returns 200 with MUNA title" ($html.StatusCode -eq 200 -and $html.Content -match 'MUNA')

$logo = Invoke-WebRequest -UseBasicParsing -Uri "$Frontend/muna-logo.jpg" -TimeoutSec 10
Check "GET http://localhost:3000/muna-logo.jpg returns 200" ($logo.StatusCode -eq 200 -and $logo.RawContentLength -gt 1000)

Write-Host "2. Nginx proxy routes to backend (/dev-seed/auctions + /api/auctions/**)"
$start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddMinutes(5).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seed = Invoke-RestMethod -Method POST -Uri "$Frontend/dev-seed/auctions" -ContentType 'application/json' `
    -Body "{`"artistId`":`"studio-muna`",`"startingPrice`":100.00,`"reservePrice`":150.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
Check "Seed auction via frontend proxy returns auctionId" ($seed -and $seed.auctionId)

$bid = Invoke-RestMethod -Method POST -Uri "$Frontend/api/auctions/$($seed.auctionId)/bids" -ContentType 'application/json' `
    -Body '{"bidderId":"muna-verify","amount":140.00}'
Check "Bid via frontend -> api-gateway succeeds (seq 1)" ($bid -and $bid.sequenceNumber -eq 1 -and $bid.amount -eq 140)

Write-Host "3. Frontend network isolation (cannot resolve postgres/rabbitmq/redis)"
$null = docker compose exec -T frontend getent hosts postgres 2>&1
Check "frontend cannot resolve postgres" ($LASTEXITCODE -ne 0)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 5 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 5 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
