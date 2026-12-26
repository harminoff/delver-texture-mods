# Plays a script of tests\ in the test copy (tools\make-test-copy.ps1 makes it), and says whether all it looked for was
# there. The steps a script can have are at the top of Driver.java, in the Harminoff's Mod Loader project. Pictures go
# in test\shots, and what the game said in test\<name>.log. The copy's user folder is test\home, so that nobody's own
# presets are touched and no name shows in a picture.
#
#   .\tools\run-test.ps1 packs
#   .\tools\run-test.ps1 start -Deck            # as on a Steam Deck
#   .\tools\run-test.ps1 start -Java <another Java's java.exe>
#
# Mesa's drivers beside that Java's java.exe are enough for tools\check-shaders.ps1, but not for the whole game: it takes
# Windows' own opengl32.dll, unless something has loaded Mesa's before the game starts, such as a small Java agent.
param(
    [Parameter(Mandatory = $true)][string]$Name,
    [switch]$Deck,
    [string]$Java,
    [int]$Seconds = 240
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$copy = Join-Path $root 'test\game'
$log = Join-Path $root "test\$Name.log"
if (-not $Java) { $Java = Join-Path $copy 'jre-x64-windows\bin\java.exe' }
$script = Join-Path $root "tests\$Name.txt"
if (-not (Test-Path $script)) { throw "There is no tests\$Name.txt" }
$env:MODTOOLS_SCRIPT = $script
$env:MODTOOLS_SHOTS = Join-Path $root 'test\shots'
if ($Deck) { $env:SteamDeck = '1' }
try {
    $game = Start-Process -FilePath $Java -WorkingDirectory $copy -PassThru -NoNewWindow -RedirectStandardOutput $log -RedirectStandardError "$log.err" `
        -ArgumentList '-Xmx884m', '-Djava.io.tmpdir=../tmp', '-Duser.home=../home', '-javaagent:HarminoffModLoader.jar', '-jar', 'delver.jar'
    if (-not $game.WaitForExit($Seconds * 1000)) {
        $game.Kill()   # the one started here, and no other
        Write-Host "The game was still running after $Seconds seconds and was stopped."
    }
} finally {
    Remove-Item Env:MODTOOLS_SCRIPT, Env:MODTOOLS_SHOTS
    if ($Deck) { Remove-Item Env:SteamDeck }
}
$said = Get-Content $log | Where-Object { $_ -match '^\[(driver|modtools|modloader|Delver HD)' }
$said
if (Test-Path "$log.err") { Get-Content "$log.err" | Select-Object -First 30 }
if (-not ($said -match '\[driver\] PASSED')) { exit 1 }
exit 0
