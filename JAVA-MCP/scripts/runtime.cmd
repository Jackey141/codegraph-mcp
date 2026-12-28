@echo off
rem ==========================================================================
rem  CodeGraph jlink runtime packager (M-6, v0.7.0; Windows)
rem    - builds target\runtime with jlink (JDK 21+)
rem    - packages dist\codegraph-mcp-<version>-jre.zip + .sha256 + .metrics.txt
rem  Usage:  scripts\runtime.cmd [version]
rem  Env:    CODEGRAPH_JAVA_HOME   JDK 21+ home
rem          CODEGRAPH_JLINK_MODULES  override module list
rem  Note:   jlink runtime comes from OpenJDK (GPLv2 + Classpath Exception);
rem          runtime\legal\ notices must be kept when redistributing.
rem ==========================================================================
setlocal enabledelayedexpansion
set "APP_DIR=%~dp0.."
for %%I in ("%APP_DIR%") do set "APP_DIR=%%~fI"
for %%I in ("%APP_DIR%\..") do set "ROOT_DIR=%%~fI"
set "JAR=%APP_DIR%\target\codegraph-mcp.jar"

set "JDK=%CODEGRAPH_JAVA_HOME%"
if not exist "%JDK%\bin\jlink.exe" (
  for /d %%D in ("%ROOT_DIR%\*") do (
    if exist "%%~fD\tools\jdk-21.0.13.1+2\bin\jlink.exe" set "JDK=%%~fD\tools\jdk-21.0.13.1+2"
  )
)
if not exist "%JDK%\bin\jlink.exe" (
  echo [runtime] ERROR: jlink not found. Set CODEGRAPH_JAVA_HOME to a JDK 21+ installation. 1>&2
  exit /b 1
)

if not exist "%JAR%" (
  echo [runtime] jar not found, building ^(skip tests^) ...
  call "%APP_DIR%\scripts\build.cmd" -q package -DskipTests 1>&2
  if errorlevel 1 exit /b 1
)

set "VERSION=%~1"
if not defined VERSION (
  for /f "tokens=2" %%V in ('"%JDK%\bin\java.exe" -jar "%JAR%" version') do set "VERSION=%%V"
)
if not defined VERSION (
  echo [runtime] ERROR: cannot determine version 1>&2
  exit /b 1
)

set "MODULES=%CODEGRAPH_JLINK_MODULES%"
if not defined MODULES set "MODULES=java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.security.jgss,java.sql,java.xml,jdk.attach,jdk.crypto.ec,jdk.httpserver,jdk.jdi,jdk.unsupported,jdk.zipfs"

set "RT=%APP_DIR%\target\runtime"
if exist "%RT%" rmdir /s /q "%RT%"
echo [runtime] jlink runtime ^(%MODULES%^) ...
"%JDK%\bin\jlink.exe" --add-modules "%MODULES%" --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output "%RT%"
if errorlevel 1 exit /b 1

set "NAME=codegraph-mcp-%VERSION%-jre"
set "STAGE=%TEMP%\codegraph-jre-stage-%RANDOM%"
set "PKG=%STAGE%\%NAME%"
mkdir "%PKG%\Start" "%PKG%\JAVA-MCP\target" "%PKG%\rules" "%PKG%\ci" "%PKG%\web" "%PKG%\runtime"
xcopy /e /i /q /y "%RT%" "%PKG%\runtime\" >nul
if errorlevel 1 exit /b 1

call :copy "%ROOT_DIR%\LICENSE" "%PKG%\LICENSE"
call :copy "%ROOT_DIR%\NOTICE" "%PKG%\NOTICE"
call :copy "%ROOT_DIR%\README.md" "%PKG%\README.md"
call :copy "%ROOT_DIR%\CHANGELOG.md" "%PKG%\CHANGELOG.md"
call :copy "%ROOT_DIR%\Start\start.cmd" "%PKG%\Start\start.cmd"
call :copy "%ROOT_DIR%\Start\start.sh" "%PKG%\Start\start.sh"
copy /y "%ROOT_DIR%\Start\*.md" "%PKG%\Start\" >nul
call :copy "%JAR%" "%PKG%\JAVA-MCP\target\codegraph-mcp.jar"
call :copy "%APP_DIR%\mcp.example.json" "%PKG%\JAVA-MCP\mcp.example.json"
call :copy "%APP_DIR%\README.md" "%PKG%\JAVA-MCP\README.md"
call :copy "%APP_DIR%\src\main\resources\rules\codegraph-rules.md" "%PKG%\rules\codegraph-rules.md"
call :copy "%APP_DIR%\src\main\resources\ci\codegraph.yml" "%PKG%\ci\codegraph.yml"
call :copy "%ROOT_DIR%\web\index.html" "%PKG%\web\index.html"

echo [runtime] verify bundled runtime ...
"%PKG%\runtime\bin\java.exe" -jar "%PKG%\JAVA-MCP\target\codegraph-mcp.jar" version
if errorlevel 1 exit /b 1

if not exist "%ROOT_DIR%\dist" mkdir "%ROOT_DIR%\dist"
set "ZIP=%ROOT_DIR%\dist\%NAME%.zip"
if exist "%ZIP%" del /f /q "%ZIP%"
powershell -NoProfile -Command "Compress-Archive -Path '%STAGE%\*' -DestinationPath '%ZIP%' -Force"
if errorlevel 1 exit /b 1

for %%Z in ("%ZIP%") do set "ZIP_BYTES=%%~zZ"
for /f "usebackq" %%H in (`powershell -NoProfile -Command "(Get-FileHash -Algorithm SHA256 '%ZIP%').Hash.ToLower()"`) do set "HASH=%%H"
> "%ZIP%.sha256" echo !HASH!  %NAME%.zip
echo version=%VERSION%> "%ROOT_DIR%\dist\%NAME%.metrics.txt"
echo zipBytes=%ZIP_BYTES%>> "%ROOT_DIR%\dist\%NAME%.metrics.txt"
echo modules=%MODULES%>> "%ROOT_DIR%\dist\%NAME%.metrics.txt"
echo [runtime] done: %ZIP% ^(%ZIP_BYTES% bytes^)
rmdir /s /q "%STAGE%"
exit /b 0

:copy
if not exist "%~1" (
  echo [runtime] ERROR: missing file %~1 1>&2
  exit /b 1
)
copy /y "%~1" "%~2" >nul
exit /b 0
