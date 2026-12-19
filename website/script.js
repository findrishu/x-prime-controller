// X-PRIME interactive landing page logic

const MODES = {
  act: {
    title: "ACT • Action, Open-World & FPS",
    desc: "Built specifically for GTA V, RDR2, Call of Duty, and third-person shooters with direct Win32 keyboard + mouse scan codes.",
    games: ["GTA V", "RDR2", "Call of Duty", "Cyberpunk 2077", "Valorant"],
    keys: [
      { k: "WASD STICK + SPRINT LOCK", d: "Smooth analog movement with one-tap Shift sprint" },
      { k: "FIRE (HOLD • AIM)", d: "Drag to aim while firing + live recoil haptics" },
      { k: "ADS / AIM + SCOPE LOCK", d: "Right-click fine aim with toggle lock" },
      { k: "R / F / E / G / V / OK", d: "Reload, Car/Use, Interact, Nade, Melee & Enter" },
    ],
  },
  kbm: {
    title: "KBM • Vehicles & VIPER 11 Combat",
    desc: "Functionally grouped engine, landing, pitch, and weapon clusters with square W/S/A/D caps, BOOST auto-lock, and safe 0.4s EJECT hold guard.",
    games: ["VIPER 11", "War Thunder", "MSFS", "Euro Truck Sim", "All Vehicles"],
    keys: [
      { k: "LOCK • BOOST • SLOW • BRK", d: "Full engine/brake/gear stack in one thumb arc" },
      { k: "SEEKER • LASER • ARM", d: "Aligned right over F (MSL), FLARE (X) & LOCK (Z)" },
      { k: "LOOK / MOUSE + OK/ENTER", d: "Center trackpad with L | TYPE | OK | R row" },
      { k: "Y • EJECT (0.4s GUARD)", d: "Red safety hold bar blocks accidental exits" },
    ],
  },
  fly: {
    title: "FLY • Gravity-Vector Flight Yoke",
    desc: "Zero-drift gravity-vector tilt steering powered by an adaptive 1€ Filter, live artificial horizon, MAX 100% throttle, and Tilt Debug dialog.",
    games: ["VIPER 11", "DCS World", "Ace Combat", "X-Plane"],
    keys: [
      { k: "±25° → -1..+1 AXES", d: "3° auto-level deadzone snaps wings flat" },
      { k: "CALIBRATE & TILT DEBUG", d: "Live RAW/CAL/OUT readout + Invert Pitch/Roll" },
      { k: "MAX 100% THROTTLE", d: "Instant full afterburner push button" },
      { k: "HOLD & DRAG FIRE", d: "Aim while firing with continuous gun vibration" },
    ],
  },
  fight: {
    title: "FIGHT • Tekken Arcade Deck",
    desc: "Oversized 8-way octagonal D-pad, angled 2×2 Tekken limb buttons, instant throw/stance macros, and KB•TK toggle to bypass Xbox Slot-0 issues.",
    games: ["Tekken 8", "Tekken 7", "Street Fighter 6", "Mortal Kombat"],
    keys: [
      { k: "1 / 2 / 3 / 4 LIMBS", d: "Mapped directly to U / I / J / K + X / Y / A / B" },
      { k: "1+2 • 3+4 • 1+3 • 2+4", d: "One-tap grabs, throws & stance switches" },
      { k: "HEAT (R2) • RAGE (R1)", d: "Instant Tekken 8 heat burst & rage art" },
      { k: "KB • TK ↔ XBOX TOGGLE", d: "Works reliably even with phantom controllers" },
    ],
  },
  pad: {
    title: "PAD • Xbox Series 3D Gamepad",
    desc: "Rounded-square 3D ABXY buttons, dual analog sticks with smooth expo camera curves, beveled triggers/bumpers, and PC XInput rumble feedback.",
    games: ["FC / FIFA", "Elden Ring", "God of War", "Spider-Man", "Rocket League"],
    keys: [
      { k: "LS / RS EXPO CURVES", d: "Adjustable right-stick camera speed (0.55x default)" },
      { k: "ANALOG LT / RT", d: "Smooth pressure-filled trigger bars" },
      { k: "PAD → ALL GAMES (KBM)", d: "Optional mirror toggle for web games" },
      { k: "GAME RUMBLE", d: "Real-time Xbox vibration relayed to phone" },
    ],
  },
  race: {
    title: "RACE • Gyro Steering & Pedals",
    desc: "1€ filtered tilt steering gauge with analog metallic Brake (LT) & Gas (RT) pedals, manual gears, handbrake, and nitro boost.",
    games: ["Forza Horizon 5", "F1 24", "Assetto Corsa", "Need for Speed"],
    keys: [
      { k: "GRAVITY STEERING", d: "Silky zero-drift wheel gauge with degree HUD" },
      { k: "ANALOG GAS / BRAKE", d: "Slide vertically for smooth throttle modulation" },
      { k: "GEAR − / + • HBRAKE", d: "Instant shifts and drift handbrake" },
      { k: "ZERO RECENTER", d: "Hold comfortably and tap ZERO anytime" },
    ],
  },
};

const panel = document.getElementById("mode-panel");
const tabs = document.querySelectorAll(".mode-tab");

