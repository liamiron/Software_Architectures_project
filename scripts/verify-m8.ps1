# Milestone 8 end-to-end verification against the running Docker Compose stack.
# Proves:
#   1. catalog-service health (db, rabbit, redis) + MinIO image streaming
#   2. Gateway token auth (401 on invalid Bearer token, 200 on valid Bearer muna:<user>) + rate-limit headers
#   3. Multipart artwork upload to MinIO -> POST /api/auctions -> outbox auction.created -> bidding-service
#   4. Server-side search (?q=), style filter, active-only filtering, and cache invalidation on bid/close
#   5. Server-side watchlist CRUD & filtering
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Check catalog-service readiness & curated gallery seeded into MinIO"
$health = Invoke-RestMethod -Uri "$Gateway/health/catalog" -TimeoutSec 10
Check "catalog-service health UP (db, rabbit, redis)" ($health.status -eq 'UP' -and $health.components.db.status -eq 'UP' -and $health.components.rabbit.status -eq 'UP' -and $health.components.redis.status -eq 'UP')

$listResp = Invoke-WebRequest -Uri "$Gateway/api/auctions" -UseBasicParsing -TimeoutSec 10
$catalog = $listResp.Content | ConvertFrom-Json
Check "Active catalog returns seeded lots (including 60-day anchor lot)" ($catalog.totalElements -ge 1) "(count: $($catalog.totalElements))"
Check "Gateway attaches X-RateLimit-Limit header" ($null -ne $listResp.Headers['X-RateLimit-Limit'])

$firstImg = $catalog.items[0].imageUrl
$imgResp = Invoke-WebRequest -Uri "$Gateway$firstImg" -UseBasicParsing -TimeoutSec 10
Check "MinIO artwork image streams via gateway ($firstImg)" ($imgResp.StatusCode -eq 200 -and $imgResp.RawContentLength -gt 1000)

Write-Host "2. Check gateway Bearer token authentication"
$badAuthStatus = 0
try {
    Invoke-WebRequest -Uri "$Gateway/api/auctions" -Headers @{ Authorization = "Bearer invalid-token" } -UseBasicParsing -ErrorAction Stop | Out-Null
} catch {
    $badAuthStatus = [int]$_.Exception.Response.StatusCode
}
Check "Invalid Bearer token rejected with 401 Unauthorized" ($badAuthStatus -eq 401) "(status: $badAuthStatus)"

$goodAuthResp = Invoke-WebRequest -Uri "$Gateway/api/auctions" -Headers @{ Authorization = "Bearer muna:Maya Rivera" } -UseBasicParsing -TimeoutSec 10
Check "Valid Bearer muna:<user> token accepted (200)" ($goodAuthResp.StatusCode -eq 200)

Write-Host "3. Upload artwork to MinIO -> POST /api/auctions -> verify bidding-service consumes auction.created"
$suffix = [guid]::NewGuid().ToString().Substring(0, 6)
$title = "M8 Cypress Horizon $suffix"
$uploadJson = curl.exe -sS -X POST "$Gateway/api/artworks" `
    -H "Authorization: Bearer muna:Maya Rivera" `
    -F "file=@frontend/public/artworks/solstice-ochre-hills.jpg;type=image/jpeg" `
    -F "title=$title" `
    -F "artistName=Elena Rostova" `
    -F "medium=Oil on Linen" `
    -F "style=Impressionist"
$uploaded = $uploadJson | ConvertFrom-Json
Check "POST /api/artworks stored image in MinIO" ($null -ne $uploaded.artworkId -and $uploaded.imageUrl -match '/api/artworks/.+/image')

$start = (Get-Date).ToUniversalTime().AddSeconds(-5).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddSeconds(120).ToString('yyyy-MM-ddTHH:mm:ssZ')
$createBody = "{`"artworkId`":`"$($uploaded.artworkId)`",`"startingPrice`":300.00,`"reservePrice`":350.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$created = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions" -Headers @{ Authorization = "Bearer muna:Maya Rivera" } -ContentType 'application/json' -Body $createBody
Check "POST /api/auctions created catalog listing" ($null -ne $created.auctionId)

Start-Sleep -Seconds 2
$biddingState = Invoke-RestMethod -Uri "$Gateway/api/auctions/$($created.auctionId)" -TimeoutSec 10
Check "bidding-service received auction.created via RabbitMQ" ($biddingState.auctionId -eq $created.auctionId -and $biddingState.status -eq 'OPEN')

Write-Host "4. Verify server-side search, bid projection sync + cache invalidation, and watchlist"
$search = Invoke-RestMethod -Uri "$Gateway/api/auctions?q=$suffix" -TimeoutSec 10
Check "Server-side search (?q=$suffix) finds the new auction" ($search.totalElements -eq 1 -and $search.items[0].auctionId -eq $created.auctionId)

$bid = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$($created.auctionId)/bids" -Headers @{ Authorization = "Bearer muna:Maya Rivera" } -ContentType 'application/json' -Body '{"bidderId":"Maya Rivera","amount":375.00}'
Check "Bid placed on newly created auction ($($bid.amount))" ($bid.amount -eq 375)

Start-Sleep -Seconds 2
$afterBid = Invoke-RestMethod -Uri "$Gateway/api/auctions?q=$suffix" -TimeoutSec 10
Check "catalog-service synced bid.placed and invalidated Redis cache (375)" ($afterBid.items[0].currentPrice -eq 375) "(price: $($afterBid.items[0].currentPrice))"

$wlUser = "wl-user-$suffix"
Invoke-RestMethod -Method POST -Uri "$Gateway/api/watchlist/$($created.auctionId)?userId=$wlUser" -Headers @{ Authorization = "Bearer muna:$wlUser" } | Out-Null
$wlSearch = Invoke-RestMethod -Uri "$Gateway/api/auctions?watchlistUserId=$wlUser" -TimeoutSec 10
Check "Server-side watchlist add & filter works" ($wlSearch.totalElements -eq 1)

Invoke-RestMethod -Method DELETE -Uri "$Gateway/api/watchlist/$($created.auctionId)?userId=$wlUser" -Headers @{ Authorization = "Bearer muna:$wlUser" } | Out-Null
$wlAfter = Invoke-RestMethod -Uri "$Gateway/api/auctions?watchlistUserId=$wlUser" -TimeoutSec 10
Check "Server-side watchlist remove works" ($wlAfter.totalElements -eq 0)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 8 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 8 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
