# Builds tools\mcpack2delver\build\mcpack2delver.jar from the source, for Java 8 so that it also runs on
# the Java that comes with Delver. It needs a JDK (javac and jar) on the PATH.
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot 'mcpack2delver'
$src = Join-Path $root 'src'
$classes = Join-Path $root 'build\classes'
$out = Join-Path $root 'build\mcpack2delver.jar'

$files = @(Get-ChildItem $src -Recurse -Filter *.java | Sort-Object FullName | ForEach-Object { $_.FullName })
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force $classes | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -d $classes @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
Copy-Item (Join-Path $src 'mcpack2delver\mapping.txt') (Join-Path $classes 'mcpack2delver\mapping.txt')

if (Test-Path $out) { Remove-Item -Force $out }
& jar --create --file $out --main-class mcpack2delver.Main -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
Write-Host "Built $out"
