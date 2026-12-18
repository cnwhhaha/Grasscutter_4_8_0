@echo off
setlocal
cd /d "%~dp0"
call "%~dp0scripts\java17.cmd"
if errorlevel 1 exit /b 1
for %%J in ("%GC_JAVA_EXE%") do for %%H in ("%%~dpJ..") do set "JAVA_HOME=%%~fH"
call "%~dp0gradlew.bat" jar -PjarFilename=grasscutter-login48-v88 -PbuildGitHash=v88-local %*
set "GC_BUILD_EXIT_CODE=%ERRORLEVEL%"
if not defined GC_NO_PAUSE pause
exit /b %GC_BUILD_EXIT_CODE%
