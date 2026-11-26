# Switches code mods on in Delver, or off again.
#
# Delver 1.08 only loads data, art and shaders from mods. This adds two small classes to delver.jar and
# makes one of them the game's starting point; it fills in a hook the game still has and then starts the
# game as usual. No class of the game is changed. From then on a mod's "java" folder is loaded as code
# (see tools\modloader\src). Code mods are not sandboxed: only enable mods you trust.
#
#   .\tools\install-loader.ps1               # install (keeps delver.jar.original as the backup)
#   .\tools\install-loader.ps1 -Uninstall    # put the original jar back
#
# Steam's "verify integrity of game files" also puts the original back; run this again afterwards.
param(
    [switch]$Uninstall,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$jar = Join-Path $GameDir 'delver.jar'
$backup = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }
if (Get-Process -Name delver -ErrorAction SilentlyContinue) { throw "Delver is running; close it first." }

if ($Uninstall) {
    if (-not (Test-Path -LiteralPath $backup)) { throw "No backup at $backup; use Steam's 'verify integrity of game files' instead." }
    Copy-Item -LiteralPath $backup -Destination $jar -Force
    Remove-Item -LiteralPath $backup
    Write-Host "The original delver.jar is back; code mods are off."
    exit 0
}

$src = Join-Path $PSScriptRoot 'modloader\src'
$classes = Join-Path $PSScriptRoot 'modloader\build'
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force $classes | Out-Null

# Always build against, and patch a copy of, the untouched jar.
if (-not (Test-Path -LiteralPath $backup)) { Copy-Item -LiteralPath $jar -Destination $backup }
$sources = Get-ChildItem -Recurse -Filter *.java $src | ForEach-Object { $_.FullName }
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $backup -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

$work = Join-Path $classes '..\delver-patched.jar'
Copy-Item -LiteralPath $backup -Destination $work -Force
& jar ufe $work delvermods.loader.Boot -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
Copy-Item -LiteralPath $work -Destination $jar -Force
Remove-Item -LiteralPath $work
Write-Host "Code mods are on. The untouched jar is kept at $backup."
