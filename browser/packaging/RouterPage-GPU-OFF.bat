@echo off
rem Router Page - hardware acceleration FORCED OFF (A/B test).
start "" "%~dp0RouterPage.exe" --hwaccel=off %*
