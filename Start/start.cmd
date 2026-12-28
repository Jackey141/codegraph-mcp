@echo off
setlocal EnableExtensions
rem ==========================================================================
rem  CodeGraph workspace launcher (Windows / cmd.exe)
rem
rem    Start\start.cmd                  build if needed, index default repo if needed, start MCP stdio server
rem    Start\start.cmd <repo>           same, for the given Java repository
rem    Start\start.cmd index [repo]     index / sync a repository (default: fixtures\shop)
rem    Start\start.cmd mcp [args...]    start MCP server only (args passed to "codegraph mcp")
rem    Start\start.cmd cli <args...>    run CodeGraph CLI (explore / callers / impact / affected-tests / change / sync / status / install / doctor / stats)
rem    Start\start.cmd install [args]   write MCP client config inside a repository (default <repo>\.mcp.json; --write-rules for AGENTS.md)
rem    Start\start.cmd doctor [args]    read-only self check (JDK, graph db, coverage, freshness, client config, rules)
rem    Start\start.cmd sync|status|change|stats [args]  shortcuts for the matching CodeGraph CLI commands
rem    Start\start.cmd build [args...]  run Maven via JAVA-MCP\scripts\build.cmd (default: package -DskipTests)
rem    Start\start.cmd env              print resolved paths and exit
rem
rem  Environment:
rem    CODEGRAPH_JAVA_HOME   JDK 21+ home (default: bundled runtime\ first, then portable JDK under <root>\*\tools)
rem    CODEGRAPH_REPO        default repository for no-arg launch and "index"
rem    CODEGRAPH_DB          override graph db path for no-arg / <repo> launch
rem
rem  Keep this file ASCII-only: cmd.exe reads .cmd files in the ANSI codepage.
rem ==========================================================================

set "START_DIR=%~dp0"
for %%I in ("%START_DIR%..") do set "ROOT_DIR=%%~fI"
set "APP_DIR=%ROOT_DIR%\JAVA-MCP"
set "JAR=%APP_DIR%\target\codegraph-mcp.jar"
set "BUILD_CMD=%APP_DIR%\scripts\build.cmd"
set "DEFAULT_REPO=%APP_DIR%\fixtures\shop"
if defined CODEGRAPH_REPO set "DEFAULT_REPO=%CODEGRAPH_REPO%"

rem ---- locate Java 21+ -----------------------------------------------------
set "JAVA_EXE="
if defined CODEGRAPH_JAVA_HOME if exist "%CODEGRAPH_JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%CODEGRAPH_JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE if exist "%ROOT_DIR%\runtime\bin\java.exe" set "JAVA_EXE=%ROOT_DIR%\runtime\bin\java.exe"
if not defined JAVA_EXE if exist "%ROOT_DIR%\runtime\bin\java.exe" set "JAVA_EXE=%ROOT_DIR%\runtime\bin\java.exe"
if not defined JAVA_EXE (
  for /d %%D in ("%ROOT_DIR%\*") do (
    if exist "%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe" set "JAVA_EXE=%%~fD\tools\jdk-21.0.13.1+2\bin\java.exe"
  )
)
if not defined JAVA_EXE (
  for /f "delims=" %%J in ('where java 2^>nul') do if not defined JAVA_EXE set "JAVA_EXE=%%J"
)
if not defined JAVA_EXE goto :no_java

rem Java 21+ is required (the jar is compiled with --release 21). Accept major 21-99.
"%JAVA_EXE%" -version 2>&1 | findstr /r /c:"version \"2[1-9]\." /c:"version \"[3-9][0-9]\." >nul
if errorlevel 1 goto :old_java

rem ---- dispatch ------------------------------------------------------------
set "CMD=%~1"
if not defined CMD goto :run_default
if /i "%CMD%"=="help" goto :usage
if /i "%CMD%"=="-h" goto :usage
if /i "%CMD%"=="--help" goto :usage
if /i "%CMD%"=="env" goto :cmd_env
if /i "%CMD%"=="build" goto :cmd_build
if /i "%CMD%"=="index" goto :cmd_index
if /i "%CMD%"=="mcp" goto :cmd_mcp
if /i "%CMD%"=="cli" goto :cmd_cli
if /i "%CMD%"=="install" goto :cmd_cli
if /i "%CMD%"=="doctor" goto :cmd_cli
if /i "%CMD%"=="sync" goto :cmd_cli
if /i "%CMD%"=="status" goto :cmd_cli
if /i "%CMD%"=="change" goto :cmd_cli
if /i "%CMD%"=="stats" goto :cmd_cli
rem any other first argument is treated as a target repository path
goto :run_repo

