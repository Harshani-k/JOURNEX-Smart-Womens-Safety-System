# ==============================================================================
# JOURNEX - Live Production HTTPS Backend Verification Script
# Usage:
#   .\scripts\verify_production_backend.ps1 -BaseUrl "https://<your-deployed-domain>"
#
# Performs read-only / fail-closed security checks against your deployed HTTPS API.
# Sends NO real emergency SMS and contains NO hardcoded credentials.
# ==============================================================================
param(
    [Parameter(Mandatory = $true)]
    [string]$BaseUrl
)

$ErrorActionPreference = "Stop"
$trimmed = $BaseUrl.Trim().TrimEnd("/")

if (-not $trimmed.StartsWith("https://")) {
    throw "FAILED: Production BaseUrl must use HTTPS (got: $trimmed)"
}
$uri = [System.Uri]$trimmed
$h = $uri.Host.ToLowerInvariant()
if ($h -in @("localhost", "127.0.0.1", "10.0.2.2") -or $h -match "^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)") {
    throw "FAILED: Production BaseUrl cannot be localhost or a private LAN IP ($h)"
}

Write-Host "Verifying JOURNEX Production Backend: $trimmed" -ForegroundColor Cyan

function Check-Status($Name, $Url, $Method = "GET", $Headers = @{}, $Body = $null, $ExpectedCodes = @(200)) {
    try {
        $params = @{
            Uri         = $Url
            Method      = $Method
            Headers     = $Headers
            TimeoutSec  = 20
            UseBasicParsing = $true
        }
        if ($null -ne $Body) {
            $params.ContentType = "application/json"
            $params.Body = $Body
        }
        $resp = Invoke-WebRequest @params
        $code = [int]$resp.StatusCode
        $acao = $resp.Headers["Access-Control-Allow-Origin"]
        if ($ExpectedCodes -contains $code) {
            Write-Host "[PASS] $Name -> HTTP $code (ACAO='$acao')" -ForegroundColor Green
            return $resp
        } else {
            Write-Host "[FAIL] $Name -> HTTP $code (expected: $($ExpectedCodes -join ','))" -ForegroundColor Red
            return $resp
        }
    } catch {
        $we = $_.Exception.Response
        if ($null -ne $we) {
            $code = [int]$we.StatusCode
            $acao = $we.Headers["Access-Control-Allow-Origin"]
            if ($ExpectedCodes -contains $code) {
                Write-Host "[PASS] $Name -> HTTP $code (ACAO='$acao')" -ForegroundColor Green
                return $null
            } else {
                Write-Host "[FAIL] $Name -> HTTP $code (expected: $($ExpectedCodes -join ','))" -ForegroundColor Red
                return $null
            }
        }
        Write-Host "[FAIL] $Name -> $($_.Exception.Message)" -ForegroundColor Red
        return $null
    }
}

# 1. Health & Database check
$health = Check-Status -Name "GET /api/v1/health" -Url "$trimmed/api/v1/health" -ExpectedCodes @(200)
if ($health) {
    $json = $health.Content | ConvertFrom-Json
    Write-Host "       success=$($json.success) | db=$($json.data.database.status)"
    if ($json.data.database.status -ne "healthy") {
        Write-Host "[FAIL] Database is not healthy!" -ForegroundColor Red
    }
}

# 2. Protected routes must return 401 without JWT
Check-Status -Name "GET /api/v1/profile (no JWT)" -Url "$trimmed/api/v1/profile" -ExpectedCodes @(401)
Check-Status -Name "GET /api/v1/contacts (no JWT)" -Url "$trimmed/api/v1/contacts" -ExpectedCodes @(401)
Check-Status -Name "GET /api/v1/journeys/active (no JWT)" -Url "$trimmed/api/v1/journeys/active" -ExpectedCodes @(401)

# 3. CORS must NOT reflect wildcard '*' for untrusted origins
$corsHeaders = @{ "Origin" = "https://untrusted.example" }
$corsResp = Check-Status -Name "CORS untrusted origin check" -Url "$trimmed/api/v1/health" -Headers $corsHeaders -ExpectedCodes @(200)
if ($corsResp -and $corsResp.Headers["Access-Control-Allow-Origin"] -eq "*") {
    Write-Host "[FAIL] Wildcard CORS '*' detected!" -ForegroundColor Red
}

# 4. MSG91 webhook must fail closed (403) when secret token is invalid
Check-Status `
    -Name "POST /api/v1/emergency-events/webhook/msg91 (invalid token)" `
    -Url "$trimmed/api/v1/emergency-events/webhook/msg91" `
    -Method "POST" `
    -Headers @{ "X-MSG91-Signature" = "invalid_probe_token" } `
    -Body '{"request_id":"probe","status":"DELIVERED"}' `
    -ExpectedCodes @(403)

Write-Host "`nDone. For authenticated E2E testing (register/login/journey/check-in/SOS), use a dedicated test account." -ForegroundColor Cyan
