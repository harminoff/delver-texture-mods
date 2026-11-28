# Compiles HD Delver's code half (mods\HDDelver\src) into mods\HDDelver\java, where a code mod loader
# looks for it, and with -Install copies the whole mod into the game.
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

$out = Join-Path $mod 'java'
$old = Join-Path $out 'hddelver'
if (Test-Path $old) { Remove-Item -Recurse -Force $old }
$sources = Get-ChildItem -Recurse -Filter *.java (Join-Path $mod 'src') | ForEach-Object { $_.FullName }
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $out @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
Write-Host "Built $out"

if ($Install) {
    $target = Join-Path $GameDir 'mods\HDDelver'
    # What was chosen in the DelverHD app is kept, as the app's own install keeps it.
    $settings = Join-Path $target 'hd-settings.txt'
    $kept = if (Test-Path $settings) { Get-Content -Raw $settings } else { $null }
    if (Test-Path $target) { Remove-Item -Recurse -Force $target }
    Copy-Item -Recurse $mod $target
    if ($null -ne $kept) { [IO.File]::WriteAllText($settings, $kept) }
    Write-Host "Installed to $target"
}
