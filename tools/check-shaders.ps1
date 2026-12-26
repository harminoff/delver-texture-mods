# Compiles a mod's shaders the way Delver does and reports any that fail (the game itself just draws a
# failed shader in magenta). A small window opens for a moment: shaders can only be compiled by a graphics
# driver. It runs on Delver's own Java, with Delver's own libGDX, so the result matches the game.
#
#   .\tools\check-shaders.ps1                              # checks mods\HDDelver
#   .\tools\check-shaders.ps1 mods\Other "a.vert,b.frag"   # another mod, and extra pairs to link
#   .\tools\check-shaders.ps1 -Java D:\mesa-jre\bin\java.exe   # with Mesa, the drivers of a Steam Deck and Linux
#
# Mesa is stricter than this PC's own driver: without a #version line it holds a shader to GLSL 1.10. To check with it,
# copy Delver's jre-x64-windows and put opengl32.dll and libgallium_wgl.dll of Mesa for Windows (the pal1000/mesa-dist-win
# project) into the copy's bin folder. The first line says whose driver it was.
param(
    [string]$Mod,
    [Parameter(ValueFromRemainingArguments = $true)][string[]]$Pairs,
    [string]$Java,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
if (-not $Mod) { $Mod = Join-Path $PSScriptRoot '..\mods\HDDelver' }
$jar = Join-Path $GameDir 'delver.jar'
if (-not $Java) { $Java = Join-Path $GameDir 'jre-x64-windows\bin\java.exe' }
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }
$classes = Join-Path $PSScriptRoot 'shadercheck\build'
New-Item -ItemType Directory -Force $classes | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $classes (Join-Path $PSScriptRoot 'shadercheck\src\ShaderCheck.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

# Every post-processing filter the mod adds is checked too.
$extra = @()
$shadersDat = Join-Path $Mod 'data\shaders.dat'
if (Test-Path $shadersDat) {
    foreach ($s in (Get-Content $shadersDat -Raw | ConvertFrom-Json)) {
        if ($s.vertex -and $s.fragment) { $extra += "$($s.vertex),$($s.fragment)" }
    }
}
if ($Pairs) { $extra += $Pairs }
$modPath = (Resolve-Path $Mod).Path
& $Java -cp "$jar;$classes" ShaderCheck $modPath $jar @extra
exit $LASTEXITCODE
