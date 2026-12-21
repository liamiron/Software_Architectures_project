# Automated Coverage Fitness Gate (AGENTS.md guardrail 8):
#   - bidding-service:  >= 95% line coverage
#   - payment-service:  >= 95% line coverage
#   - catalog-service:  >= 85% line coverage
#   - notification-svc: >= 85% line coverage
#   - Aggregated total: >= 85% line coverage
$ErrorActionPreference = 'Stop'

$targets = @(
    @{ Name = 'bidding-service';      Min = 95.0; Path = 'services\bidding-service\build\reports\jacoco\test\jacocoTestReport.xml' },
    @{ Name = 'payment-service';      Min = 95.0; Path = 'services\payment-service\build\reports\jacoco\test\jacocoTestReport.xml' },
    @{ Name = 'notification-service'; Min = 85.0; Path = 'services\notification-service\build\reports\jacoco\test\jacocoTestReport.xml' },
    @{ Name = 'catalog-service';      Min = 85.0; Path = 'services\catalog-service\build\reports\jacoco\test\jacocoTestReport.xml' }
)

$totalCovered = 0
$totalMissed = 0
$failures = 0

Write-Host "=== Aggregated JaCoCo Line Coverage Gate ===" -ForegroundColor Cyan
foreach ($t in $targets) {
    if (-not (Test-Path $t.Path)) {
        Write-Host "  [FAIL] $($t.Name): missing JaCoCo XML report ($($t.Path))" -ForegroundColor Red
        $failures++
        continue
    }
    [xml]$xml = Get-Content $t.Path
    $lineCounter = $xml.report.counter | Where-Object { $_.type -eq 'LINE' } | Select-Object -First 1
    $covered = [int]$lineCounter.covered
    $missed = [int]$lineCounter.missed
    $total = $covered + $missed
    $pct = [math]::Round(100.0 * $covered / $total, 2)
    $totalCovered += $covered
    $totalMissed += $missed

    if ($pct -ge $t.Min) {
        Write-Host ("  [PASS] {0,-22} {1,6:N2}% ({2}/{3}) [gate >= {4}%]" -f $t.Name, $pct, $covered, $total, $t.Min) -ForegroundColor Green
    } else {
        Write-Host ("  [FAIL] {0,-22} {1,6:N2}% ({2}/{3}) [gate >= {4}%]" -f $t.Name, $pct, $covered, $total, $t.Min) -ForegroundColor Red
        $failures++
    }
}

$overallTotal = $totalCovered + $totalMissed
$overallPct = if ($overallTotal -gt 0) { [math]::Round(100.0 * $totalCovered / $overallTotal, 2) } else { 0.0 }
if ($overallPct -ge 85.0) {
    Write-Host ("  [PASS] {0,-22} {1,6:N2}% ({2}/{3}) [gate >= 85%]" -f 'AGGREGATED OVERALL', $overallPct, $totalCovered, $overallTotal) -ForegroundColor Green
} else {
    Write-Host ("  [FAIL] {0,-22} {1,6:N2}% ({2}/{3}) [gate >= 85%]" -f 'AGGREGATED OVERALL', $overallPct, $totalCovered, $overallTotal) -ForegroundColor Red
    $failures++
}

if ($failures -gt 0) { exit 1 }
exit 0
