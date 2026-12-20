# Milestone 4 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Redis container health & bidding-service readiness"
$ps = docker compose ps --format json | ForEach-Object { $_ | ConvertFrom-Json }
$redisEntry = $ps | Where-Object { $_.Service -eq 'redis' }
Check "redis container is healthy" ($redisEntry -and $redisEntry.Health -eq 'healthy')

$h = Invoke-RestMethod -Uri "$Gateway/health/bidding" -TimeoutSec 10
Check "bidding-service reports redis UP" ($h -and $h.components.redis.status -eq 'UP')

Write-Host "2. Network isolation (api-gateway cannot resolve redis)"
$null = docker compose exec -T api-gateway getent hosts redis 2>&1
Check "api-gateway cannot resolve redis" ($LASTEXITCODE -ne 0)

Write-Host "3. End-to-end WebSocket live update through api-gateway (ws://localhost:8080/ws/auctions/{id})"
$auctionId = [guid]::NewGuid().ToString()
$start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddMinutes(5).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-m4`",`"startingPrice`":100.00,`"reservePrice`":150.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
Check "Seed auction returns 201" (($seedOut | Select-Object -Last 1).Trim() -eq '201')

# Connect via .NET ClientWebSocket to ws://localhost:8080/ws/auctions/{auctionId}
$ws = New-Object System.Net.WebSockets.ClientWebSocket
$cts = New-Object System.Threading.CancellationTokenSource(10000)
try {
    $ws.ConnectAsync([Uri]"ws://localhost:8080/ws/auctions/$auctionId", $cts.Token).GetAwaiter().GetResult()
    Check "WebSocket connected through api-gateway" ($ws.State -eq [System.Net.WebSockets.WebSocketState]::Open)

    $buf = New-Object byte[] 4096
    $seg = New-Object System.ArraySegment[byte](,$buf)

    # Read initial AUCTION_SNAPSHOT
    $r1 = $ws.ReceiveAsync($seg, $cts.Token).GetAwaiter().GetResult()
    $msg1 = [Text.Encoding]::UTF8.GetString($buf, 0, $r1.Count) | ConvertFrom-Json
    Check "Received initial AUCTION_SNAPSHOT" ($msg1.type -eq 'AUCTION_SNAPSHOT' -and $msg1.currentPrice -eq 100)

    # Place a bid via api-gateway HTTP -> expect BID_PLACED over WebSocket
    $bidResp = Invoke-WebRequest -UseBasicParsing -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"ws-buyer","amount":199.00}'
    Check "Bid via api-gateway returns 201" ($bidResp.StatusCode -eq 201)

    $r2 = $ws.ReceiveAsync($seg, $cts.Token).GetAwaiter().GetResult()
    $msg2 = [Text.Encoding]::UTF8.GetString($buf, 0, $r2.Count) | ConvertFrom-Json
    Check "Received live BID_PLACED over WebSocket (price=199, bidder=ws-buyer)" ($msg2.type -eq 'BID_PLACED' -and $msg2.currentPrice -eq 199 -and $msg2.highestBidderId -eq 'ws-buyer')
} catch {
    Check "WebSocket flow completed without error" $false "($($_.Exception.Message))"
} finally {
    if ($ws.State -eq [System.Net.WebSockets.WebSocketState]::Open) {
        $ws.CloseAsync([System.Net.WebSockets.WebSocketCloseStatus]::NormalClosure, "done", [Threading.CancellationToken]::None).GetAwaiter().GetResult()
    }
    $ws.Dispose()
    $cts.Dispose()
}

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 4 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 4 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
