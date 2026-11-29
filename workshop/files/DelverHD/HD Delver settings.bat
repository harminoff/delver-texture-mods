@echo off
rem Opens the DelverHD app (HD Delver's settings, texture packs and setup) for the Delver this Workshop item
rem belongs to, on the Java that comes with Delver. Steam keeps Workshop items in
rem   <library>\steamapps\workshop\content\249630\<item>\
rem and the game in
rem   <library>\steamapps\common\Delver\
rem so the game is five folders up from here and then down into common\Delver.
setlocal
set "GAME=%~dp0..\..\..\..\..\common\Delver"
if not exist "%GAME%\delver.jar" (
    echo Delver wasn't found next to this Workshop item ^(looked in %GAME%^).
    echo Opening the app anyway: choose Delver's folder on its Setup page.
    set "GAME="
)
if defined GAME if exist "%GAME%\jre-x64-windows\bin\javaw.exe" (
    start "" "%GAME%\jre-x64-windows\bin\javaw.exe" -jar "%~dp0DelverHD.jar" --game "%GAME%"
    exit /b 0
)
where javaw >nul 2>nul
if %errorlevel%==0 (
    if defined GAME (start "" javaw -jar "%~dp0DelverHD.jar" --game "%GAME%") else (start "" javaw -jar "%~dp0DelverHD.jar")
    exit /b 0
)
echo No Java was found to run the app: it uses the Java that comes with Delver, in Delver's folder.
pause
