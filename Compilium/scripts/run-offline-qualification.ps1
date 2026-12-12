param(
    [Parameter(Mandatory = $false)]
    [string]$Java17Home = $env:JAVA_HOME,
    [Parameter(Mandatory = $false)]
    [string]$OutputDir = (Join-Path $PSScriptRoot "..\..\outputs-qualification")
)

$ErrorActionPreference = 'Stop'
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$GenesisDir = Join-Path $RepoRoot "genesis-renderer"

if (-not [string]::IsNullOrWhiteSpace($Java17Home) -and (Test-Path -LiteralPath $Java17Home)) {
    $env:JAVA_HOME = $Java17Home
    $env:PATH = "$Java17Home\bin;$env:PATH"
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

Write-Host "=== 1. Running genesis-renderer JUnit 5 suite & reobfJar ==="
Push-Location $GenesisDir
try {
    & .\gradlew.bat test reobfJar --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "genesis-renderer test/reobfJar failed" }

    Write-Host "=== 2. Running offline JVM benchmarks ==="
    & .\gradlew.bat runOfflineBenchmarks --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "runOfflineBenchmarks failed" }
} finally {
    Pop-Location
}

Write-Host "=== 3. Running Python unit tests ==="
Push-Location $RepoRoot
try {
    python -m unittest discover -s "scripts" -p "test_*.py" -v
    if ($LASTEXITCODE -ne 0) { throw "scripts unit tests failed" }
    python -m unittest discover -s "scripts\tests" -p "test_*.py" -v
    if ($LASTEXITCODE -ne 0) { throw "scripts/tests unit tests failed" }
} finally {
    Pop-Location
}

Write-Host "=== 4. Running OpenGL 3.3 laboratory ==="
& powershell -ExecutionPolicy Bypass -File (Join-Path $RepoRoot "tools\opengl-lab\run.ps1") -OutputDirectory (Join-Path $OutputDir "opengl-captures")
if ($LASTEXITCODE -ne 0) { throw "OpenGL lab failed" }

Write-Host "Offline qualification complete. Outputs in: $OutputDir"
