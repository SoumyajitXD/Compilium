param([Parameter(Mandatory=$true)][string]$OutputDirectory)
$ErrorActionPreference = 'Stop'
$modules = Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1\org.lwjgl'
$jars = foreach ($module in @('lwjgl', 'lwjgl-glfw', 'lwjgl-opengl')) {
    Get-ChildItem -LiteralPath (Join-Path $modules "$module\3.3.1") -Filter '*.jar' -Recurse |
        Where-Object { $_.Name -eq "$module-3.3.1.jar" -or $_.Name -eq "$module-3.3.1-natives-windows.jar" } |
        Select-Object -ExpandProperty FullName
}
if (@($jars).Count -ne 6) { throw 'Expected six cached LWJGL 3.3.1 Java and Windows native jars.' }
$classpath = $jars -join ';'
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$output = (Resolve-Path -LiteralPath $OutputDirectory).Path
$classes = Join-Path $output 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
& javac -encoding UTF-8 -cp $classpath -d $classes (Join-Path $PSScriptRoot 'OpenGLLab.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
& java -cp "$classes;$classpath" OpenGLLab $output
if ($LASTEXITCODE -ne 0) { throw "fixture failed: $LASTEXITCODE" }