function renderMode(key) {
  const m = MODES[key];
  if (!m || !panel) return;
  const imgSrc = `screenshots/${key}.png`;
  panel.innerHTML = `
    <div>
      <h3>${m.title}</h3>
      <p>${m.desc}</p>
      <div class="mode-games">
        ${m.games.map((g) => `<span class="game-tag">${g}</span>`).join("")}
      </div>
    </div>
    <div class="mode-keys">
      ${m.keys
        .map(
          (item) => `
          <div class="mode-key-card">
            <strong>${item.k}</strong>
            <span>${item.d}</span>
          </div>`
        )
        .join("")}
    </div>
    <div class="mode-shot" data-zoom="${imgSrc}" data-caption="${m.title} — Live phone screenshot">
      <img src="${imgSrc}" alt="${m.title} screenshot" />
    </div>
  `;
  panel.querySelector(".mode-shot")?.addEventListener("click", (e) => {
    const el = e.currentTarget;
    openLightbox(el.dataset.zoom, el.dataset.caption);
  });
}

tabs.forEach((tab) => {
  tab.addEventListener("click", () => {
    tabs.forEach((t) => t.classList.remove("active"));
    tab.classList.add("active");
    renderMode(tab.dataset.mode);
  });
});
renderMode("act");

// Interactive Wi-Fi Switch simulation
const wifiToggle = document.getElementById("xp-wifi-checkbox");
const connPill = document.getElementById("conn-pill");
const connLabel = document.getElementById("conn-label");
wifiToggle?.addEventListener("change", () => {
  const online = wifiToggle.checked;
  connPill.classList.toggle("offline", !online);
  connLabel.textContent = online ? "P1 • USB • 2ms" : "DISCONNECTED";
});

// Interactive Mini Controller Deck
const frame = document.querySelector(".console-frame");
const lastInput = document.getElementById("last-input");
const fireBtn = document.querySelector(".sq-fire");
let recoilTimer = null;

function setInputReadout(label) {
  if (lastInput) lastInput.textContent = `INPUT: ${label}`;
}

document.querySelectorAll(".sq-key").forEach((btn) => {
  const key = btn.dataset.key || btn.textContent.trim();
  const isFire = btn.classList.contains("sq-fire");

  const press = () => {
    btn.classList.add("pressed");
    setInputReadout(key);
    if (isFire && !recoilTimer) {
      recoilTimer = setInterval(() => {
        frame?.classList.remove("shake");
        void frame?.offsetWidth;
        frame?.classList.add("shake");
      }, 95);
    }
  };
  const release = () => {
    btn.classList.remove("pressed");
    if (isFire && recoilTimer) {
      clearInterval(recoilTimer);
      recoilTimer = null;
      frame?.classList.remove("shake");
    }
  };

  btn.addEventListener("pointerdown", press);
  btn.addEventListener("pointerup", release);
  btn.addEventListener("pointerleave", release);
  btn.addEventListener("pointercancel", release);
});

const trackpad = document.getElementById("mini-trackpad");
const padPulse = document.getElementById("pad-pulse");
trackpad?.addEventListener("pointermove", (e) => {
  if (!padPulse) return;
  const r = trackpad.getBoundingClientRect();
  const x = Math.round(((e.clientX - r.left) / r.width) * 100 - 50);
  const y = Math.round(((e.clientY - r.top) / r.height) * 100 - 50);
  padPulse.textContent = `AIM ΔX:${x >= 0 ? "+" : ""}${x} ΔY:${y >= 0 ? "+" : ""}${y}`;
});
trackpad?.addEventListener("pointerleave", () => {
  if (padPulse) padPulse.textContent = "TAP OR PRESS";
});

// Fullscreen Lightbox for UI screenshots
const lightbox = document.getElementById("lightbox");
const lightboxImg = document.getElementById("lightbox-img");
const lightboxCaption = document.getElementById("lightbox-caption");
const lightboxClose = document.getElementById("lightbox-close");

function openLightbox(src, caption) {
  if (!lightbox || !lightboxImg) return;
  lightboxImg.src = src;
  if (lightboxCaption) lightboxCaption.textContent = caption || "";
  lightbox.classList.add("open");
  lightbox.setAttribute("aria-hidden", "false");
}

function closeLightbox() {
  if (!lightbox) return;
  lightbox.classList.remove("open");
  lightbox.setAttribute("aria-hidden", "true");
}

document.querySelectorAll(".shot-card").forEach((card) => {
  card.addEventListener("click", () => {
    openLightbox(card.dataset.zoom, card.dataset.caption);
  });
});
lightboxClose?.addEventListener("click", closeLightbox);
lightbox?.addEventListener("click", (e) => {
  if (e.target === lightbox) closeLightbox();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") closeLightbox();
});

// Copy command buttons
document.querySelectorAll(".copy-btn").forEach((btn) => {
  btn.addEventListener("click", async () => {
    const text = btn.dataset.copy || "";
    try {
      await navigator.clipboard.writeText(text);
      const prev = btn.textContent;
      btn.textContent = "COPIED";
      setTimeout(() => (btn.textContent = prev), 1200);
    } catch {
      btn.textContent = "SELECT";
    }
  });
});
