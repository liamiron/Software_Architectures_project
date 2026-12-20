# Milestone 2 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait
# Exits non-zero if any check fails.
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

function Invoke-Api([string]$method, [string]$url, [string]$body = $null) {
    try {
        if ($body) {
            $resp = Invoke-WebRequest -UseBasicParsing -Method $method -Uri $url -ContentType 'application/json' -Body $body -TimeoutSec 10
        } else {
            $resp = Invoke-WebRequest -UseBasicParsing -Method $method -Uri $url -TimeoutSec 10
        }
        return @{ status = [int]$resp.StatusCode; json = ($resp.Content | ConvertFrom-Json) }
    } catch {
        $r = $_.Exception.Response
        if ($r) {
            $text = (New-Object IO.StreamReader $r.GetResponseStream()).ReadToEnd()
            $parsed = $null
            try { $parsed = $text | ConvertFrom-Json } catch {}
            return @{ status = [int]$r.StatusCode; json = $parsed }
        }
        return @{ status = 0; json = $null }
    }
}

Write-Host "1. Internal seeding endpoint is NOT exposed via api-gateway"
$gwInternal = Invoke-Api 'POST' "$Gateway/api/internal/auctions" '{}'
Check "POST /api/internal/auctions via gateway returns 404" ($gwInternal.status -eq 404) "(got $($gwInternal.status))"

Write-Host "2. Seed a live auction inside bidding-service"
$auctionId = [guid]::NewGuid().ToString()
$start = (Get-Date).ToUniversalTime().AddMinutes(-1).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddMinutes(10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-m2`",`"startingPrice`":100.00,`"reservePrice`":150.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
$seedStatus = ($seedOut | Select-Object -Last 1).Trim()
Check "Seed auction inside bidding-service returns 201" ($seedStatus -eq '201') "(got $seedStatus)"

Write-Host "3. Place bids through api-gateway (:8080)"
$b1 = Invoke-Api 'POST' "$Gateway/api/auctions/$auctionId/bids" '{"bidderId":"collector-a","amount":125.00}'
Check "First bid returns 201" ($b1.status -eq 201) "(got $($b1.status))"
Check "First bid sequenceNumber == 1" ($b1.json -and $b1.json.sequenceNumber -eq 1)

$b2 = Invoke-Api 'POST' "$Gateway/api/auctions/$auctionId/bids" '{"bidderId":"collector-b","amount":175.50}'
Check "Second bid returns 201" ($b2.status -eq 201) "(got $($b2.status))"
Check "Second bid sequenceNumber == 2 & outbids collector-a" ($b2.json -and $b2.json.sequenceNumber -eq 2 -and $b2.json.previousBidderId -eq 'collector-a')

$bLow = Invoke-Api 'POST' "$Gateway/api/auctions/$auctionId/bids" '{"bidderId":"collector-c","amount":150.00}'
Check "Too-low bid returns 409 BID_TOO_LOW" ($bLow.status -eq 409 -and $bLow.json.code -eq 'BID_TOO_LOW') "(got $($bLow.status))"

Write-Host "4. Chronological bid history through api-gateway"
$hist = Invoke-Api 'GET' "$Gateway/api/auctions/$auctionId/bids"
Check "GET bid history returns 200 with 2 ordered bids" ($hist.status -eq 200 -and $hist.json.Count -eq 2 -and $hist.json[0].sequenceNumber -eq 1 -and $hist.json[1].sequenceNumber -eq 2)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 2 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 2 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
