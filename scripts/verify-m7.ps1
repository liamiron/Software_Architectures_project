# Milestone 7 end-to-end verification against the running Docker Compose stack.
# Proves full event-driven chain:
#   bidding-service (outbid + ending_soon + closed) -> RabbitMQ -> notification-service
#   -> PostgreSQL notification_db (targeted + single-row broadcast) -> api-gateway REST API.
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Check notification-service readiness (db, rabbit, redis)"
$health = Invoke-RestMethod -Uri "$Gateway/health/notification" -TimeoutSec 10
Check "notification-service health UP with db, rabbit, redis" ($health.status -eq 'UP' -and $health.components.db.status -eq 'UP' -and $health.components.rabbit.status -eq 'UP' -and $health.components.redis.status -eq 'UP')

Write-Host "2. Seed a 4-second auction, place initial bid (Collector A), then outbid (Collector B)"
$auctionId = [guid]::NewGuid().ToString()
$suffix = $auctionId.Substring(0, 6)
$userA = "m7-outbid-$suffix"
$userB = "m7-winner-$suffix"
$start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddSeconds(4).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-m7`",`"startingPrice`":100.00,`"reservePrice`":150.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
Check "Seed auction returns 201" (($seedOut | Select-Object -Last 1).Trim() -eq '201')

$bid1 = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body "{`"bidderId`":`"$userA`",`"amount`":120.00}"
$bid2 = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body "{`"bidderId`":`"$userB`",`"amount`":200.00}"
Check "Initial bid & rival outbid placed" ($bid1.amount -eq 120 -and $bid2.amount -eq 200)

Write-Host "3. Wait for outbid, ending_soon, and automatic auction.closed events (7 seconds)..."
Start-Sleep -Seconds 7

$feedA = Invoke-RestMethod -Uri "$Gateway/api/notifications?userId=$userA" -TimeoutSec 10
$outbidNotif = $feedA.notifications | Where-Object { $_.type -eq 'USER_OUTBID' -and $_.auctionId -eq $auctionId } | Select-Object -First 1
$endingNotif = $feedA.notifications | Where-Object { $_.type -eq 'AUCTION_ENDING_SOON' -and $_.auctionId -eq $auctionId } | Select-Object -First 1
Check "Outbid collector received USER_OUTBID notification via RabbitMQ" ($null -ne $outbidNotif)
Check "Single-row broadcast AUCTION_ENDING_SOON visible in feed (recipientId=ALL)" ($null -ne $endingNotif -and $endingNotif.broadcast -eq $true -and $endingNotif.recipientId -eq 'ALL')

$feedB = Invoke-RestMethod -Uri "$Gateway/api/notifications?userId=$userB" -TimeoutSec 10
$wonNotif = $feedB.notifications | Where-Object { $_.type -eq 'AUCTION_CLOSED' -and $_.auctionId -eq $auctionId } | Select-Object -First 1
Check "Winner received AUCTION_CLOSED ('You won the auction!') notification" ($null -ne $wonNotif -and $wonNotif.title -match 'won')

Write-Host "4. Verify mark-as-read & mark-all-read REST endpoints"
$marked = Invoke-RestMethod -Method POST -Uri "$Gateway/api/notifications/$($outbidNotif.id)/read?userId=$userA" -TimeoutSec 10
Check "Mark single notification as read succeeds" ($marked.read -eq $true)

$markAll = Invoke-RestMethod -Method POST -Uri "$Gateway/api/notifications/read-all?userId=$userB" -TimeoutSec 10
Check "Mark all notifications read succeeds" ($markAll.updatedCount -ge 1)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 7 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 7 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
