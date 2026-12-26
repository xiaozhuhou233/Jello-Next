@echo off
setlocal
call "%~dp0Start-Jello.bat" build
exit /b %errorlevel%
