# Builds dist\DelverHD\DelverHD.jar, the small launcher that old Steam launch options start Delver with
# (tools\delverhd). It holds its own few classes and the compiled code mod loader (tools\modloader), and is built
# for Java 8, because it runs on the Java that comes with Delver. None of the game's own code or art goes into it;
# the game's jar is only compiled against.
#
#   .\tools\build-app.ps1
#   .\tools\build-app.ps1 -GameDir "D:\Steam\steamapps\common\Delver"
#
# It needs a JDK (javac and jar) on the PATH and a copy of Delver to compile against.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$gameJar = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $gameJar)) { $gameJar = Join-Path $GameDir 'delver.jar' }
if (-not (Test-Path -LiteralPath $gameJar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }

$build = Join-Path $PSScriptRoot 'delverhd\build'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
$classes = Join-Path $build 'classes'
$payload = Join-Path $classes 'payload'
New-Item -ItemType Directory -Force $payload | Out-Null

function Compile([string]$into, [string]$classpath, [string]$sourceFolder) {
    $sources = @(Get-ChildItem -Recurse -Filter *.java $sourceFolder | ForEach-Object { $_.FullName })
    New-Item -ItemType Directory -Force $into | Out-Null
    if ($classpath) { & javac -Xlint:-options --release 8 -encoding UTF-8 -cp $classpath -d $into @sources }
    else { & javac -Xlint:-options --release 8 -encoding UTF-8 -d $into @sources }
    if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
}

# The loader, compiled against the game.
Compile (Join-Path $payload 'loader') $gameJar (Join-Path $PSScriptRoot 'modloader\src')
Compile $classes $null (Join-Path $PSScriptRoot 'delverhd\src')

# A running jar can't list its own folders, so it is given a list.
$index = Get-ChildItem -Recurse -File $payload | ForEach-Object { $_.FullName.Substring($payload.Length + 1).Replace('\', '/') }
[IO.File]::WriteAllLines((Join-Path $payload 'index.txt'), $index)

$dist = Join-Path $repo 'dist\DelverHD'
New-Item -ItemType Directory -Force $dist | Out-Null
$jar = Join-Path $dist 'DelverHD.jar'
if (Test-Path $jar) { Remove-Item -Force $jar }
& jar --create --file $jar --main-class delverhd.App -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
Write-Host "Built $jar"
