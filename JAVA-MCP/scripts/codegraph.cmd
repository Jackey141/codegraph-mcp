@echo off
setlocal
rem CodeGraph CLI launcher (Windows). Avoid non-ASCII literals here: cmd.exe reads .cmd in ANSI codepage.
set "PROJECT_DIR=%~dp0.."
for %%I in ("%PROJECT_DIR%") do set "PROJECT_DIR=%%~fI"
set "ROOT_DIR=%PROJECT_DIR%\.."
set "JAVA_EXE="
if defined CODEGRAPH_JAVA_HOME if exist "%CODEGRAPH_JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%CODEGRAPH_JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE (
  for /d %%D in ("%ROOT_DIR%\*") do (
    if exist "%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe" set "JAVA_EXE=%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe"
  )
)
if not defined JAVA_EXE set "JAVA_EXE=java"
if not exist "%PROJECT_DIR%\target\codegraph-mcp.jar" (
  echo [codegraph] target\codegraph-mcp.jar not found. Run scripts\build.cmd first.
  exit /b 1
)
"%JAVA_EXE%" -jar "%PROJECT_DIR%\target\codegraph-mcp.jar" %*
