@echo off

call "%~dp0..\gradlew-jar.bat" %*
exit /b %ERRORLEVEL%