rem ---- env -----------------------------------------------------------------
:cmd_env
echo ROOT_DIR=%ROOT_DIR%
echo APP_DIR=%APP_DIR%
echo JAVA_EXE=%JAVA_EXE%
echo JAR=%JAR%
echo DEFAULT_REPO=%DEFAULT_REPO%
if defined CODEGRAPH_DB (
  echo GRAPH_DB=%CODEGRAPH_DB%
) else (
  echo GRAPH_DB=%DEFAULT_REPO%\.codegraph\graph.db
)
exit /b 0

rem ---- build ---------------------------------------------------------------
:cmd_build
shift
set "REST="
:build_collect
if "%~1"=="" goto :build_run
set "REST=%REST% "%~1""
shift
goto :build_collect
:build_run
if defined REST (
  call "%BUILD_CMD%" %REST%
) else (
  call "%BUILD_CMD%" package -DskipTests
)
exit /b %ERRORLEVEL%

rem ---- index ---------------------------------------------------------------
:cmd_index
call :ensure_jar
if errorlevel 1 goto :build_failed
set "REPO=%~2"
if not defined REPO set "REPO=%DEFAULT_REPO%"
for %%I in ("%REPO%") do set "REPO=%%~fI"
if not exist "%REPO%" (
  set "TARGET_REPO=%REPO%"
  goto :repo_missing
)
echo [start] indexing "%REPO%" ... 1>&2
set "REST="
:index_collect
if "%~3"=="" goto :index_run
set "REST=%REST% "%~3""
shift /2
goto :index_collect
:index_run
"%JAVA_EXE%" -jar "%JAR%" index "%REPO%" %REST%
exit /b %ERRORLEVEL%

rem ---- mcp (raw pass-through) ---------------------------------------------
:cmd_mcp
call :ensure_jar
if errorlevel 1 goto :build_failed
shift
set "REST="
:mcp_collect
if "%~1"=="" goto :mcp_run
set "REST=%REST% "%~1""
shift
goto :mcp_collect
:mcp_run
echo [start] starting MCP stdio server: codegraph mcp%REST% 1>&2
"%JAVA_EXE%" -jar "%JAR%" mcp%REST%
exit /b %ERRORLEVEL%

rem ---- cli (raw pass-through) ---------------------------------------------
:cmd_cli
call :ensure_jar
if errorlevel 1 goto :build_failed
set "REST="
if /i "%CMD%"=="cli" (
  shift
) else (
  set "REST= "%CMD%""
)
:cli_collect
if "%~1"=="" goto :cli_run
set "REST=%REST% "%~1""
shift
goto :cli_collect
:cli_run
if not defined REST (
  if /i "%CMD%"=="install" goto :cmd_cli_default
  if /i "%CMD%"=="doctor" goto :cmd_cli_default
  if /i "%CMD%"=="sync" goto :cmd_cli_default
  if /i "%CMD%"=="status" goto :cmd_cli_default
  if /i "%CMD%"=="change" goto :cmd_cli_default
  if /i "%CMD%"=="stats" goto :cmd_cli_default
  goto :usage
)
"%JAVA_EXE%" -jar "%JAR%"%REST%
exit /b %ERRORLEVEL%
:cmd_cli_default
"%JAVA_EXE%" -jar "%JAR%" "%CMD%"
exit /b %ERRORLEVEL%

rem ---- default: repo shortcut / no-arg default -----------------------------
:run_default
set "TARGET_REPO=%DEFAULT_REPO%"
goto :launch_repo

:run_repo
set "TARGET_REPO=%~1"
for %%I in ("%TARGET_REPO%") do set "TARGET_REPO=%%~fI"
goto :launch_repo

