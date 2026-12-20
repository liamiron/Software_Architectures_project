# Milestone 6 end-to-end verification against the running Docker Compose stack.
# Proves full event-driven chain: bidding-service closes auction -> RabbitMQ auction.closed
# -> payment-service initiates checkout -> decline -> retry -> idempotent confirm -> append-only audit.
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Seed a 3-second auction and place a winning bid (reserve met)"
$auctionId = [guid]::NewGuid().ToString()
$start = (Get-Date).ToUniversalTime().AddSeconds(-10).ToString('yyyy-MM-ddTHH:mm:ssZ')
$end = (Get-Date).ToUniversalTime().AddSeconds(3).ToString('yyyy-MM-ddTHH:mm:ssZ')
$seedPayload = "{`"auctionId`":`"$auctionId`",`"artistId`":`"artist-m6`",`"startingPrice`":100.00,`"reservePrice`":150.00,`"startTimeUtc`":`"$start`",`"endTimeUtc`":`"$end`"}"
$seedOut = $seedPayload | docker compose exec -T bidding-service curl -sS -w "`n%{http_code}" -X POST http://localhost:8080/api/internal/auctions -H "Content-Type: application/json" --data-binary '@-'
Check "Seed auction returns 201" (($seedOut | Select-Object -Last 1).Trim() -eq '201')

$bid = Invoke-RestMethod -Method POST -Uri "$Gateway/api/auctions/$auctionId/bids" -ContentType 'application/json' -Body '{"bidderId":"Maya Rivera","amount":200.00}'
Check "Winning bid placed (200.00)" ($bid -and $bid.amount -eq 200)

Write-Host "2. Wait for automatic closing + RabbitMQ auction.closed -> payment-service (6 seconds)..."
Start-Sleep -Seconds 6

$payment = Invoke-RestMethod -Uri "$Gateway/api/payments/auction/$auctionId" -TimeoutSec 10
Check "payment-service created PENDING_CHECKOUT via RabbitMQ" ($payment -and $payment.status -eq 'PENDING_CHECKOUT' -and $payment.winnerId -eq 'Maya Rivera') "(status: $($payment.status))"

Write-Host "3. Simulate card decline -> retry approval -> idempotent repeat confirm"
$declined = Invoke-RestMethod -Method POST -Uri "$Gateway/api/payments/$auctionId/confirm" -ContentType 'application/json' -Body '{"buyerId":"Maya Rivera","paymentMethod":"Test Card 0002 (Decline)"}'
Check "Decline test card sets status FAILED" ($declined -and $declined.status -eq 'FAILED')

$approved = Invoke-RestMethod -Method POST -Uri "$Gateway/api/payments/$auctionId/confirm" -ContentType 'application/json' -Body '{"buyerId":"Maya Rivera","paymentMethod":"Visa 4242"}'
Check "Valid card sets status COMPLETED with MUNA-TX ref" ($approved -and $approved.status -eq 'COMPLETED' -and $approved.providerReference -match '^MUNA-TX-')

$repeat = Invoke-RestMethod -Method POST -Uri "$Gateway/api/payments/$auctionId/confirm" -ContentType 'application/json' -Body '{"buyerId":"Maya Rivera","paymentMethod":"Mastercard 8819"}'
Check "Repeat confirm is idempotent (same providerReference)" ($repeat -and $repeat.providerReference -eq $approved.providerReference)

Write-Host "4. Verify immutable append-only audit log"
$audit = Invoke-RestMethod -Uri "$Gateway/api/payments/auction/$auctionId/audit" -TimeoutSec 10
$transitions = ($audit | ForEach-Object { $_.toStatus }) -join ','
Check "Audit trail recorded PENDING_CHECKOUT,FAILED,COMPLETED" ($transitions -eq 'PENDING_CHECKOUT,FAILED,COMPLETED') "($transitions)"

$null = docker compose exec -T -e PGPASSWORD=payment_pw postgres psql -h 127.0.0.1 -U payment_user -d payment_db -c "DELETE FROM payment_audit_log WHERE auction_id = '$auctionId';" 2>&1
Check "DELETE on payment_audit_log blocked by PostgreSQL trigger" ($LASTEXITCODE -ne 0)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 6 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 6 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
