# Compiles Delver HD's code half (mods\HDDelver\src) and the Minecraft pack converter (tools\mcpack2delver) into
# mods\HDDelver\java, where a code mod loader looks for them, writes the settings table (hd-settings-table.txt)
# beside it, and with -Install copies the whole mod into the game.
#
# The windows of the mod's tools are made of the classes of Mod Tools (tools\lib\modtools.jar, made in the repository
# of Harminoff's Mod Loader by its tools\build.ps1 -ApiTo). They are only compiled against: the loader's own Workshop
# item brings them, and none of them may be in ours.
#
#   .\tools\build-hd.ps1
#   .\tools\build-hd.ps1 -Install
param(
    [switch]$Install,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$mod = Join-Path $PSScriptRoot '..\mods\HDDelver'
$jar = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $jar)) { $jar = Join-Path $GameDir 'delver.jar' }
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }

# The settings table for the settings window in the game, written from tools\hd-settings (Settings.java, the one
# place a setting is described) into mods\HDDelver\hd-settings-table.txt.
$settings = Join-Path $PSScriptRoot 'hd-settings\src'
$tableClasses = Join-Path $PSScriptRoot 'hd-settings\build'
if (Test-Path $tableClasses) { Remove-Item -Recurse -Force $tableClasses }
New-Item -ItemType Directory -Force $tableClasses | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -sourcepath $settings -d $tableClasses (Join-Path $settings 'hdsettings\SettingsTable.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed on the settings table with exit code $LASTEXITCODE" }
& java -cp $tableClasses hdsettings.SettingsTable $mod
if ($LASTEXITCODE -ne 0) { throw "the settings table could not be written" }

$out = Join-Path $mod 'java'
foreach ($old in 'hddelver', 'mcpack2delver') {
    $old = Join-Path $out $old
    if (Test-Path $old) { Remove-Item -Recurse -Force $old }
}
$converter = Join-Path $PSScriptRoot 'mcpack2delver\src'
$modTools = Join-Path $PSScriptRoot 'lib\modtools.jar'
$sources = Get-ChildItem -Recurse -Filter *.java (Join-Path $mod 'src'), $converter | ForEach-Object { $_.FullName }
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp "$jar;$modTools" -d $out @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
Copy-Item (Join-Path $converter 'mcpack2delver\mapping.txt') (Join-Path $out 'mcpack2delver\mapping.txt')
Write-Host "Built $out"

if ($Install) {
    $target = Join-Path $GameDir 'mods\HDDelver'
    # The settings chosen are in the game's save folder: the mod puts them into the fresh copy as the game starts.
    if (Test-Path $target) { Remove-Item -Recurse -Force $target }
    Copy-Item -Recurse $mod $target
    Write-Host "Installed to $target"
}
