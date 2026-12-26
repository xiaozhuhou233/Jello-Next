@echo off
setlocal EnableExtensions DisableDelayedExpansion
title Jello - Minecraft 1.21.11 Fabric
pushd "%~dp0" || exit /b 1
set "TASK=launchJello"
set "GARDEN_ARG="
if /i "%~1"=="monet" set "GARDEN_ARG=-PmonetGarden"
if /i "%~1"=="build" set "TASK=build"
set "JAVA_BIN="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JAVA_BIN=%JAVA_HOME%\bin"
if not defined JAVA_BIN for %%J in (javac.exe) do if not "%%~$PATH:J"=="" for %%D in ("%%~$PATH:J") do set "JAVA_BIN=%%~dpD"
if not defined JAVA_BIN goto noJava
for %%D in ("%JAVA_BIN%\..") do set "JAVA_HOME=%%~fD"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "MAJOR="
for /f "tokens=1,2 delims=. " %%A in ('javac -version 2^>^&1') do if "%%A"=="javac" set "MAJOR=%%B"
if not defined MAJOR goto noJava
if %MAJOR% LSS 21 goto noJava
echo Jello 1.21.11 - JDK %MAJOR% - %JAVA_HOME%
if "%TASK%"=="build" goto buildOnly

echo Building and launching Jello. Game files are stored in run\.
if not exist "run\" mkdir "run"
set "LOCKED=1"
call :launch 9>"run\.jello-launch.lock"
if defined LOCKED goto busy
goto finish

:launch
set "LOCKED="
call gradlew.bat --console=plain launchJello --rerun %GARDEN_ARG%
set "RESULT=%errorlevel%"
exit /b %RESULT%

:buildOnly
echo Building the release jar...
call gradlew.bat --console=plain build
set "RESULT=%errorlevel%"
if "%RESULT%"=="0" echo Built successfully. See "%CD%\build\libs"
goto finish

:noJava
echo A JDK 21 or later is required. Set JAVA_HOME or add its bin directory to PATH.
set "RESULT=1"
goto finish

:busy
echo Jello is already running or run\ is not writable.
set "RESULT=1"

:finish
if not "%RESULT%"=="0" echo Operation failed. Check the output above and run\logs\latest.log if present.
popd
if not defined JELLO_NO_PAUSE if not "%RESULT%"=="0" pause
if not defined JELLO_NO_PAUSE if "%TASK%-%RESULT%"=="build-0" pause
exit /b %RESULT%
