# Makes test\game: a throwaway copy of Delver with this Delver HD in it, Harminoff's Mod Loader with its Mod Tools, and
# the driver that plays the scripts in tests\ (tools\run-test.ps1). The real game is only read. The copy has no
# steam_appid.txt, so Steam stays off and no Workshop mod is found. Run it again after a change; -Fresh also empties
# the copy's save folder, as for a player who starts Delver HD for the first time.
#
#   .\tools\make-test-copy.ps1 -Loader "..\Delver Mod Loader"     # that project's folder, with its tools\build.ps1 run
#   .\tools\make-test-copy.ps1 -Loader ... -Fresh
#   .\tools\make-test-copy.ps1 -OldLoader                         # as before Harminoff's Mod Loader: the loader inside
#                                                                 #   delver.jar, put there by DelverHD.jar, no Mod Tools
param(
    [string]$Loader,
    [switch]$OldLoader,
    [switch]$Fresh,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if (-not $Loader -and -not $OldLoader) { throw "Pass -Loader <the folder of the Harminoff's Mod Loader project>, or -OldLoader" }
$copy = Join-Path $root 'test\game'
$gameJar = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $gameJar)) { $gameJar = Join-Path $GameDir 'delver.jar' }
& (Join-Path $PSScriptRoot 'build-hd.ps1') -GameDir $GameDir | Out-Null

$save = Join-Path $copy 'save'
if ($Fresh -and (Test-Path -LiteralPath $save)) { Remove-Item -Recurse -Force $save }
New-Item -ItemType Directory -Force $save, (Join-Path $copy 'mods'), (Join-Path $root 'test\shots'), (Join-Path $root 'test\tmp'), (Join-Path $root 'test\home\Downloads') | Out-Null
foreach ($file in 'delver.jar', 'delver.jar.original', 'delver.l4j.ini', 'HarminoffModLoader.jar', 'steam_appid.txt') {
    $old = Join-Path $copy $file
    if (Test-Path -LiteralPath $old) { Remove-Item -Force -LiteralPath $old }
}
Copy-Item $gameJar (Join-Path $copy 'delver.jar')
if (-not (Test-Path (Join-Path $copy 'jre-x64-windows'))) { Copy-Item -Recurse (Join-Path $GameDir 'jre-x64-windows') $copy }
if (-not (Test-Path (Join-Path $save 'options.txt'))) {
    [IO.File]::WriteAllText((Join-Path $save 'options.txt'), "{`n`"fullScreen`": false,`n`"musicVolume`": 0,`n`"sfxVolume`": 0,`n`"fpsLimit`": 60`n}`n")
}

$mods = Join-Path $copy 'mods'
foreach ($name in 'HDDelver', 'HarminoffModLoader', 'ModToolsDriver') {
    if (Test-Path (Join-Path $mods $name)) { Remove-Item -Recurse -Force (Join-Path $mods $name) }
}
$hd = Join-Path $mods 'HDDelver'
New-Item -ItemType Directory -Force $hd | Out-Null
Get-ChildItem -LiteralPath (Join-Path $root 'mods\HDDelver') | Where-Object { $_.Name -notin @('src', 'README.md') } | Copy-Item -Recurse -Destination $hd

if ($OldLoader) {
    & (Join-Path $PSScriptRoot 'build-app.ps1') -GameDir $GameDir | Out-Null
} else {
    $item = Join-Path $Loader 'item'
    if (-not (Test-Path (Join-Path $item 'HarminoffModLoader.jar'))) { throw "$item is not built: run tools\build.ps1 in $Loader" }
    Copy-Item (Join-Path $item 'HarminoffModLoader.jar') $copy
    [IO.File]::WriteAllText((Join-Path $copy 'delver.l4j.ini'), "-javaagent:HarminoffModLoader.jar`r`n")
    Copy-Item -Recurse $item (Join-Path $mods 'HarminoffModLoader')
    # Its driver, which presses, looks and takes pictures as a script says.
    $driver = Join-Path $Loader 'tests\driver'
    $java = Join-Path $mods 'ModToolsDriver\java'
    New-Item -ItemType Directory -Force $java | Out-Null
    $sources = @(Get-ChildItem -Recurse -Filter *.java (Join-Path $driver 'src') | ForEach-Object { $_.FullName })
    & javac -Xlint:-options -XDsuppressNotes --release 8 -encoding UTF-8 -cp "$gameJar;$(Join-Path $PSScriptRoot 'lib\modtools.jar')" -d $java @sources
    if ($LASTEXITCODE -ne 0) { throw "javac failed on the driver" }
    Copy-Item (Join-Path $driver 'java\main.txt') $java
}
Write-Host "The test copy is $copy"
exit 0
