@echo off
setlocal EnableExtensions DisableDelayedExpansion
if /i "%~1"=="-Check" goto check
if /i "%~1"=="--check" goto check
if not "%~1"=="" exit /b 2
call "%~dp0start.cmd" -Parallel
exit /b %errorlevel%
:check
call "%~dp0start.cmd" -CheckParallel
exit /b %errorlevel%
