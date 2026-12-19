// X-PRIME interactive landing page logic (zero trademarked game titles)

const MODES = {
  act: {
    title: "ACT • Action, Open-World & Shooter",
    desc: "Built for fast-paced shooters, third-person open-world titles, and action adventures with direct Win32 keyboard + mouse scan codes.",
    games: ["Tactical FPS", "Open World", "Third-Person Shooter", "Action RPG", "Co-op Raids"],
    keys: [
      { k: "WASD STICK + SPRINT LOCK", d: "Smooth analog movement with one-tap Shift sprint" },
      { k: "FIRE (HOLD • AIM)", d: "Drag to aim while firing + live recoil haptics" },
      { k: "ADS / AIM + SCOPE LOCK", d: "Right-click fine aim with toggle lock" },
      { k: "R / F / E / G / V / OK", d: "Reload, Vehicle, Interact, Grenade, Melee & Enter" },
    ],
  },
  kbm: {
    title: "KBM • Vehicles & Air Combat",
    desc: "Functionally grouped engine, landing, pitch, and weapon clusters with square W/S/A/D caps, BOOST auto-lock, SALUTE (I), LAUNCH (T), and safe 0.4s EJECT guard.",
    games: ["Air Combat", "Fighter Jets", "Flight Sim", "Heavy Trucks", "All Vehicles"],
    keys: [
      { k: "LOCK • BOOST • SLOW • BRK", d: "Full engine/brake/gear stack in one thumb arc" },
      { k: "SEEKER • LASER • ARM", d: "Aligned right over F (MSL), FLARE (X) & LOCK (Z)" },
      { k: "SALUTE (I) • LAUNCH (T)", d: "Instant cockpit salute & deck launch buttons" },
      { k: "LOOK / MOUSE + OK/ENTER", d: "Center trackpad with L | TYPE | OK | R row" },
    ],
  },
  fly: {
    title: "FLY • Gravity-Vector Flight Yoke",
    desc: "Zero-drift gravity-vector tilt steering powered by an adaptive 1€ Filter, live artificial horizon, MAX 100% throttle, SALUTE (I), LAUNCH (T), and Tilt Debug dialog.",
    games: ["Jet Dogfights", "Combat Flight", "Free Flight", "Aerobatics"],
    keys: [
      { k: "±25° → -1..+1 AXES", d: "3° auto-level deadzone snaps wings flat" },
      { k: "CALIBRATE & TILT DEBUG", d: "Live RAW/CAL/OUT readout + Invert Pitch/Roll" },
      { k: "MAX 100% • LAUNCH • SALUTE", d: "Instant afterburner & deck launch controls" },
      { k: "HOLD & DRAG FIRE", d: "Aim while firing with continuous gun vibration" },
    ],
  },
  fight: {
    title: "FIGHT • Arcade Fighter Deck",
    desc: "Oversized 8-way octagonal D-pad, angled 2×2 limb buttons, instant throw/stance macros, and KB toggle to bypass phantom controller slots.",
    games: ["3D Arena Fighter", "2D Versus", "Tag Battles", "Local PvP"],
    keys: [
      { k: "1 / 2 / 3 / 4 LIMBS", d: "Mapped directly to U / I / J / K + X / Y / A / B" },
      { k: "1+2 • 3+4 • 1+3 • 2+4", d: "One-tap grabs, throws & stance switches" },
      { k: "HEAT (R2) • RAGE (R1)", d: "Instant burst & super art triggers" },
      { k: "KB ↔ PAD TOGGLE", d: "Works reliably even with phantom slots" },
    ],
  },
  pad: {
    title: "PAD • Glossy 3D Gamepad",
    desc: "Rounded-square piano-black glossy face buttons, dual analog sticks with smooth expo camera curves, analog triggers/bumpers, and PC XInput rumble feedback.",
    games: ["Sports", "Souls-Like", "Action Adventure", "Platformers", "Vehicle Arena"],
    keys: [
      { k: "LS / RS EXPO CURVES", d: "Adjustable right-stick camera speed (0.55x default)" },
      { k: "ANALOG LT / RT", d: "Smooth pressure-filled trigger bars" },
      { k: "PAD → ALL GAMES (KBM)", d: "Optional mirror toggle for web games" },
      { k: "GAME RUMBLE", d: "Real-time controller vibration relayed to phone" },
    ],
  },
  race: {
    title: "RACE • Gyro Steering & Pedals",
    desc: "1€ filtered tilt steering gauge with analog metallic Brake (LT) & Gas (RT) pedals, manual gears, handbrake, and nitro boost.",
    games: ["Sim Racing", "Open-World Drift", "Formula Track", "Street Racing"],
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

// ==== Scroll-Driven Cinematic Video Reel ====
const CHAPTERS = [
  {
    tag: "ACT MODE • TACTICAL FPS",
    title: "Hold FIRE. Feel Every Round.",
    desc: "Continuous hardware recoil vibration, hold-and-drag aiming, ADS scope lock, and instant reload right under your thumb.",
  },
  {
    tag: "FLY & KBM • AIR COMBAT",
    title: "Command The Sky.",
    desc: "Zero-drift gravity-vector flight yoke, 1€ adaptive smoothing, MAX 100% throttle, SALUTE (I), LAUNCH (T), and sharp rocket controls.",
  },
  {
    tag: "RACE MODE • SIM DRIVING",
    title: "Carve Every Corner.",
    desc: "Tilt-wheel precision steering with degree HUD, analog metallic Brake & Gas pedals, manual shifts, drift handbrake, and nitro.",
  },
  {
    tag: "FIGHT MODE • ARCADE MELEE",
    title: "Strike With Zero Delay.",
    desc: "Oversized 8-way arcade D-pad, angled 2×2 limb buttons, one-tap throws, HEAT & RAGE triggers, and ultra-low 2ms USB input.",
  },
];

const reelTrack = document.getElementById("showcase");
const reelVideos = document.querySelectorAll(".reel-video");
const reelDots = document.querySelectorAll(".reel-dot");
const reelCounter = document.getElementById("reel-counter");
const reelTag = document.getElementById("reel-mode-tag");
const reelTitle = document.getElementById("reel-title");
const reelDesc = document.getElementById("reel-desc");
const reelFill = document.getElementById("reel-rail-fill");
let activeChapter = 0;

function setChapter(idx) {
  if (idx === activeChapter || !CHAPTERS[idx]) return;
  activeChapter = idx;
  reelVideos.forEach((v, i) => v.classList.toggle("active", i === idx));
  reelDots.forEach((d, i) => d.classList.toggle("active", i === idx));
  const c = CHAPTERS[idx];
  if (reelCounter) reelCounter.textContent = `0${idx + 1} / 0${CHAPTERS.length}`;
  if (reelTag) reelTag.textContent = c.tag;
  if (reelTitle) reelTitle.textContent = c.title;
  if (reelDesc) reelDesc.textContent = c.desc;
}

function updateReelScroll() {
  if (!reelTrack) return;
  const rect = reelTrack.getBoundingClientRect();
  const maxScroll = Math.max(1, reelTrack.offsetHeight - window.innerHeight);
  const progress = Math.min(1, Math.max(0, -rect.top / maxScroll));
  const idx = Math.min(CHAPTERS.length - 1, Math.floor(progress * CHAPTERS.length));
  setChapter(idx);
  if (reelFill) reelFill.style.height = `${Math.max(8, progress * 100)}%`;

  // Subtle parallax zoom on active video as user scrolls through each chapter
  const segProgress = (progress * CHAPTERS.length) % 1;
  const activeVid = reelVideos[activeChapter];
  if (activeVid) {
    const scale = 1.09 - segProgress * 0.09;
    activeVid.style.transform = `scale(${scale.toFixed(3)})`;
  }
}

window.addEventListener("scroll", () => requestAnimationFrame(updateReelScroll), { passive: true });
updateReelScroll();

reelDots.forEach((dot) => {
  dot.addEventListener("click", () => {
    if (!reelTrack) return;
    const idx = Number(dot.dataset.jump || 0);
    const maxScroll = Math.max(1, reelTrack.offsetHeight - window.innerHeight);
    const targetY = reelTrack.offsetTop + (idx + 0.12) * (maxScroll / CHAPTERS.length);
    window.scrollTo({ top: targetY, behavior: "smooth" });
  });
});

// Scroll Reveal for page sections
const revealObserver = new IntersectionObserver(
  (entries) => {
    entries.forEach((entry) => {
      if (entry.isIntersecting) {
        entry.target.classList.add("visible");
        revealObserver.unobserve(entry.target);
      }
    });
  },
  { threshold: 0.12 }
);
document.querySelectorAll(".reveal").forEach((el) => revealObserver.observe(el));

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
let recoilTimer = null;

document.querySelectorAll(".sq-key").forEach((btn) => {
  const key = btn.dataset.key || btn.textContent.trim();
  const isFire = btn.classList.contains("sq-fire");

  const press = () => {
    btn.classList.add("pressed");
    if (lastInput) lastInput.textContent = `INPUT: ${key}`;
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
  card.addEventListener("click", () => openLightbox(card.dataset.zoom, card.dataset.caption));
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
