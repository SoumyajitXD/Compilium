param(
    [Parameter(Mandatory)][ValidateSet('list','start','stop','summary','frames')][string]$Action,
    [int]$ProcessId = 0,
    [string]$File,
    [string]$JdkBin = '',
    [string]$PresentMon = '',
    [int]$Seconds = 60
)
$ErrorActionPreference = 'Stop'
function Tool([string]$Name) {
    if ($JdkBin) { $p = Join-Path $JdkBin ($Name + '.exe'); if (!(Test-Path -LiteralPath $p -PathType Leaf)) { throw "Missing $Name in JdkBin" }; return $p }
    $c = Get-Command ($Name + '.exe') -ErrorAction Stop
    return $c.Source
}
function MinecraftProcesses {
    @(Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" | Where-Object { $_.CommandLine -match '(?i)(net\.minecraft\.client\.main\.Main|--launchTarget\s+forgeclient)' })
}
function Target {
    $candidates = @(MinecraftProcesses)
    if ($ProcessId -ne 0) { $candidates = @($candidates | Where-Object { $_.ProcessId -eq $ProcessId }) }
    if ($candidates.Count -ne 1) { throw "Expected exactly one matching Minecraft client; found $($candidates.Count). Run -Action list and specify -ProcessId." }
    return [int]$candidates[0].ProcessId
}
function OutputPath {
    if (!$File) { throw '-File is required.' }
    $path = [IO.Path]::GetFullPath($File)
    if ($path.Contains('"') -or $path.Contains("`n") -or $path.Contains("`r")) { throw 'Invalid file path.' }
    return $path
}
switch ($Action) {
    'list' { MinecraftProcesses | Select-Object ProcessId, Name, CreationDate | Format-Table; break }
    'start' {
        $pidValue = Target
        & (Tool 'jcmd') $pidValue 'JFR.start' 'name=CompiliumDiagnostic' 'settings=profile' 'disk=true'
        if ($LASTEXITCODE -ne 0) { throw 'JFR start failed.' }
        break
    }
    'stop' {
        $pidValue = Target; $path = OutputPath
        if (Test-Path -LiteralPath $path) { throw 'Refusing to overwrite existing recording.' }
        if (!(Test-Path -LiteralPath (Split-Path -Parent $path) -PathType Container)) { throw 'Output directory does not exist.' }
        & (Tool 'jcmd') $pidValue 'JFR.stop' 'name=CompiliumDiagnostic' "filename=`"$path`""
        if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $path -PathType Leaf)) { throw 'JFR stop/export failed; inspect jcmd output.' }
        break
    }
    'summary' {
        $path = OutputPath
        if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw 'Recording not found.' }
        & (Tool 'jfr') 'summary' $path
        if ($LASTEXITCODE -ne 0) { throw 'JFR summary failed.' }
        break
    }
    'frames' {
        $pidValue = Target; $path = OutputPath
        if (!$PresentMon -or !(Test-Path -LiteralPath $PresentMon -PathType Leaf)) { throw 'Provide the path to PresentMon with -PresentMon.' }
        if (Test-Path -LiteralPath $path) { throw 'Refusing to overwrite frame output.' }
        if ($Seconds -lt 1) { throw 'Seconds must be positive.' }
        & $PresentMon '--process_id' $pidValue '--timed' $Seconds '--output_file' $path '--v2_metrics'
        if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $path -PathType Leaf)) { throw 'PresentMon capture failed.' }
        break
    }
}