:launch_repo
call :ensure_jar
if errorlevel 1 goto :build_failed
if not exist "%TARGET_REPO%" goto :repo_missing
set "GRAPH_DB=%TARGET_REPO%\.codegraph\graph.db"
if defined CODEGRAPH_DB set "GRAPH_DB=%CODEGRAPH_DB%"
if exist "%GRAPH_DB%" goto :launch_mcp
echo [start] graph db not found, indexing "%TARGET_REPO%" ... 1>&2
"%JAVA_EXE%" -jar "%JAR%" index "%TARGET_REPO%" --db "%GRAPH_DB%" 1>&2
if errorlevel 1 goto :index_failed
:launch_mcp
echo [start] starting MCP stdio server, db="%GRAPH_DB%" (waiting for JSON-RPC on stdin, Ctrl+C to stop) ... 1>&2
"%JAVA_EXE%" -jar "%JAR%" mcp --db "%GRAPH_DB%"
exit /b %ERRORLEVEL%

rem ---- subroutines ---------------------------------------------------------
:ensure_jar
if exist "%JAR%" exit /b 0
echo [start] "%JAR%" not found, building with Maven ... 1>&2
echo [start] first run downloads dependencies into DLC\m2-repository, please wait ... 1>&2
call "%BUILD_CMD%" -q package -DskipTests 1>&2
if errorlevel 1 exit /b 1
if not exist "%JAR%" exit /b 1
echo [start] build ok: "%JAR%" 1>&2
exit /b 0

rem ---- usage / errors ------------------------------------------------------
:usage
echo CodeGraph workspace launcher
echo.
echo Usage:
echo   Start\start.cmd                  build if needed, index default repo if needed, start MCP stdio server
echo   Start\start.cmd ^<repo^>           same, for the given Java repository
echo   Start\start.cmd index [repo]     index / sync a repository (default: fixtures\shop)
echo   Start\start.cmd mcp [args...]    start MCP server only (args passed to "codegraph mcp")
echo   Start\start.cmd cli ^<args...^>    run CodeGraph CLI: explore / callers / impact / affected-tests / change / sync / status / install / doctor / stats
echo   Start\start.cmd install [args]   write MCP client config inside a repo (default .mcp.json; --write-rules adds AGENTS.md rules)
echo   Start\start.cmd doctor [args]    read-only self check (JDK, graph db, coverage, freshness, client config, rules)
echo   Start\start.cmd sync^|status^|change^|stats [args]  shortcuts for the matching CodeGraph CLI commands
echo   Start\start.cmd build [args...]  run Maven (default: package -DskipTests)
echo   Start\start.cmd env              print resolved paths
echo.
echo Examples:
echo   Start\start.cmd index D:\work\my-java-repo
echo   Start\start.cmd cli explore "place order" --db D:\work\my-java-repo\.codegraph\graph.db
echo   Start\start.cmd cli impact "OrderService" --depth 3
echo   Start\start.cmd D:\work\my-java-repo
echo.
echo Environment:
echo   CODEGRAPH_JAVA_HOME   JDK 21+ home (default: portable JDK under workspace tools folder)
echo   CODEGRAPH_REPO        default repository for no-arg launch and "index"
echo   CODEGRAPH_DB          override graph db path for no-arg / ^<repo^> launch
echo.
echo Notes:
echo   For MCP clients use: Start\start.cmd mcp --db ^<repo^>\.codegraph\graph.db
echo   stdout is reserved for JSON-RPC; all launcher logs go to stderr.
exit /b 0

:no_java
echo [start] ERROR: no Java found. Install JDK 21+ or set CODEGRAPH_JAVA_HOME. 1>&2
exit /b 1

:old_java
echo [start] ERROR: Java 21+ is required, but "%JAVA_EXE%" is older. 1>&2
echo [start]        Set CODEGRAPH_JAVA_HOME to a JDK 21+ installation. 1>&2
exit /b 1

:build_failed
echo [start] ERROR: build failed. Run "JAVA-MCP\scripts\build.cmd package" to inspect the error. 1>&2
exit /b 1

:index_failed
echo [start] ERROR: indexing failed. 1>&2
exit /b 1

:repo_missing
echo [start] ERROR: repository not found: "%TARGET_REPO%" 1>&2
exit /b 1
