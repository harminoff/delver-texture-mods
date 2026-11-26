# Converts a Minecraft Java Edition resource pack into a Delver mod.
#
#   .\tools\convert.ps1 MyPack.zip                      # writes out\MC-MyPack
#   .\tools\convert.ps1 MyPack.zip -Install             # writes <Delver>\mods\MC-MyPack
#   .\tools\convert.ps1 MyPack.zip client.jar           # blocks MyPack lacks come from the second pack
#   .\tools\convert.ps1 MyPack.zip -Name Faithful -Size 64 -Map my-mapping.txt
#
# The tool is rebuilt first whenever its source is newer than the jar.
param(
    [Parameter(Mandatory = $true, Position = 0, ValueFromRemainingArguments = $true)][string[]]$Pack,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$Out,
    [string]$Name,
    [int]$Size,
    [string]$Map,
    [switch]$Install
)
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot 'mcpack2delver'
$jar = Join-Path $root 'build\mcpack2delver.jar'
$newest = Get-ChildItem (Join-Path $root 'src') -Recurse -File | Sort-Object LastWriteTime | Select-Object -Last 1
if (-not (Test-Path $jar) -or $newest.LastWriteTime -gt (Get-Item $jar).LastWriteTime) {
    & (Join-Path $PSScriptRoot 'build.ps1')
}

if ($Install) { $Out = Join-Path $GameDir 'mods' }
elseif (-not $Out) { $Out = Join-Path $PSScriptRoot '..\out' }

$toolArgs = @($Pack) + @('--game', $GameDir, '--out', $Out)
if ($Name) { $toolArgs += @('--name', $Name) }
if ($Size) { $toolArgs += @('--size', $Size) }
if ($Map) { $toolArgs += @('--map', $Map) }
& java -jar $jar @toolArgs
exit $LASTEXITCODE
