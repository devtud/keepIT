#requires -Version 5
# Builds the single-container keepIT image for Unraid (linux/amd64) and pushes it to GitHub's registry.
#
# Always pushes the :dev tag — never :latest. Release tags (:X.Y.Z, :latest) come exclusively
# from the GitHub release workflow (.github/workflows/release.yml), so a manual push can't
# clobber what production pulls.
#
# Prerequisites (one-time):
#   docker login ghcr.io         # as devtud, with a token that may write packages
#   docker buildx version        # buildx ships with Docker Desktop
#
# Usage:
#   ./deploy/build-and-push.ps1                  # builds & pushes ghcr.io/devtud/keepit:dev
#   ./deploy/build-and-push.ps1 -Tag mybranch    # also tags/pushes :mybranch alongside :dev

param(
    [string]$Image = 'ghcr.io/devtud/keepit',
    [string]$Tag   = 'dev'
)

$ErrorActionPreference = 'Stop'

if ($Tag -eq 'latest') {
    throw 'Refusing to push :latest — that tag is owned by the release workflow.'
}

# Repo root is the parent of this script's folder; build context must be the repo root.
$root = Resolve-Path (Join-Path $PSScriptRoot '..')
Push-Location $root
try {
    $tags = @("${Image}:dev")
    if ($Tag -ne 'dev') { $tags += "${Image}:$Tag" }
    $tagArgs = $tags | ForEach-Object { @('-t', $_) } | ForEach-Object { $_ }

    Write-Host "Building and pushing $($tags -join ', ') for linux/amd64 (Unraid)..." -ForegroundColor Cyan
    docker buildx build --platform linux/amd64 -f deploy/Dockerfile @tagArgs `
        --push .
    if ($LASTEXITCODE -ne 0) { throw "docker buildx build failed with exit code $LASTEXITCODE" }

    Write-Host "Done. On Unraid, pull/refresh: ${Image}:$Tag" -ForegroundColor Green
}
finally {
    Pop-Location
}
