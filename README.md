# X-PRIME — OLED Black 3D Multi-Player PC Game Controller

Turn up to **4 Android phones** simultaneously into low-latency PC game controllers (**P1–P4**) over **USB Direct (`TCP:55556`)** or **Wi-Fi LAN (`UDP:55555`)** with pure-black OLED rounded-square 3D Xbox-style controls, continuous live `FIRE` recoil haptics (`USAGE_MEDIA`), a pulsing Uiverse.io tactile Wi-Fi connection switch, and **six switchable layouts**:

1. **Gamepad (`PAD`)**: Dual 3D analog thumbsticks (+ L3/R3) with expo curves & adjustable right-stick camera speed, 8-way sculpted D-Pad, rounded-square 3D ABXY buttons, beveled LB/RB bumpers, analog LT/RT triggers, View/Guide/Menu, rumble feedback, and optional `PAD → All Games (KBM)` mirror.
2. **Fighting / Tekken (`FIGHT`)**: Oversized precision 8-way arcade D-Pad with diagonal indicator gate, angled Tekken 2×2 rounded-square limb buttons (`1`=LP, `2`=RP, `3`=LK, `4`=RK), combo macros (`1+2`, `3+4`, `1+3`, `2+4`), `HEAT` (R2/O), `RAGE` (R1/P), `LB` (Space), `RESET` (R), `PAUSE` (Esc), and a live **`KB • TK` ↔ `XBOX`** toggle (default ON for direct `WASD + UIJK` scan codes).
3. **Gyro Racing (`RACE`)**: Gravity-vector steering with `OneEuroFilter` smoothing, metallic analog Brake (`LT`) & Gas (`RT`) pedals, `GEAR −`/`+`, `HBRAKE`, `NITRO`, and `ZERO` recenter button.
4. **Flight (`FLY`)**: Pure gravity-vector tilt control (zero gyro-rate drift, `±25° → -1..+1`, `3°` deadzone snap, `OneEuroFilter` smoothing), auto-calibrate + `CALIBRATE` button, live **`TILT DEBUG`** dialog, **`MAX 100%`** throttle, sharp rocket missile icon, and enlarged **Hold-and-Drag `FIRE` to Aim** with continuous recoil haptics.
5. **Vehicle / Flight KBM (`KBM`)**: Functionally grouped 1-row top system bar (`PAUSE`, `EJECT • HOLD`, `AUTO`, `CAM`, `DAY/NT`, `RESET`), Left Engine/Landing/Pitch cluster (`LOCK`, `BOOST`, `SLOW`, `BRAKE V•B`, `BRK B`, `GEAR L`, `RUD L/R`, square `W/S`), Right Weapons/Roll cluster (`SEEKER/LASER/ARM` aligned above `F MSL/EX`, `FLARE X`, `LOCK Z`, square `A/D`, `FIRE` hold-and-drag aim with continuous recoil haptics), center `LOOK / MOUSE` glass trackpad + **`L | TYPE | OK/ENTER | R`**, and customizable side-swap in Settings.
6. **Action / Open-World / FPS (`ACT`)**: Dedicated **GTA V, RDR2, Call of Duty & TPS/FPS** controller with `WASD` movement joystick + `SPRINT` lock, `COVER (Q)`, `STEALTH (Ctrl)`, `CROUCH (C)`, giant `AIM / LOOK` trackpad (2-finger scroll = weapon switch), `ADS / AIM (RMB)` + `SCOPE LOCK`, giant **`FIRE` (Hold & Drag Aim + Continuous Recoil Haptics)**, `RELOAD (R)`, `CAR/USE (F)`, `USE (E)`, `JUMP (Space)`, `NADE (G)`, `MELEE (V)`, `MAP (M)`, `WHEEL (TAB)`, `1–4` weapon slots, `TYPE`, and **`OK / ENTER`**.

---

## Multi-Player Support (`P1–P4`)
- Connect up to **4 phones** to one PC over any mix of **Wi-Fi (`UDP:55555`)** and **USB Direct (`TCP:55556`)**.
- Each phone receives its own **virtual Xbox 360 gamepad** (`P1`–`P4`), **isolated game rumble**, and **per-slot ref-counted KBM state** (disconnecting P2 never disrupts P1).
- Choose `AUTO` or lock `P1`–`P4` in **Settings → `LAYOUT & SIZING` → `Player Slot`**.

## Project Structure
- `android_app/` — Native Kotlin Android controller app (**X-PRIME**, AGP `9.2`, Gradle `9.4`).
- `pc_server/` — Python Windows receiver (`vgamepad` / ViGEmBus + Win32 `SendInput`, Tkinter GUI + CLI).
- `website/` — Static **X-PRIME** landing page (`index.html`, `styles.css`, `script.js`), ready for GitHub Pages or Netlify.

## Credits
- Tactile metallic Wi-Fi switch (`UiverseWifiSwitch.kt` & website hero switch): **From Uiverse.io by Yaya12085** — `https://uiverse.io/Yaya12085/lovely-firefox-94` (MIT License, Copyright (c) Yaya12085).

## 1. Install the APK

Build debug APK:
```powershell
cd android_app
gradle :app:assembleDebug
adb install -r "app\build\outputs\apk\debug\app-debug.apk"
```

## 2. Run the PC Server & Tests

Double-click `pc_server\start_server.bat` (or run `.\start_server.bat --cli` for headless mode).
- **Dual Transport**: Listens on Wi-Fi **`UDP:55555`** and USB Direct **`TCP:55556`** (via `adb reverse tcp:55556 tcp:55556`).
- **Virtual Xbox 360 Emulation**: `vgamepad` + Windows **ViGEmBus** driver (lazy P1–P4 slot creation).
- **Test Suite**: Run `pc_server\.venv\Scripts\python.exe -m unittest discover -s pc_server\tests -v` (**7/7 tests passing**).

## 3. Connect Your Phones

- **USB Direct (lowest latency, no firewall issues)**: Plug in via USB with USB debugging enabled and run `pc_server\usb_keeper.py` (or `start_server.bat`). X-PRIME auto-connects to `127.0.0.1:55556`.
- **Wi-Fi LAN**: Keep all phones and PC on the same Wi-Fi, open **X-PRIME**, and tap the **Connect** pill / Wi-Fi switch to pick your PC (or enter IP & port `55555`). While connected, **long-press (0.5s)** to open Connect. If auto-discovery is blocked, run `pc_server\allow_firewall.bat` as Administrator.
