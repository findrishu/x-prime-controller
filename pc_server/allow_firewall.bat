@echo off
echo Adding Windows Firewall rule to allow VoltPad UDP port 55555...
netsh advfirewall firewall delete rule name="VoltPad UDP 55555" >nul 2>&1
netsh advfirewall firewall add rule name="VoltPad UDP 55555" dir=in action=allow protocol=UDP localport=55555 profile=any
if %errorlevel%==0 (
    echo.
    echo SUCCESS! UDP port 55555 is now allowed in Windows Firewall.
) else (
    echo.
    echo Please right-click this file and choose "Run as administrator".
)
pause
