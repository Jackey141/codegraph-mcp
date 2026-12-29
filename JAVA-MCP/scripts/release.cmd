@echo off
setlocal EnableExtensions
rem ==========================================================================
rem  CodeGraph release packager (Windows / cmd.exe)
rem
rem  Creates dist\codegraph-mcp-<version>.zip with:
rem    LICENSE, NOTICE, README.md, CHANGELOG.md,
rem    Start\start.cmd, Start\start.sh, Start\<tutorial>.md,
rem    JAVA-MCP\target\codegraph-mcp.jar, JAVA-MCP\mcp.example.json, JAVA-MCP\README.md,
rem    rules\codegraph-rules.md
rem    ci\codegraph.yml
rem    web\index.html
rem
rem  Usage:
rem    scripts\release.cmd            package current target\codegraph-mcp.jar
rem    scripts\release.cmd 0.8.5      override version
rem
rem  Keep this file ASCII-only: cmd.exe reads .cmd files in the ANSI codepage.
rem ==========================================================================

set "APP_DIR=%~dp0.."
for %%I in ("%APP_DIR%") do set "APP_DIR=%%~fI"
set "ROOT_DIR=%APP_DIR%\.."
for %%I in ("%ROOT_DIR%") do set "ROOT_DIR=%%~fI"
set "JAR=%APP_DIR%\target\codegraph-mcp.jar"

set "JAVA_EXE="
if defined CODEGRAPH_JAVA_HOME if exist "%CODEGRAPH_JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%CODEGRAPH_JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE (
  for /d %%D in ("%ROOT_DIR%\*") do (
    if exist "%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe" set "JAVA_EXE=%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe"
  )
)
if not defined JAVA_EXE (
  for /f "delims=" %%J in ('where java 2^>nul') do if not defined JAVA_EXE set "JAVA_EXE=%%J"
)
if not defined JAVA_EXE goto :no_java
for %%I in ("%JAVA_EXE%") do set "JAVA_DIR=%%~dpI"
set "JAR_TOOL=%JAVA_DIR%jar.exe"
if not exist "%JAR_TOOL%" goto :no_jar_tool

if not exist "%JAR%" (
  echo [release] "%JAR%" not found, building with Maven ^(tests skipped^) ... 1>&2
  call "%APP_DIR%\scripts\build.cmd" -q package -DskipTests 1>&2
  if errorlevel 1 goto :build_failed
  if not exist "%JAR%" goto :build_failed
)

set "VERSION=%~1"
if not defined VERSION (
  set "VERSION="
  for /f "tokens=2" %%V in ('"%JAVA_EXE%" -jar "%JAR%" version') do set "VERSION=%%V"
)
if not defined VERSION goto :no_version

set "NAME=codegraph-mcp-%VERSION%"
set "STAGE=%ROOT_DIR%\dist\.stage-%VERSION%"
set "ZIP=%ROOT_DIR%\dist\%NAME%.zip"
if exist "%STAGE%" rmdir /s /q "%STAGE%"
if exist "%ZIP%" del /q "%ZIP%"
mkdir "%STAGE%\%NAME%\Start" "%STAGE%\%NAME%\JAVA-MCP\target" "%STAGE%\%NAME%\rules" "%STAGE%\%NAME%\web" "%STAGE%\%NAME%\ci"

call :copy "%ROOT_DIR%\LICENSE" "%STAGE%\%NAME%\LICENSE"
call :copy "%ROOT_DIR%\NOTICE" "%STAGE%\%NAME%\NOTICE"
call :copy "%ROOT_DIR%\README.md" "%STAGE%\%NAME%\README.md"
call :copy "%ROOT_DIR%\CHANGELOG.md" "%STAGE%\%NAME%\CHANGELOG.md"
call :copy "%ROOT_DIR%\Start\start.cmd" "%STAGE%\%NAME%\Start\start.cmd"
call :copy "%ROOT_DIR%\Start\start.sh" "%STAGE%\%NAME%\Start\start.sh"
rem Tutorial file name is non-ASCII; copy every .md under Start without naming it here.
copy /y "%ROOT_DIR%\Start\*.md" "%STAGE%\%NAME%\Start\" >nul
if errorlevel 1 goto :missing_file
call :copy "%JAR%" "%STAGE%\%NAME%\JAVA-MCP\target\codegraph-mcp.jar"
call :copy "%APP_DIR%\mcp.example.json" "%STAGE%\%NAME%\JAVA-MCP\mcp.example.json"
call :copy "%APP_DIR%\README.md" "%STAGE%\%NAME%\JAVA-MCP\README.md"
call :copy "%APP_DIR%\src\main\resources\rules\codegraph-rules.md" "%STAGE%\%NAME%\rules\codegraph-rules.md"
call :copy "%APP_DIR%\src\main\resources\ci\codegraph.yml" "%STAGE%\%NAME%\ci\codegraph.yml"
call :copy "%ROOT_DIR%\web\index.html" "%STAGE%\%NAME%\web\index.html"
if errorlevel 1 goto :missing_file

"%JAR_TOOL%" cfM "%ZIP%" -C "%STAGE%" "%NAME%"
if errorlevel 1 goto :jar_failed

rmdir /s /q "%STAGE%"
echo [release] created "%ZIP%"
echo [release] contents:
"%JAR_TOOL%" tf "%ZIP%"
exit /b 0

:copy
if not exist "%~1" (
  echo [release] ERROR: missing file "%~1" 1>&2
  exit /b 1
)
copy /y "%~1" "%~2" >nul
if errorlevel 1 exit /b 1
exit /b 0

:no_java
echo [release] ERROR: no Java found. Set CODEGRAPH_JAVA_HOME to a JDK 21+ home. 1>&2
exit /b 1

:no_jar_tool
echo [release] ERROR: jar.exe not found next to "%JAVA_EXE%". 1>&2
exit /b 1

:build_failed
echo [release] ERROR: build failed. 1>&2
exit /b 1

:no_version
echo [release] ERROR: cannot determine version. 1>&2
exit /b 1

:missing_file
echo [release] ERROR: required release file missing. 1>&2
exit /b 1

:jar_failed
echo [release] ERROR: jar tool failed to create zip. 1>&2
exit /b 1
