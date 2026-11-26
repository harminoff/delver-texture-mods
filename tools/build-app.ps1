# Builds the DelverHD app: dist\DelverHD\DelverHD.jar and DelverHD.bat.
#
# The jar holds the app, the Minecraft pack converter, the compiled code mod loader and the HD Delver mod,
# so it is the one file a player needs. It is built for Java 8 and runs on the Java that comes with Delver.
# None of the game's own code or art goes into it; the game's jar is only compiled against.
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

function Compile([string]$into, [string]$classpath, [string[]]$sourceFolders) {
    $sources = @($sourceFolders | ForEach-Object { Get-ChildItem -Recurse -Filter *.java $_ } | ForEach-Object { $_.FullName })
    New-Item -ItemType Directory -Force $into | Out-Null
    if ($classpath) { & javac -Xlint:-options --release 8 -encoding UTF-8 -cp $classpath -d $into @sources }
    else { & javac -Xlint:-options --release 8 -encoding UTF-8 -d $into @sources }
    if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
}

# The loader, compiled against the game.
Compile (Join-Path $payload 'loader') $gameJar @((Join-Path $PSScriptRoot 'modloader\src'))

# The mod, with its code half compiled, and a line saying which build it is.
& (Join-Path $PSScriptRoot 'build-hd.ps1') -GameDir $GameDir | Out-Null
$mod = Join-Path $payload 'HDDelver'
Copy-Item -Recurse (Join-Path $repo 'mods\HDDelver') $mod
Remove-Item -Recurse -Force (Join-Path $mod 'src')
$stale = Join-Path $mod 'hd-settings.txt'
if (Test-Path $stale) { Remove-Item $stale }
Set-Content -Encoding ascii -Path (Join-Path $mod 'version.txt') -Value ("built " + (Get-Date -Format 'yyyy-MM-dd HH:mm'))

# The app and the converter.
Compile $classes $null @((Join-Path $PSScriptRoot 'delverhd\src'), (Join-Path $PSScriptRoot 'mcpack2delver\src'))
Copy-Item (Join-Path $PSScriptRoot 'mcpack2delver\src\mcpack2delver\mapping.txt') (Join-Path $classes 'mcpack2delver\mapping.txt')

# A running jar can't list its own folders, so the app is given a list.
$index = Get-ChildItem -Recurse -File $payload | ForEach-Object { $_.FullName.Substring($payload.Length + 1).Replace('\', '/') }
[IO.File]::WriteAllLines((Join-Path $payload 'index.txt'), $index)

$dist = Join-Path $repo 'dist\DelverHD'
New-Item -ItemType Directory -Force $dist | Out-Null
$jar = Join-Path $dist 'DelverHD.jar'
if (Test-Path $jar) { Remove-Item -Force $jar }
& jar --create --file $jar --main-class delverhd.App -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }

# Starts the app on Delver's own Java where Steam usually puts it, and otherwise on any Java installed.
$bat = @'
@echo off
set "JAVA=C:\Program Files (x86)\Steam\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe"
if not exist "%JAVA%" set "JAVA=javaw"
start "" "%JAVA%" -jar "%~dp0DelverHD.jar" %*
'@
Set-Content -Encoding ascii -Path (Join-Path $dist 'DelverHD.bat') -Value $bat
Write-Host "Built $jar"
