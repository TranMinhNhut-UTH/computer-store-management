param([switch]$Install)
$ErrorActionPreference='Stop'
$repo=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
if (Get-NetTCPConnection -State Listen -LocalPort 5173 -ErrorAction SilentlyContinue) { throw 'Port 5173 is in use.' }
Push-Location (Join-Path $repo 'frontend')
try {
    if ($Install) { & npm.cmd ci; if ($LASTEXITCODE -ne 0) { throw 'npm ci failed.' } }
    if (!(Test-Path -LiteralPath 'node_modules\vite\bin\vite.js')) { throw 'Install dependencies first: start-frontend.ps1 -Install' }
    & npm.cmd run dev
    if ($LASTEXITCODE -ne 0) { throw 'Frontend exited with an error.' }
} finally { Pop-Location }
