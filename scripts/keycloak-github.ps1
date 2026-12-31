<#
.SYNOPSIS
    Adds (or updates) "Sign in with GitHub" in the local Keycloak's docassist realm.
.DESCRIPTION
    Needs a GitHub OAuth app (GitHub > Settings > Developer settings > OAuth Apps > New):
        Homepage URL:               http://localhost:4201
        Authorization callback URL: http://localhost:8180/realms/docassist/broker/github/endpoint
    Its client ID and a client secret go in environment variables, never in a file:
        $env:GITHUB_CLIENT_ID = '...'; $env:GITHUB_CLIENT_SECRET = '...'
    Safe to run again. Keycloak keeps the secret in its own database (the da-keycloak-data volume).
.EXAMPLE
    .\scripts\keycloak-github.ps1
.EXAMPLE
    .\scripts\keycloak-github.ps1 -Remove
#>
[CmdletBinding()]
param(
    [switch] $Remove,
    [string] $KeycloakUrl = $(if ($env:KEYCLOAK_PORT) { "http://localhost:$($env:KEYCLOAK_PORT)" } else { 'http://localhost:8180' })
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$admin = Invoke-RestMethod -Method Post -Uri "$KeycloakUrl/realms/master/protocol/openid-connect/token" -Body @{
    grant_type = 'password'; client_id = 'admin-cli'; username = 'admin'; password = 'admin'
}
$headers = @{ Authorization = "Bearer $($admin.access_token)" }
$base = "$KeycloakUrl/admin/realms/docassist/identity-provider/instances"

$exists = $true
try {
    Invoke-RestMethod -Uri "$base/github" -Headers $headers | Out-Null
} catch {
    if ($_.Exception.Response.StatusCode.value__ -ne 404) { throw }
    $exists = $false
}

if ($Remove) {
    if ($exists) {
        Invoke-RestMethod -Method Delete -Uri "$base/github" -Headers $headers | Out-Null
        Write-Host 'GitHub sign-in removed.'
    } else {
        Write-Host 'GitHub sign-in was not set up; nothing to remove.'
    }
    return
}

if (-not $env:GITHUB_CLIENT_ID -or -not $env:GITHUB_CLIENT_SECRET) {
    throw 'Set $env:GITHUB_CLIENT_ID and $env:GITHUB_CLIENT_SECRET first (see the help: Get-Help .\scripts\keycloak-github.ps1).'
}

$provider = @{
    alias                     = 'github'
    displayName               = 'GitHub'
    providerId                = 'github'
    enabled                   = $true
    # GitHub has already checked the address, so don't ask the user to verify it again
    trustEmail                = $true
    storeToken                = $false
    firstBrokerLoginFlowAlias = 'first broker login'
    config                    = @{
        clientId     = $env:GITHUB_CLIENT_ID
        clientSecret = $env:GITHUB_CLIENT_SECRET
        defaultScope = 'user:email'
        syncMode     = 'IMPORT'
    }
} | ConvertTo-Json -Depth 4

if ($exists) {
    Invoke-RestMethod -Method Put -Uri "$base/github" -Headers $headers -ContentType 'application/json' -Body $provider | Out-Null
    Write-Host 'GitHub sign-in updated.'
} else {
    Invoke-RestMethod -Method Post -Uri $base -Headers $headers -ContentType 'application/json' -Body $provider | Out-Null
    Write-Host 'GitHub sign-in added. The Keycloak login page now shows a GitHub button.'
}
