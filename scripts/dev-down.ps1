<#
.SYNOPSIS
    Stops the local Postgres, SeaweedFS and Keycloak containers started by dev-up.ps1.
.DESCRIPTION
    Containers are stopped, not removed, so they keep their data.
    Use -StopMachine to also stop the Podman machine and free its memory
    (this also stops other projects' containers running in it).
.EXAMPLE
    .\scripts\dev-down.ps1
.EXAMPLE
    .\scripts\dev-down.ps1 -StopMachine
#>
[CmdletBinding()]
param(
    [switch] $StopMachine
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\podman-common.ps1"

if (-not (Test-PodmanMachineRunning)) {
    Write-Host 'Podman machine is not running; nothing to stop.'
    return
}

foreach ($name in @('da-postgres', 'da-s3', 'da-keycloak')) {
    if ((Get-ContainerState $name) -eq 'running') {
        Write-Host "${name}: stopping"
        Invoke-Podman @('stop', $name) | Out-Null
    } else {
        Write-Host "${name}: not running"
    }
}

if ($StopMachine) {
    Write-Host 'Stopping Podman machine'
    Invoke-Podman @('machine', 'stop') | Out-Null
}
