# Makes the folder to upload to the Steam Workshop: Delver HD as players get it.
#
#   .\tools\package-workshop.ps1                  # writes dist\Workshop\HDDelver and checks it
#   .\tools\package-workshop.ps1 -OutDir D:\up    # somewhere else
#
# What goes in: the mod (shaders, data, the compiled code with the pack converter in it, the list of its Mod Tools,
# the settings table; not the source), version.txt, modPreview.png, a README for players, the changelog, and
# DelverHD\DelverHD.jar. That jar is in the launch options of everybody who set Delver HD up before Harminoff's Mod
# Loader: it is always there, at this place, or their Delver does not start.
#
# Lines of workshop\files\README.txt and workshop\description.txt that start with ";;" are notes for whoever edits
# them: they are left out of what players see. {LOADER_ID} in them is the Workshop id of Harminoff's Mod Loader, from
# workshop\loader-id.txt: while that is empty the folder is made, for trying, but tools\upload-workshop.ps1 won't
# upload it.
#
# Upload it with tools\upload-workshop.ps1, or from DelvEdit: File > Upload Mod to Workshop, pick this folder, choose
# its modPreview.png. Steps in workshop\UPLOAD.md.
param(
    [string]$OutDir,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $repo 'dist\Workshop\HDDelver' }

Push-Location $repo
try {
    $dirty = git status --porcelain -- mods/HDDelver tools/delverhd tools/hd-settings tools/modloader tools/mcpack2delver tools/lib workshop CHANGELOG.md
    if ($dirty) {
        Write-Host "Note: there are changes not committed; they ARE in this build (it is made from the working copy):"
        $dirty | ForEach-Object { Write-Host "   $_" }
    }
} finally {
    Pop-Location
}

# The Workshop id from an earlier upload, if it isn't committed yet.
$mod = Join-Path $repo 'mods\HDDelver'
$kept = $null
foreach ($candidate in @((Join-Path $mod 'modInfo.json'), (Join-Path $OutDir 'modInfo.json'))) {
    if (Test-Path -LiteralPath $candidate) { $kept = Get-Content -LiteralPath $candidate -Raw; break }
}
$loaderId = & (Join-Path $PSScriptRoot 'workshop\loader-id.ps1')

# Both built afresh, so what goes up is what the code is now.
& (Join-Path $PSScriptRoot 'build-hd.ps1') -GameDir $GameDir | Out-Null
& (Join-Path $PSScriptRoot 'build-app.ps1') -GameDir $GameDir | Out-Null

if (Test-Path -LiteralPath $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $OutDir 'DelverHD') | Out-Null
# The long README is for people working on the mod; players get README.txt.
Get-ChildItem -LiteralPath $mod | Where-Object { $_.Name -notin @('src', 'README.md', 'dev-tools.txt', 'hd-settings.txt') } |
    Copy-Item -Recurse -Destination $OutDir
Copy-Item (Join-Path $repo 'dist\DelverHD\DelverHD.jar') (Join-Path $OutDir 'DelverHD')
Copy-Item (Join-Path $repo 'CHANGELOG.md') (Join-Path $OutDir 'CHANGELOG.txt')
$utf8 = New-Object System.Text.UTF8Encoding($false)
$lines = [IO.File]::ReadAllLines((Join-Path $repo 'workshop\files\README.txt')) | Where-Object { $_ -notmatch '^\s*;;' }
$readme = ($lines -join "`r`n").Trim() + "`r`n"
if ($loaderId) { $readme = $readme.Replace('{LOADER_ID}', $loaderId) }
[IO.File]::WriteAllText((Join-Path $OutDir 'README.txt'), $readme, $utf8)
Set-Content -Encoding ascii -Path (Join-Path $OutDir 'version.txt') -Value ("built " + (Get-Date -Format 'yyyy-MM-dd HH:mm'))
if ($kept) { [IO.File]::WriteAllText((Join-Path $OutDir 'modInfo.json'), $kept) }

# Checks: what must be there, what mustn't, and that the shaders build.
$problems = @()
foreach ($must in @('java\main.txt', 'java\hddelver\Main.class', 'java\hddelver\PacksWindow.class', 'java\mcpack2delver\Main.class', 'java\mcpack2delver\mapping.txt',
                    'tools\modtools.json', 'shaders\post_filter_hd.frag', 'data\shaders.dat', 'version.txt', 'hd-settings-table.txt',
                    'modPreview.png', 'README.txt', 'CHANGELOG.txt', 'DelverHD\DelverHD.jar')) {
    if (-not (Test-Path -LiteralPath (Join-Path $OutDir $must))) { $problems += "missing $must" }
}
if (Test-Path -LiteralPath (Join-Path $OutDir 'src')) { $problems += "the source folder got in" }
# Mod Tools comes from Harminoff's Mod Loader. A copy of ours would be found first and could be an older one.
if (Test-Path -LiteralPath (Join-Path $OutDir 'java\harminoff')) { $problems += "Mod Tools' own classes got in (java\harminoff)" }
$files = @(Get-ChildItem -Recurse -File $OutDir)
foreach ($file in ($files | Where-Object { $_.Extension -in @('.bat', '.zip', '.java') -or ($_.Extension -eq '.jar' -and $_.Name -ne 'DelverHD.jar') })) {
    $problems += "does not belong in the upload: " + $file.FullName.Substring($OutDir.Length + 1)
}
$listed = Get-Content -Raw -LiteralPath (Join-Path $OutDir 'tools\modtools.json')
foreach ($class in [regex]::Matches($listed, 'hddelver\.\w+')) {
    if (-not (Test-Path -LiteralPath (Join-Path $OutDir ('java\' + $class.Value.Replace('.', '\') + '.class')))) { $problems += "tools\modtools.json names $($class.Value), which is not there" }
}
$size = ($files | Measure-Object Length -Sum).Sum
& (Join-Path $PSScriptRoot 'check-shaders.ps1') $OutDir | Out-Null
if ($LASTEXITCODE -ne 0) { $problems += "a shader doesn't build (run tools\check-shaders.ps1 $OutDir)" }

Write-Host ""
Write-Host "Upload folder: $OutDir"
Write-Host ("Size: {0:N0} KB in {1} files" -f ($size / 1KB), $files.Count)
Write-Host ("Build: " + (Get-Content (Join-Path $OutDir 'version.txt') -Raw).Trim())
if ($kept) { Write-Host "Workshop item: $(($kept -replace '\s', ''))" } else { Write-Host "Workshop item: none yet (the first upload makes one)" }
if (-not $loaderId) { Write-Host "WARNING: workshop\loader-id.txt is empty, so README.txt still says {LOADER_ID}: this folder is for trying only, and upload-workshop.ps1 refuses it" }
if ($problems.Count -gt 0) {
    $problems | ForEach-Object { Write-Host "PROBLEM: $_" }
    exit 1
}
Write-Host "Checked: everything is there, no source, the shaders build."
exit 0
