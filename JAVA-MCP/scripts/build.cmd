@echo off
setlocal
rem Build wrapper: uses the portable JDK 21 / Maven in <root>\*\tools if present, else system tools.
set "PROJECT_DIR=%~dp0.."
for %%I in ("%PROJECT_DIR%") do set "PROJECT_DIR=%%~fI"
set "ROOT_DIR=%PROJECT_DIR%\.."
set "CODEGRAPH_JDK="
set "CODEGRAPH_MVN="
set "CODEGRAPH_SETTINGS="
for /d %%D in ("%ROOT_DIR%\*") do (
  if exist "%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe" set "CODEGRAPH_JDK=%%~fD\tools\jdk-21.0.13.1+2"
  if exist "%%~fD\tools\apache-maven-3.9.16\bin\mvn.cmd" set "CODEGRAPH_MVN=%%~fD\tools\apache-maven-3.9.16\bin\mvn.cmd"
  if exist "%%~fD\tools\settings.xml" set "CODEGRAPH_SETTINGS=%%~fD\tools\settings.xml"
)
if defined CODEGRAPH_JDK set "JAVA_HOME=%CODEGRAPH_JDK%"
if not defined CODEGRAPH_MVN set "CODEGRAPH_MVN=mvn"
if defined CODEGRAPH_SETTINGS (
  "%CODEGRAPH_MVN%" -B -s "%CODEGRAPH_SETTINGS%" -f "%PROJECT_DIR%\pom.xml" %*
) else (
  "%CODEGRAPH_MVN%" -B -f "%PROJECT_DIR%\pom.xml" %*
)
