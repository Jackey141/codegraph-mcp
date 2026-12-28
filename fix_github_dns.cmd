@echo off
REM Add or remove GitHub hosts entries used for local testing.
REM Usage: fix_github_dns.cmd             -> point github.com to the fixed IPs below
REM        fix_github_dns.cmd --restore   -> remove those entries (and flush DNS)
setlocal
set "MODE=apply"
if /i "%~1"=="--restore" set "MODE=restore"
if /i "%~1"=="restore" set "MODE=restore"
if /i "%~1"=="--help" goto :usage
if /i "%~1"=="-h" goto :usage
net session >nul 2>&1
if %errorlevel% neq 0 (
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList '%*' -Verb RunAs"
  exit /b
)
set "HOSTS=%SystemRoot%\System32\drivers\etc\hosts"
if not exist "%HOSTS%.codegraph-backup" copy "%HOSTS%" "%HOSTS%.codegraph-backup" >nul
findstr /V /C:"# codegraph-github" "%HOSTS%" > "%TEMP%\hosts_clean.txt"
if /i "%MODE%"=="apply" (
  echo 140.82.113.3 github.com # codegraph-github>> "%TEMP%\hosts_clean.txt"
  echo 140.82.114.3 github.com # codegraph-github>> "%TEMP%\hosts_clean.txt"
  echo 140.82.113.3 www.github.com # codegraph-github>> "%TEMP%\hosts_clean.txt"
)
copy /Y "%TEMP%\hosts_clean.txt" "%HOSTS%" >nul
del "%TEMP%\hosts_clean.txt" >nul 2>&1
ipconfig /flushdns >nul
if /i "%MODE%"=="apply" (
  echo Done: github.com -^> 140.82.113.3 / 140.82.114.3. Undo with: fix_github_dns.cmd --restore
) else (
  echo Done: removed entries tagged codegraph-github. Original backup: %HOSTS%.codegraph-backup
)
ping -n 4 127.0.0.1 >nul
exit /b 0
:usage
echo Usage: fix_github_dns.cmd [--restore]
echo   (no args)   add hosts entries tagged codegraph-github for github.com
echo   --restore   remove those entries and flush DNS
exit /b 0
