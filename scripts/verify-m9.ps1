# Milestone 9 end-to-end verification against the running Docker Compose stack.
# Proves the 5-second anti-sniping soft-close rule live:
#   1. Bid with > 5s remaining does NOT extend endTimeUtc (extended=false)
#   2. Bid with < 5s remaining atomically extends endTimeUtc to serverTimestampUtc + 5s (extended=true)
#   3. Auction stays OPEN past original deadline and closes cleanly after the extended deadline
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Seed an 8-second auction and place an early bid (> 5s remaining -> no extension)"
$auctionId = [guid]::NewGuid().ToString()
$start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddSeconds(8).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-m9`",`"startingPrice`":100.00,`"reservePrice`":100.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
Check "Seed 8-second auction returns 201" (($seedOut | Select-Object -Last 1).Trim() -eq '201')

$earlyBid = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"early-bidder","amount":120.00}'
Check "Early bid (> 5s left) does NOT extend deadline" ($earlyBid.extended -eq $false)

Write-Host "2. Wait 5.5s (now ~2.5s remaining) and place a last-5s bid (< 5s -> extends to 5s)"
Start-Sleep -Milliseconds 5500

$snipeBid = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"sniper-bidder","amount":150.00}'
Check "Last-5s bid (< 5s left) triggers 5s soft-close extension (extended=true)" ($snipeBid.extended -eq $true)

$origEnd = [DateTimeOffset]::Parse($earlyBid.endTimeUtc)
$newEnd = [DateTimeOffset]::Parse($snipeBid.endTimeUtc)
Check "Extended endTimeUtc is strictly after original endTimeUtc" ($newEnd -gt $origEnd) "(orig=$($earlyBid.endTimeUtc), new=$($snipeBid.endTimeUtc))"

Write-Host "3. Verify auction remains OPEN past original deadline, then closes after extended deadline"
Start-Sleep -Milliseconds 3000
$midState = Invoke-RestMethod -Uri "$Gateway/api/auctions/$auctionId" -TimeoutSec 10
Check "Auction is still OPEN past original deadline thanks to 5s soft-close" ($midState.status -eq 'OPEN')

Start-Sleep -Seconds 3
$closedState = Invoke-RestMethod -Uri "$Gateway/api/auctions/$auctionId" -TimeoutSec 10
Check "Auction closes cleanly once extended deadline expires" ($closedState.status -eq 'CLOSED' -and $closedState.highestBidderId -eq 'sniper-bidder')

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 9 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 9 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
