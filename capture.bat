@echo off
rem Capture the official DiiCa app's API calls. Phone proxy: this PC's LAN address, port 8080.
rem Press Ctrl+C in this window to stop.
"%~dp0.venv-capture\Scripts\mitmdump.exe" --listen-port 8080 --set flow_detail=0 -s "%~dp0tools\capture_api.py"
pause
