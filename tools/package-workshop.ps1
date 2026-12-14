# Makes the folder to upload to the Steam Workshop: Delver HD as players get it.
#
#   .\tools\package-workshop.ps1                  # writes dist\Workshop\HDDelver and checks it
#   .\tools\package-workshop.ps1 -OutDir D:\up    # somewhere else
#
# What goes in: the mod as the DelverHD app carries it (shaders, data, the compiled code, version.txt, the
# settings table; not the source), modPreview.png, a README for players, the changelog, and a DelverHD folder holding the app and a .bat that
# opens it. The app is what Steam's launch option runs (see workshop\description.txt).
#
# Upload it from DelvEdit: File > Upload Mod to Workshop, pick this folder, choose its modPreview.png. The
# first upload writes modInfo.json into this folder with the item's id: copy it to mods\HDDelver and commit
# it, so later uploads update the same item (this script carries it over until you do). Steps in
# workshop\UPLOAD.md.
param(
    [string]$OutDir,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $repo 'dist\Workshop\HDDelver' }

Push-Location $repo
try {
    $dirty = git status --porcelain -- mods/HDDelver tools/delverhd tools/modloader tools/mcpack2delver workshop
    if ($dirty) {
        Write-Host "Note: there are changes not committed; they ARE in this build (it is made from the working copy):"
        $dirty | ForEach-Object { Write-Host "   $_" }
    }
} finally {
    Pop-Location
}

# The Workshop id from an earlier upload, if it isn't committed yet.
$kept = $null
foreach ($candidate in @((Join-Path $repo 'mods\HDDelver\modInfo.json'), (Join-Path $OutDir 'modInfo.json'))) {
    if (Test-Path -LiteralPath $candidate) { $kept = Get-Content -LiteralPath $candidate -Raw; break }
}

# The app, with the mod inside it, built afresh; the mod is taken from inside it, so the two are the same build.
& (Join-Path $PSScriptRoot 'build-app.ps1') -GameDir $GameDir | Out-Null
$jar = Join-Path $repo 'dist\DelverHD\DelverHD.jar'
$work = Join-Path ([IO.Path]::GetTempPath()) ("hddelver-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $work | Out-Null
Push-Location $work
try {
    & jar xf $jar payload/HDDelver
    if ($LASTEXITCODE -ne 0) { throw "could not read the mod out of $jar" }
} finally {
    Pop-Location
}

if (Test-Path -LiteralPath $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
Copy-Item -Recurse -Path (Join-Path $work 'payload\HDDelver\*') -Destination $OutDir
Remove-Item -LiteralPath $work -Recurse -Force
# The long README is for people working on the mod (the app keeps it); players get README.txt.
foreach ($leftover in @('dev-tools.txt', 'hd-settings.txt', 'README.md')) {
    $p = Join-Path $OutDir $leftover
    if (Test-Path -LiteralPath $p) { Remove-Item -LiteralPath $p }
}
Copy-Item (Join-Path $repo 'mods\HDDelver\modPreview.png') $OutDir
Copy-Item (Join-Path $repo 'workshop\files\README.txt') $OutDir
Copy-Item (Join-Path $repo 'CHANGELOG.md') (Join-Path $OutDir 'CHANGELOG.txt')
$app = Join-Path $OutDir 'DelverHD'
New-Item -ItemType Directory -Force $app | Out-Null
Copy-Item $jar $app
# Batch files need Windows line endings, whatever git's line-ending setting made of this one.
$bat = Get-Content -LiteralPath (Join-Path $repo 'workshop\files\DelverHD\Delver HD settings.bat')
[IO.File]::WriteAllText((Join-Path $app 'Delver HD settings.bat'), (($bat -join "`r`n") + "`r`n"))
if ($kept) { [IO.File]::WriteAllText((Join-Path $OutDir 'modInfo.json'), $kept) }

# Checks: what must be there, what mustn't, and that the shaders build.
$problems = @()
foreach ($must in @('java\main.txt', 'java\hddelver\Main.class', 'shaders\post_filter_hd.frag', 'data\shaders.dat', 'version.txt', 'hd-settings-table.txt',
                    'modPreview.png', 'README.txt', 'CHANGELOG.txt', 'DelverHD\DelverHD.jar', 'DelverHD\Delver HD settings.bat')) {
    if (-not (Test-Path -LiteralPath (Join-Path $OutDir $must))) { $problems += "missing $must" }
}
if (Test-Path -LiteralPath (Join-Path $OutDir 'src')) { $problems += "the source folder got in" }
$size = (Get-ChildItem -Recurse -File $OutDir | Measure-Object Length -Sum).Sum
& (Join-Path $PSScriptRoot 'check-shaders.ps1') $OutDir | Out-Null
if ($LASTEXITCODE -ne 0) { $problems += "a shader doesn't build (run tools\check-shaders.ps1 $OutDir)" }

Write-Host ""
Write-Host "Upload folder: $OutDir"
Write-Host ("Size: {0:N0} KB in {1} files" -f ($size / 1KB), (Get-ChildItem -Recurse -File $OutDir).Count)
Write-Host ("Build: " + (Get-Content (Join-Path $OutDir 'version.txt') -Raw).Trim())
if ($kept) { Write-Host "Workshop item: $(($kept -replace '\s', ''))" } else { Write-Host "Workshop item: none yet (the first upload makes one)" }
if ($problems.Count -gt 0) {
    $problems | ForEach-Object { Write-Host "PROBLEM: $_" }
    exit 1
}
Write-Host "Checked: everything is there, no source, the shaders build."
