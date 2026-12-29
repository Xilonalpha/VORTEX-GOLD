@echo off
powershell -NoProfile -File "%~dp0tools\gradle-bootstrap.ps1" %*
exit /b %ERRORLEVEL%
