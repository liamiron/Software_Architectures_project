# Milestone 1 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait
# Exits non-zero if any check fails.
# 'Continue' on purpose: several checks EXPECT native commands to fail (stderr must not throw).
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$Services = 'catalog', 'bidding', 'notification', 'payment'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

function Get-Health([string]$url) {
    try { return Invoke-RestMethod -Uri $url -TimeoutSec 10 }
    catch {
        $resp = $_.Exception.Response
        if ($resp) { return (New-Object IO.StreamReader $resp.GetResponseStream()).ReadToEnd() | ConvertFrom-Json }
        return $null
    }
}

Write-Host "1. Container health (docker compose ps)"
$ps = docker compose ps --format json | ForEach-Object { $_ | ConvertFrom-Json }
foreach ($c in 'postgres', 'rabbitmq', 'api-gateway', 'catalog-service', 'bidding-service', 'notification-service', 'payment-service') {
    $entry = $ps | Where-Object { $_.Service -eq $c }
    Check "$c is healthy" ($entry -and $entry.Health -eq 'healthy') "(state: $($entry.State) / $($entry.Health))"
}

Write-Host "2. Gateway health"
$gw = Get-Health "$Gateway/actuator/health"
Check "api-gateway /actuator/health is UP" ($gw -and $gw.status -eq 'UP')

Write-Host "3. Service health through the gateway (own DB + broker)"
foreach ($s in $Services) {
    $h = Get-Health "$Gateway/health/$s"
    Check "$s overall UP"  ($h -and $h.status -eq 'UP') "($($h.status))"
    Check "$s db UP"       ($h -and $h.components.db.status -eq 'UP')
    Check "$s rabbit UP"   ($h -and $h.components.rabbit.status -eq 'UP')
}

Write-Host "4. Database isolation (each role may only connect to its own database)"
foreach ($role in $Services) {
    foreach ($db in $Services) {
        $null = docker compose exec -T -e "PGPASSWORD=$($role)_pw" postgres `
            psql -h 127.0.0.1 -U "$($role)_user" -d "$($db)_db" -tAc 'SELECT 1' 2>&1
        $connected = ($LASTEXITCODE -eq 0)
        if ($role -eq $db) { Check "$($role)_user -> $($db)_db allowed" $connected }
        else { Check "$($role)_user -> $($db)_db denied" (-not $connected) }
    }
}

Write-Host "5. Broker topology"
$exchanges = docker compose exec -T rabbitmq rabbitmqctl -q list_exchanges -p auction name type
$queues = docker compose exec -T rabbitmq rabbitmqctl -q list_queues -p auction name
Check "exchange auction.events (topic)"     (($exchanges -join "`n") -match 'auction\.events\s+topic')
Check "exchange auction.events.dlx (topic)" (($exchanges -join "`n") -match 'auction\.events\.dlx\s+topic')
Check "queue auction.events.dlq"            (($queues -join "`n") -match 'auction\.events\.dlq')

Write-Host "6. Network isolation (gateway cannot reach the data network)"
$null = docker compose exec -T api-gateway getent hosts postgres 2>&1
Check "api-gateway cannot resolve postgres" ($LASTEXITCODE -ne 0)
$null = docker compose exec -T api-gateway getent hosts rabbitmq 2>&1
Check "api-gateway cannot resolve rabbitmq" ($LASTEXITCODE -ne 0)

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 1 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 1 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
