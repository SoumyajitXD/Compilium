param(
    [Parameter(Mandatory = $true)]
    [string]$InstanceDir,
    [Parameter(Mandatory = $false)]
    [string]$OutputDir = (Join-Path (Get-Location) ("manual-evidence-" + (Get-Date -Format "yyyyMMdd-HHmmss")))
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $InstanceDir)) {
    throw "Instance directory not found: $InstanceDir"
}
if (Test-Path -LiteralPath $OutputDir) {
    throw "Output directory already exists (refusing to overwrite): $OutputDir"
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

function Copy-IfExists {
    param([string]$Source, [string]$DestSubdir)
    if (Test-Path -LiteralPath $Source) {
        $dest = Join-Path $OutputDir $DestSubdir
        New-Item -ItemType Directory -Force -Path $dest | Out-Null
        Copy-Item -LiteralPath $Source -Destination $dest -Recurse -Force
    }
}

# 1. Logs & crash reports
Copy-IfExists (Join-Path $InstanceDir "logs\latest.log") "logs"
Copy-IfExists (Join-Path $InstanceDir "logs\debug.log") "logs"
Copy-IfExists (Join-Path $InstanceDir "crash-reports") "crash-reports"

# 2. Configs & Compilium diagnostics
Copy-IfExists (Join-Path $InstanceDir "config\compilium-client.toml") "config"
Copy-IfExists (Join-Path $InstanceDir "config\embeddium-options.json") "config"
Copy-IfExists (Join-Path $InstanceDir "config\oculus.properties") "config"
Copy-IfExists (Join-Path $InstanceDir "options.txt") "config"
Copy-IfExists (Join-Path $InstanceDir "compilium-diagnostics") "compilium-diagnostics"
Copy-IfExists (Join-Path $InstanceDir "compilium-benchmarks") "compilium-benchmarks"

# 3. Screenshots (non-destructive copy)
Copy-IfExists (Join-Path $InstanceDir "screenshots") "screenshots"

# 4. Mods inventory
$modsDir = Join-Path $InstanceDir "mods"
if (Test-Path -LiteralPath $modsDir) {
    $inv = Get-ChildItem -LiteralPath $modsDir -File | ForEach-Object {
        $hash = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash
        [PSCustomObject]@{
            Name = $_.Name
            SizeBytes = $_.Length
            SHA256 = $hash
        }
    }
    $inv | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath (Join-Path $OutputDir "mods-inventory.json") -Encoding UTF8
}

Write-Host "Manual evidence collected cleanly to: $OutputDir"
