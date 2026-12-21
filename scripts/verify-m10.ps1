# Milestone 10 end-to-end verification against the running Docker Compose stack.
# Proves persisted collector profiles in catalog_db via api-gateway:
#   1. GET /api/profiles returns seeded default profiles
#   2. POST /api/profiles creates and persists a new username-only profile
#   3. Case-insensitive duplicate returns the same profile idempotently
#   4. Blank displayName is rejected with 400
$ErrorActionPreference = 'Continue'
$Gateway = 'http://localhost:8080'
$failures = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "  [PASS] $name" -ForegroundColor Green }
    else { Write-Host "  [FAIL] $name $detail" -ForegroundColor Red; $script:failures++ }
}

Write-Host "1. Verify seeded default collector profiles"
$profiles = Invoke-RestMethod -Uri "$Gateway/api/profiles" -TimeoutSec 10
$names = $profiles | ForEach-Object { $_.displayName }
Check "Default seeded profiles present (Maya Rivera, Daniel Cohen, Elena Rostova)" (($names -contains 'Maya Rivera') -and ($names -contains 'Daniel Cohen') -and ($names -contains 'Elena Rostova'))

Write-Host "2. Create a new profile and verify persistence & idempotency"
$newName = "Noa Levi $([guid]::NewGuid().ToString().Substring(0,5))"
$created = Invoke-RestMethod -Method POST -Uri "$Gateway/api/profiles" -ContentType 'application/json' -Body "{`"displayName`":`"$newName`"}"
Check "POST /api/profiles created profile ($newName)" ($null -ne $created.id -and $created.displayName -eq $newName)

$afterList = Invoke-RestMethod -Uri "$Gateway/api/profiles" -TimeoutSec 10
$found = $afterList | Where-Object { $_.id -eq $created.id } | Select-Object -First 1
Check "New profile persisted in GET /api/profiles" ($null -ne $found)

$dup = Invoke-RestMethod -Method POST -Uri "$Gateway/api/profiles" -ContentType 'application/json' -Body "{`"displayName`":`"$($newName.ToLower())`"}"
Check "Duplicate profile name returns existing profile idempotently" ($dup.id -eq $created.id)

$badStatus = 0
try {
    Invoke-WebRequest -Method POST -Uri "$Gateway/api/profiles" -ContentType 'application/json' -Body '{"displayName":"   "}' -UseBasicParsing -ErrorAction Stop | Out-Null
} catch {
    $badStatus = [int]$_.Exception.Response.StatusCode
}
Check "Blank profile name rejected with 400" ($badStatus -eq 400) "(status: $badStatus)"

Write-Host ""
if ($failures -eq 0) { Write-Host "Milestone 10 verification PASSED" -ForegroundColor Green; exit 0 }
Write-Host "Milestone 10 verification FAILED ($failures check(s))" -ForegroundColor Red; exit 1
