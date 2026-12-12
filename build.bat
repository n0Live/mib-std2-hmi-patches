@echo off
setlocal
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0build.ps1" %*
set "build_exit=%errorlevel%"
if "%build_exit%"=="0" if exist "%~dp0dist\." start "" "%~dp0dist"
echo.
pause
exit /b %build_exit%
