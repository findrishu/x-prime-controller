@echo off
setlocal
cd /d "%~dp0"

if not exist ".venv\Scripts\python.exe" (
    echo Creating Python virtual environment...
    python -m venv .venv
)

".venv\Scripts\python.exe" -c "import vgamepad" 2>nul
if errorlevel 1 (
    echo Installing dependencies...
    ".venv\Scripts\pip.exe" install -r requirements.txt
)

set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if exist "%ADB%" (
    echo Setting up USB Direct tunnel (if phone is connected)...
    "%ADB%" reverse tcp:55556 tcp:55556 2>nul
)

echo Starting X-PRIME PC Server...
".venv\Scripts\python.exe" main.py %*
