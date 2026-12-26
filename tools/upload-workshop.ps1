# Puts Delver HD on the Steam Workshop: makes the upload folder (tools\package-workshop.ps1) and uploads it,
# with workshop\changenotes.txt as the change notes and workshop\description.txt as the description. It does what
# Delver's editor does from Mods > Upload Mod to Workshop, and the pasting on the item's page as well.
#
#   .\tools\upload-workshop.ps1 -Check              # uploads nothing: says what would be sent and what Steam has now
#   .\tools\upload-workshop.ps1 -Create             # only for a new item (Delver HD has one: its id is in mods\HDDelver\modInfo.json)
#   .\tools\upload-workshop.ps1                     # every upload after that
#   .\tools\upload-workshop.ps1 -Visibility public  # and show it to everyone (or friends, or private)
#   .\tools\upload-workshop.ps1 -Screenshots        # and replace the item's screenshots with workshop\screenshots
#   .\tools\upload-workshop.ps1 -PageOnly -Visibility public   # only the page: the mod's files and change notes stay
#   .\tools\upload-workshop.ps1 -PageOnly -Screenshots         #   as they are (with -Visibility, -Screenshots, a video)
#
# workshop\video.txt, if it is there, holds the id of a YouTube video (the part after v= or shorts/ in its address):
# it is added to the item once, and kept when the screenshots are replaced.
#
# Nothing is uploaded while workshop\loader-id.txt is empty: the page and README.txt send players to Harminoff's Mod
# Loader, and need its Workshop id ({LOADER_ID}).
#
# Steam must be running and signed in: Steam itself is who uploads, with the account signed in there. No name or
# password is asked for. The uploader (tools\workshop\WorkshopUpload.java) uses the Steam library in the editor's
# own jar, and needs a JDK of version 22 or newer on the path (java and javac). See workshop\UPLOAD.md.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$Folder,
    [string]$Title = 'Delver HD',
    [string]$Notes,
    [string]$Description,
    [ValidateSet('', 'public', 'friends', 'private')][string]$Visibility = '',
    [switch]$Create,
    [switch]$Check,
    [switch]$Screenshots,
    [switch]$PageOnly,
    [switch]$ScreenshotsOnly,
    [switch]$NoPackage,
    [switch]$NoDescription
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$mod = Join-Path $root 'mods\HDDelver'
if (-not $Folder) { $Folder = Join-Path $root 'dist\Workshop\HDDelver' }
if (-not $Notes) { $Notes = Join-Path $root 'workshop\changenotes.txt' }
if (-not $Description) { $Description = Join-Path $root 'workshop\description.txt' }

if ($ScreenshotsOnly) { $PageOnly = $true; $Screenshots = $true }
$editor = Join-Path $GameDir 'DelvEdit.jar'
if (-not (Test-Path -LiteralPath $editor)) { throw "$editor not found (pass -GameDir)" }

$loaderId = & (Join-Path $PSScriptRoot 'workshop\loader-id.ps1')
if (-not $loaderId -and -not $Check) { throw "workshop\loader-id.txt is empty: put the Workshop id of Harminoff's Mod Loader in it first (the page sends players to it)" }

# A check looks at the folder as it is; an upload makes it afresh, so what goes up is what the code is now.
if (-not $Check -and -not $NoPackage -and -not $PageOnly) {
    & (Join-Path $PSScriptRoot 'package-workshop.ps1') -OutDir $Folder -GameDir $GameDir
    if ($LASTEXITCODE -ne 0) { throw "The upload folder did not pass its checks" }
}
if (-not (Test-Path -LiteralPath $Folder)) { throw "$Folder is not there yet: run tools\package-workshop.ps1" }

$work = Join-Path $root 'tools\workshop\build'
$classes = Join-Path $work 'classes'
$run = Join-Path $work 'run'
foreach ($dir in $classes, $run, (Join-Path $work 'tmp')) { New-Item -ItemType Directory -Force $dir | Out-Null }
& javac -Xlint:-deprecation -encoding UTF-8 -cp $editor -d $classes (Join-Path $PSScriptRoot 'workshop\WorkshopUpload.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
# Steam's library looks for the game's id in the folder it is started from.
[IO.File]::WriteAllText((Join-Path $run 'steam_appid.txt'), '249630')

$arguments = @('--folder', $Folder, '--title', $Title, '--notes', $Notes)
if (-not $NoDescription) { $arguments += @('--description', $Description) }
if ($loaderId) { $arguments += @('--loader-id', $loaderId) }
if ($Visibility) { $arguments += @('--visibility', $Visibility) }
if ($Screenshots) { $arguments += @('--screenshots', (Join-Path $root 'workshop\screenshots')) }
$video = Join-Path $root 'workshop\video.txt'
if (Test-Path -LiteralPath $video) { $arguments += @('--video', (Get-Content -LiteralPath $video -Raw).Trim()) }
if ($PageOnly) { $arguments += '--page-only' }
if ($Create) { $arguments += '--create' }
if ($Check) { $arguments += '--check' }

$had = Test-Path -LiteralPath (Join-Path $Folder 'modInfo.json')
Push-Location $run
try {
    # Its own temporary folder: Steam's library is unpacked there, and the game or the editor may have theirs open.
    & java --enable-native-access=ALL-UNNAMED "-Djava.io.tmpdir=$(Join-Path $work 'tmp')" -cp "$classes;$editor" WorkshopUpload @arguments
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}

# A new item's id is kept with the mod, so that the next upload updates the same item: commit it. Also when
# something after the making of the item went wrong, or the next try would make a second one.
$info = Join-Path $Folder 'modInfo.json'
if (-not $had -and (Test-Path -LiteralPath $info)) {
    Copy-Item -LiteralPath $info -Destination (Join-Path $mod 'modInfo.json') -Force
    "The new item's id is in mods\HDDelver\modInfo.json now: commit it."
}
if ($code -ne 0) { throw "The upload did not go through (exit code $code)" }
