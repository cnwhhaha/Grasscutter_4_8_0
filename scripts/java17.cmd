@echo off
setlocal
if defined GC_JAVA_EXE (
    call :check "%GC_JAVA_EXE%"
    if errorlevel 1 goto :missing
    goto :found
)
if defined JAVA_HOME (
    call :check "%JAVA_HOME%\bin\java.exe"
    if not errorlevel 1 goto :found
)
for /f "delims=" %%J in ('where java.exe 2^>nul') do (
    call :check "%%J"
    if not errorlevel 1 goto :found
)
for %%J in ("%ProgramFiles%\Microsoft\jdk-17*" "%ProgramFiles%\Eclipse Adoptium\jdk-17*" "%ProgramFiles%\Java\jdk-17*") do (
    call :check "%%~fJ\bin\java.exe"
    if not errorlevel 1 goto :found
)
:missing
echo Java 17 was not found. Set GC_JAVA_EXE to the full path of Java 17's java.exe. 1>&2
endlocal
exit /b 1

:check
if not exist "%~1" exit /b 1
set "GC_JAVA_VERSION="
for /f "tokens=3" %%V in ('"%~1" -version 2^>^&1') do if not defined GC_JAVA_VERSION set "GC_JAVA_VERSION=%%~V"
if not "%GC_JAVA_VERSION:~0,3%"=="17." exit /b 1
set "GC_JAVA_EXE=%~1"
exit /b 0

:found
endlocal & set "GC_JAVA_EXE=%GC_JAVA_EXE%"
exit /b 0
