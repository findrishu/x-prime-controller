<div align="center">
  <img src="website/logos/icon_split.jpg" alt="X-PRIME Logo" width="112" />

  <h1>X-PRIME</h1>
  <p><strong>OLED Black 3D Multi-Player PC Game Controller for Android</strong></p>
  <p>USB Direct (&lt;3ms) &bull; Wi-Fi LAN (UDP:55555) &bull; 6 Pro Gaming Modes &bull; Live Recoil Haptics &bull; P1&ndash;P4 Multiplayer</p>
</div>

---

## Live Website Demo (Scroll + Download Sound)

<p align="center">
  <video src="https://raw.githubusercontent.com/findrishu/x-prime-controller/main/website/demo/x-prime-website-demo.mp4" controls playsinline width="100%"></video>
</p>

<p align="center">
  <a href="https://raw.githubusercontent.com/findrishu/x-prime-controller/main/website/demo/x-prime-website-demo.mp4">
    <strong>▶ Watch / Download Website Demo with Audio (x-prime-website-demo.mp4 • 3.66 MB)</strong>
  </a>
</p>

---

## Live UI Screenshots

| **ACT — Open World & Tactical FPS** | **KBM — Vehicles & Air Combat** |
| :---: | :---: |
| ![ACT Mode](website/screenshots/act.png) | ![KBM Mode](website/screenshots/kbm.png) |
| **FLY — Gravity-Vector Flight Yoke** | **FIGHT — Arcade Fighter Deck** |
| ![FLY Mode](website/screenshots/fly.png) | ![FIGHT Mode](website/screenshots/fight.png) |
| **PAD — Glossy 3D Gamepad** | **RACE — Gyro Steering & Pedals** |
| ![PAD Mode](website/screenshots/pad.png) | ![RACE Mode](website/screenshots/race.png) |

<p align="center">
  <strong>PSP — Classic Dual-Stick Handheld Mode</strong><br /><br />
  <img src="website/screenshots/psp.png" alt="X-PRIME PSP Mode" width="760" />
</p>

---

## 7 Switchable Gaming Modes

1. **Gamepad (`PAD`)**: Dual 3D analog thumbsticks (+ L3/R3) with expo curves & adjustable right-stick camera speed, 8-way sculpted D-Pad, glossy rounded-square 3D ABXY buttons, beveled LB/RB bumpers, analog LT/RT triggers, View/Guide/Menu, rumble feedback, and optional `PAD → All Games (KBM)` mirror.
2. **Fighting (`FIGHT`)**: Oversized precision 8-way arcade D-Pad with diagonal indicator gate, angled 2×2 rounded-square limb buttons (`1`=LP, `2`=RP, `3`=LK, `4`=RK), combo macros (`1+2`, `3+4`, `1+3`, `2+4`), `HEAT` (R2/O), `RAGE` (R1/P), `LB` (Space), `RESET` (R), `PAUSE` (Esc), and a live **`KB • TK` ↔ `XBOX`** toggle.
3. **Gyro Racing (`RACE`)**: Gravity-vector steering with `OneEuroFilter` smoothing, metallic analog Brake (`LT`) & Gas (`RT`) pedals, `GEAR −`/`+`, `HBRAKE`, `NITRO`, and `ZERO` recenter button.
4. **Flight (`FLY`)**: Pure gravity-vector tilt control (zero gyro-rate drift, `±25° → -1..+1`, `3°` deadzone snap, `OneEuroFilter` smoothing), auto-calibrate + `CALIBRATE` button, live **`TILT DEBUG`** dialog, **`MAX 100%`** throttle, `SALUTE (I)`, `LAUNCH (T)`, sharp rocket missile icon, and enlarged **Hold-and-Drag `FIRE` to Aim** with continuous recoil haptics.
5. **Vehicle / Flight KBM (`KBM`)**: Functionally grouped 1-row top system bar (`PAUSE`, `EJECT • HOLD`, `SALUTE I`, `LAUNCH T`, `AUTO`, `CAM`, `DAY/NT`, `RESET`), Left Engine/Landing/Pitch cluster (`LOCK`, `BOOST`, `SLOW`, `BRAKE V•B`, `BRK B`, `GEAR L`, `RUD L/R`, square `W/S`), Right Weapons/Roll cluster (`SEEKER/LASER/ARM` aligned above `F MSL/EX`, `FLARE X`, `LOCK Z`, square `A/D`, `FIRE` hold-and-drag aim with continuous recoil haptics), center `LOOK / MOUSE` glass trackpad + **`L | TYPE | OK/ENTER | R`**, and customizable side-swap in Settings.
6. **Action / Open-World / FPS (`ACT`)**: `WASD` movement joystick + `SPRINT` lock, `COVER (Q)`, `STEALTH (Ctrl)`, `CROUCH (C)`, giant `AIM / LOOK` trackpad (2-finger scroll = weapon switch), `ADS / AIM (RMB)` + `SCOPE LOCK`, giant **`FIRE` (Hold & Drag Aim + Continuous Recoil Haptics)**, `RELOAD (R)`, `CAR/USE (F)`, `USE (E)`, `JUMP (Space)`, `NADE (G)`, `MELEE (V)`, `MAP (M)`, `WHEEL (TAB)`, `1–4` weapon slots, `TYPE`, and **`OK / ENTER`**.
7. **PSP Handheld (`PSP`)**: Classic OLED wireframe dual-stick handheld deck with trapezoid `L`/`R` bumpers, `[▷]` fast-forward turbo toggle (`Tab`), `SELECT` / `START`, stippled `LS` & `RS` thumbsticks, pointed pentagon 4-way D-Pad (with diagonals), and `△ ○ ✕ □` diamond face cluster with neon press glow.

---

## Key Features
- **Glossy Piano-Black 3D UI**: Pure OLED `#000000` canvas with wet-glass acrylic resin buttons, glowing accent rims, and sharp vector icons.
- **Clean Split X Brand Icon**: Forged in obsidian black and satin pearl white for crisp visibility on any OLED screen.
- **Continuous Live Recoil Haptics**: ~15 Hz hardware waveform motor feedback on `USAGE_MEDIA` while holding `FIRE` (works even when system touch vibration is OFF / muted).
- **Multi-Player Support (`P1–P4`)**: Connect up to **4 phones** to one PC over any mix of **Wi-Fi (`UDP:55555`)** and **USB Direct (`TCP:55556`)** with isolated virtual Xbox 360 controllers, isolated rumble, and per-slot ref-counted KBM state.
- **Mis-Click Safety Guards**: 0.5s long-press on the connected Wi-Fi switch, 0.4s hold-fill guard on `EJECT`, and one-tap `BOOST` auto-lock.

## Project Structure
- `android_app/` — Native Kotlin Android controller app (**X-PRIME**, AGP `9.2`, Gradle `9.4`).
- `pc_server/` — Python Windows receiver (`vgamepad` / ViGEmBus + Win32 `SendInput`, Tkinter GUI + CLI).
- `website/` — Static **X-PRIME** landing page (`index.html`, `styles.css`, `script.js`), mobile-friendly & ready for GitHub Pages / Netlify.

## Credits
- Tactile metallic Wi-Fi switch (`UiverseWifiSwitch.kt`): **From Uiverse.io by Yaya12085** — `https://uiverse.io/Yaya12085/lovely-firefox-94` (MIT License, Copyright (c) Yaya12085).

---

## 1. Install the APK

Download the latest APK from **Releases** (or build locally):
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
