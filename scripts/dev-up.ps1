<#
.SYNOPSIS
    Starts Postgres (pgvector), SeaweedFS (S3) and Keycloak for local development with Podman.
.DESCRIPTION
    Starts the Podman machine if needed, then each helper service. Safe to run again:
    running containers are left alone and stopped ones are restarted, keeping their data.
    Uses the same images, ports and settings as docker-compose.yml; keep the two in step.
    Override a host port if another project already uses it, e.g.
        $env:POSTGRES_PORT = 5434; .\scripts\dev-up.ps1
.EXAMPLE
    .\scripts\dev-up.ps1
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\podman-common.ps1"

# Defaults avoid the trading-dashboard project's ports, so both can run at once.
$postgresPort = if ($env:POSTGRES_PORT) { $env:POSTGRES_PORT } else { '5433' }
$s3Port = if ($env:S3_PORT) { $env:S3_PORT } else { '8333' }
$keycloakPort = if ($env:KEYCLOAK_PORT) { $env:KEYCLOAK_PORT } else { '8180' }

# Keycloak's image has no curl; ask its management port (9000) with bash's /dev/tcp.
$keycloakReady = 'exec 3<>/dev/tcp/127.0.0.1/9000 && ' +
    'printf ''GET /health/ready HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n'' >&3 && ' +
    'grep -q UP <&3'
# No double quotes in it: Windows PowerShell 5.1 doesn't escape them for native commands.

# Keycloak creates the docassist realm from this file on first start (if the realm already
# exists, the file is skipped; see README for starting over).
$realmDir = (Resolve-Path (Join-Path $PSScriptRoot '..\keycloak')).Path
$realmMount = '/opt/keycloak/data/import'

$services = @(
    @{
        Name  = 'da-postgres'
        Ready = @('pg_isready', '-U', 'docassist', '-d', 'docassist')
        Run   = @(
            '-p', "127.0.0.1:${postgresPort}:5432",
            '-v', 'da-postgres-data:/var/lib/postgresql',
            '-e', 'POSTGRES_DB=docassist',
            '-e', 'POSTGRES_USER=docassist',
            '-e', 'POSTGRES_PASSWORD=docassist',
            'docker.io/pgvector/pgvector:1.0.0-pg18'
        )
    },
    @{
        Name  = 'da-s3'
        Ready = @('curl', '-sf', '-o', '/dev/null', 'http://localhost:8333/healthz')
        Run   = @(
            '-p', "127.0.0.1:${s3Port}:8333",
            '-v', 'da-s3-data:/data',
            # Setting a key turns authentication on; without one, anyone could read and write.
            '-e', 'AWS_ACCESS_KEY_ID=docassist',
            '-e', 'AWS_SECRET_ACCESS_KEY=docassist-secret',
            'docker.io/chrislusf/seaweedfs:4.59',
            'mini', '-dir=/data'
        )
    },
    @{
        Name  = 'da-keycloak'
        Ready = @('bash', '-c', $keycloakReady)
        Run   = @(
            '-p', "127.0.0.1:${keycloakPort}:8080",
            '-v', 'da-keycloak-data:/opt/keycloak/data',
            '-e', 'KC_BOOTSTRAP_ADMIN_USERNAME=admin',
            '-e', 'KC_BOOTSTRAP_ADMIN_PASSWORD=admin',
            '-e', 'KC_HEALTH_ENABLED=true',
            '-e', 'JAVA_OPTS_KC_HEAP=-Xmx512m',
            '--mount', "type=bind,src=$realmDir,dst=$realmMount,ro=true",
            'quay.io/keycloak/keycloak:26.8.4',
            'start-dev', '--import-realm'
        )
    }
)

Start-PodmanMachine

# A Keycloak container from before milestone 4 has no realm file mounted: replace it (its
# data volume, with any users, is kept).
if ((Get-ContainerState 'da-keycloak') -and -not (Test-ContainerMount 'da-keycloak' $realmMount)) {
    Write-Host 'da-keycloak: recreating to mount the realm file'
    Invoke-Podman @('rm', '-f', 'da-keycloak') | Out-Null
}

foreach ($svc in $services) {
    $state = Get-ContainerState $svc.Name
    switch ($state) {
        'running' { Write-Host "$($svc.Name): already running" }
        $null {
            Write-Host "$($svc.Name): creating"
            Invoke-Podman (@('run', '-d', '--name', $svc.Name) + $svc.Run) | Out-Null
        }
        default {
            Write-Host "$($svc.Name): starting (was $state)"
            Invoke-Podman @('start', $svc.Name) | Out-Null
        }
    }
}

foreach ($svc in $services) {
    Wait-ContainerReady -Name $svc.Name -Command $svc.Ready
}

Write-Host ''
Write-Host "Ready. Postgres localhost:$postgresPort (docassist/docassist), S3 http://localhost:$s3Port (docassist/docassist-secret), Keycloak http://localhost:$keycloakPort (admin console admin/admin; app realm 'docassist')."
