# Milestone 3 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Seed a short-lived auction (closes in 4 seconds) and place 2 bids via api-gateway"
$auctionId = [guid]::NewGuid().ToString()
$start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddSeconds(4).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-m3`",`"startingPrice`":100.00,`"reservePrice`":150.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
Check "Seed auction returns 201" (($seedOut | Select-Object -Last 1).Trim() -eq '201')

$b1 = Invoke-WebRequest -UseBasicParsing -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"m3-buyer-1","amount":120.00}'
$b2 = Invoke-WebRequest -UseBasicParsing -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"m3-buyer-2","amount":175.00}'
Check "Both bids accepted (201)" ($b1.StatusCode -eq 201 -and $b2.StatusCode -eq 201)

Write-Host "2. Wait for ShedLock closing scheduler and outbox relay (6 seconds)..."
Start-Sleep -Seconds 6

$state = Invoke-RestMethod -Uri "$Gateway/api/auctions/$auctionId"
Check "Auction automatically transitioned to CLOSED" ($state.status -eq 'CLOSED') "(status: $($state.status))"

Write-Host "3. Verify transactional outbox rows in bidding_db are all published"
$keys = docker compose exec -T -e PGPASSWORD=bidding_pw postgres psql -h 127.0.0.1 -U bidding_user -d bidding_db -tAc `
    "SELECT routing_key FROM outbox_events WHERE aggregate_id = '$auctionId' AND published_at_utc IS NOT NULL ORDER BY created_at_utc;"
$keyText = ($keys -join ',')
Check "bid.placed published"          ($keyText -match 'bid\.placed') "($keyText)"
Check "bid.outbid published"          ($keyText -match 'bid\.outbid') "($keyText)"
Check "auction.ending_soon published" ($keyText -match 'auction\.ending_soon') "($keyText)"
Check "auction.closed published"      ($keyText -match 'auction\.closed') "($keyText)"

$unpublished = (docker compose exec -T -e PGPASSWORD=bidding_pw postgres psql -h 127.0.0.1 -U bidding_user -d bidding_db -tAc `
    "SELECT count(*) FROM outbox_events WHERE aggregate_id = '$auctionId' AND published_at_utc IS NULL;").Trim()
Check "Zero unpublished outbox events remaining" ($unpublished -eq '0') "(unpublished: $unpublished)"

Write-Host "4. Verify ShedLock table recorded distributed closing locks"
$locks = (docker compose exec -T -e PGPASSWORD=bidding_pw postgres psql -h 127.0.0.1 -U bidding_user -d bidding_db -tAc `
    "SELECT count(*) FROM shedlock WHERE name IN ('bidding_ending_soon','bidding_close_expired');").Trim()
Check "ShedLock rows present for closing schedulers" ([int]$locks -eq 2) "(locks: $locks)"

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 3 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 3 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
