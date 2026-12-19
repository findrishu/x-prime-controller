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

echo Starting X-PRIME PC Server (close window to shut down all ports)...
".venv\Scripts\python.exe" main.py %*

set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if exist "%ADB%" (
    "%ADB%" reverse --remove tcp:55556 2>nul
)
echo X-PRIME stopped cleanly. All ports closed.
