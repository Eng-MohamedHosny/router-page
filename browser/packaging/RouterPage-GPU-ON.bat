@echo off
rem Router Page - hardware acceleration FORCED ON (A/B test).
start "" "%~dp0RouterPage.exe" --hwaccel=on %*
