@echo off
setlocal EnableExtensions DisableDelayedExpansion
chcp 65001 >nul
set "runtime="
for %%P in ("%LOCALAPPDATA%\Programs\nodejs\node.exe" "%ProgramFiles%\nodejs\node.exe" "%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\bin\node.exe") do if not defined runtime if exist "%%~P" set "runtime=%%~P"
if not defined runtime for %%P in (node.exe) do if not "%%~$PATH:P"=="" set "runtime=%%~$PATH:P"
if not defined runtime (
  echo 没有找到 Node.js。请先安装 Windows x64 版 Node.js 24，再重试。
  if "%~1"=="" pause
  exit /b 1
)
if /i "%~1"=="-Check" goto check
if /i "%~1"=="--check" goto check
if not "%~1"=="" exit /b 2
"%runtime%" "%~dp0relay-setup.cjs"
set "result=%errorlevel%"
if "%~1"=="" pause
exit /b %result%
:check
"%runtime%" "%~dp0relay-setup.cjs" --check
exit /b %errorlevel%
