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
  psp: {
    title: "PSP • Classic Handheld Wireframe",
    desc: "Ultra-clean OLED wireframe deck built for portable emulator classics and dual-stick action titles — stippled thumbsticks, pointed pentagon D-pad, and crisp △ / ○ / ✕ / □ face symbols.",
    games: ["Handheld Emulators", "Retro Action", "Dual-Stick Classics", "Arcade Ports"],
    keys: [
      { k: "STIPPLED LS + RS STICKS", d: "Dual textured analog caps with smooth deadzone" },
      { k: "PENTAGON 4-WAY D-PAD", d: "Slide-friendly diagonals for crisp combos" },
      { k: "△ ○ ✕ □ DIAMOND", d: "Classic geometric symbols with neon press glow" },
      { k: "L / R • TURBO [▷] • SELECT", d: "Trapezoid bumpers + one-tap fast-forward toggle" },
    ],
  },
};

const panel = document.getElementById("mode-panel");
const tabs = document.querySelectorAll(".mode-tab");

function renderMode(key) {
  const m = MODES[key];
  if (!m || !panel) return;
  const imgSrc = key === "psp" ? "screenshots/psp.svg" : `screenshots/${key}.png`;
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
const reelFallbacks = document.querySelectorAll(".reel-fallback");
const reelDots = document.querySelectorAll(".reel-dot");
const reelCounter = document.getElementById("reel-counter");
const reelTag = document.getElementById("reel-mode-tag");
const reelTitle = document.getElementById("reel-title");
const reelDesc = document.getElementById("reel-desc");
const reelFill = document.getElementById("reel-rail-fill");
const isMobileViewport = () => window.matchMedia("(max-width: 920px)").matches;
let activeChapter = 0;

function ensureVideoLoaded(idx) {
  const vid = reelVideos[idx];
  if (!vid || vid.dataset.loaded === "1" || vid.dataset.failed === "1") return;
  const src = vid.dataset.src;
  if (!src) return;
  vid.dataset.loaded = "1";
  vid.addEventListener(
    "loadeddata",
    () => {
      vid.classList.add("ready");
      if (idx === activeChapter) vid.play().catch(() => {});
    },
    { once: true }
  );
  vid.addEventListener(
    "error",
    () => {
      vid.dataset.failed = "1";
      vid.classList.remove("ready");
      vid.style.display = "none";
    },
    { once: true }
  );
  vid.src = src;
  vid.load();
}

function setChapter(idx, force = false) {
  if (!CHAPTERS[idx]) return;
  if (!force && idx === activeChapter) return;
  activeChapter = idx;

  reelFallbacks.forEach((img, i) => img.classList.toggle("active", i === idx));
  reelVideos.forEach((v, i) => {
    const isAct = i === idx;
    v.classList.toggle("active", isAct);
    if (isAct && v.classList.contains("ready")) {
      v.play().catch(() => {});
    } else if (!isAct) {
      v.pause();
    }
  });
  ensureVideoLoaded(idx);

  reelDots.forEach((d, i) => d.classList.toggle("active", i === idx));
  const c = CHAPTERS[idx];
  if (reelCounter) reelCounter.textContent = `0${idx + 1} / 0${CHAPTERS.length}`;
  if (reelTag) reelTag.textContent = c.tag;
  if (reelTitle) reelTitle.textContent = c.title;
  if (reelDesc) reelDesc.textContent = c.desc;
  if (reelFill && isMobileViewport()) {
    reelFill.style.height = `${((idx + 1) / CHAPTERS.length) * 100}%`;
  }
}

function updateReelScroll() {
  if (!reelTrack || isMobileViewport()) return;
  const rect = reelTrack.getBoundingClientRect();
  const maxScroll = Math.max(1, reelTrack.offsetHeight - window.innerHeight);
  const progress = Math.min(1, Math.max(0, -rect.top / maxScroll));
  const idx = Math.min(CHAPTERS.length - 1, Math.floor(progress * CHAPTERS.length));
  setChapter(idx);
  if (reelFill) reelFill.style.height = `${Math.max(8, progress * 100)}%`;

  const segProgress = (progress * CHAPTERS.length) % 1;
  const activeVid = reelVideos[activeChapter];
  if (activeVid && activeVid.classList.contains("ready")) {
    const scale = 1.07 - segProgress * 0.07;
    activeVid.style.transform = `scale(${scale.toFixed(3)})`;
  }
}

setChapter(0, true);
window.addEventListener("scroll", () => requestAnimationFrame(updateReelScroll), { passive: true });
updateReelScroll();

reelDots.forEach((dot) => {
  dot.addEventListener("click", () => {
    const idx = Number(dot.dataset.jump || 0);
    setChapter(idx, true);
    if (!reelTrack || isMobileViewport()) return;
    const maxScroll = Math.max(1, reelTrack.offsetHeight - window.innerHeight);
    const targetY = reelTrack.offsetTop + (idx + 0.12) * (maxScroll / CHAPTERS.length);
    window.scrollTo({ top: targetY, behavior: "smooth" });
  });
});

// Scroll Reveal 3D for page sections
const revealObserver = new IntersectionObserver(
  (entries) => {
    entries.forEach((entry) => {
      if (entry.isIntersecting) {
        entry.target.classList.add("visible");
        revealObserver.unobserve(entry.target);
      }
    });
  },
  { threshold: 0.10 }
);
document.querySelectorAll(".reveal, .reveal-3d").forEach((el) => revealObserver.observe(el));

// ==== 3D Scroll Engine: Progress bar + Grid Depth + Hero Console 3D Tilt ====
const scrollBar = document.getElementById("scroll-bar");
const bgGrid = document.querySelector(".bg-grid");
const heroConsole = document.querySelector(".console-frame");
let heroHovering = false;

function update3DScroll() {
  const y = window.scrollY;
  const maxDoc = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
  const pct = Math.min(100, (y / maxDoc) * 100);
  if (scrollBar) scrollBar.style.width = `${pct.toFixed(2)}%`;

  if (bgGrid && !isMobileViewport()) {
    const gridTilt = Math.min(18, y * 0.014);
    const gridShift = -(y * 0.08) % 56;
    bgGrid.style.transform = `perspective(900px) rotateX(${gridTilt.toFixed(2)}deg) translateY(${gridShift.toFixed(1)}px)`;
  }

  if (heroConsole && !heroHovering && !isMobileViewport() && y < 1100) {
    const t = Math.min(1, y / 700);
    const rx = 6 - t * 14;
    const ry = -8 + t * 16;
    const tz = -t * 45;
    heroConsole.style.transform = `rotateX(${rx.toFixed(2)}deg) rotateY(${ry.toFixed(2)}deg) translateZ(${tz.toFixed(1)}px)`;
  }
}
window.addEventListener("scroll", () => requestAnimationFrame(update3DScroll), { passive: true });
update3DScroll();

if (heroConsole) {
  heroConsole.addEventListener("pointerenter", () => { heroHovering = true; });
  heroConsole.addEventListener("pointermove", (e) => {
    const r = heroConsole.getBoundingClientRect();
    const px = (e.clientX - r.left) / r.width - 0.5;
    const py = (e.clientY - r.top) / r.height - 0.5;
    heroConsole.style.transform = `rotateX(${(-py * 14).toFixed(2)}deg) rotateY(${(px * 16).toFixed(2)}deg) translateZ(12px)`;
  });
  heroConsole.addEventListener("pointerleave", () => {
    heroHovering = false;
    update3DScroll();
  });
}

// Interactive 3D tilt + spotlight glare for icons, screenshots & feature cards
document.querySelectorAll(".icon-3d-card, .feat-card, .shot-card, .step-card").forEach((card) => {
  card.addEventListener("pointermove", (e) => {
    const r = card.getBoundingClientRect();
    const nx = (e.clientX - r.left) / r.width;
    const ny = (e.clientY - r.top) / r.height;
    const rx = (0.5 - ny) * 12;
    const ry = (nx - 0.5) * 14;
    card.style.setProperty("--mx", `${(nx * 100).toFixed(1)}%`);
    card.style.setProperty("--my", `${(ny * 100).toFixed(1)}%`);
    card.style.transform = `perspective(900px) rotateX(${rx.toFixed(2)}deg) rotateY(${ry.toFixed(2)}deg) translateY(-4px)`;
  });
  card.addEventListener("pointerleave", () => {
    card.style.transform = "";
  });
});

// Logo card stays locked to the single black-and-white Split X emblem

// ==== Hero Real App Phone Preview Switcher ====
const heroAppImg = document.getElementById("hero-app-img");
const heroShotLabel = document.getElementById("hero-shot-label");
const heroPills = Array.from(document.querySelectorAll(".hp-pill"));
let heroIdx = 0;
let heroAutoTimer = null;

function showHeroShot(idx) {
  const pill = heroPills[idx];
  if (!pill || !heroAppImg) return;
  heroIdx = idx;
  heroPills.forEach((p, i) => p.classList.toggle("active", i === idx));
  heroAppImg.classList.add("fading");
  setTimeout(() => {
    heroAppImg.src = pill.dataset.shot || "screenshots/act.png";
    heroAppImg.alt = pill.dataset.label || "X-PRIME preview";
    if (heroShotLabel) heroShotLabel.textContent = pill.dataset.label || "";
    heroAppImg.classList.remove("fading");
  }, 120);
}

heroPills.forEach((pill, idx) => {
  pill.addEventListener("click", () => {
    showHeroShot(idx);
    if (heroAutoTimer) clearInterval(heroAutoTimer);
    heroAutoTimer = setInterval(() => showHeroShot((heroIdx + 1) % heroPills.length), 3600);
  });
});
heroAppImg?.addEventListener("click", () => {
  openLightbox(heroAppImg.src, heroShotLabel?.textContent || "X-PRIME Live App Preview");
});
if (heroPills.length > 0) {
  heroAutoTimer = setInterval(() => showHeroShot((heroIdx + 1) % heroPills.length), 3600);
}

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

// Mobile Navigation Drawer
const navToggle = document.getElementById("nav-toggle");
const navLinks = document.getElementById("nav-links");
if (navToggle && navLinks) {
  navToggle.addEventListener("click", () => {
    const open = navLinks.classList.toggle("open");
    navToggle.classList.toggle("open", open);
    navToggle.setAttribute("aria-expanded", String(open));
  });
  navLinks.querySelectorAll("a").forEach((link) => {
    link.addEventListener("click", () => {
      navLinks.classList.remove("open");
      navToggle.classList.remove("open");
      navToggle.setAttribute("aria-expanded", "false");
    });
  });
}

// Real APK download counter (tracks actual clicks locally in localStorage;
// swap GITHUB_REPO below once published to show real global GitHub Releases download counts)
const GITHUB_REPO = "findrishu/x-prime-controller";
const DL_STORAGE_KEY = "xprime_local_downloads";

function updateDlCountUi(val) {
  const heroCount = document.getElementById("hero-dl-count");
  if (heroCount) heroCount.textContent = String(val);
  document.querySelectorAll(".dl-count-sync").forEach((el) => {
    el.textContent = String(val);
  });
}

let dlCount = parseInt(localStorage.getItem(DL_STORAGE_KEY) || "0", 10);
if (Number.isNaN(dlCount) || dlCount < 0) dlCount = 0;
updateDlCountUi(dlCount);

// Core-Ready Download Sound Effect + Neon Energy Pulse
const coreReadyAudio = new Audio("audio/core-ready.mp3");
coreReadyAudio.preload = "auto";
coreReadyAudio.volume = 0.85;
const coreFlashEl = document.getElementById("core-flash");

function triggerCoreReadyFx() {
  try {
    coreReadyAudio.currentTime = 0;
    coreReadyAudio.play().catch(() => {});
  } catch {}
  try {
    if (navigator.vibrate) navigator.vibrate([28, 55, 42, 48, 85]);
  } catch {}
  if (coreFlashEl) {
    coreFlashEl.classList.remove("flash");
    void coreFlashEl.offsetWidth;
    coreFlashEl.classList.add("flash");
  }
}

document.querySelectorAll(".apk-dl-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    triggerCoreReadyFx();
    dlCount += 1;
    localStorage.setItem(DL_STORAGE_KEY, String(dlCount));
    updateDlCountUi(dlCount);
  });
});

if (GITHUB_REPO) {
  fetch(`https://api.github.com/repos/${GITHUB_REPO}/releases`)
    .then((r) => (r.ok ? r.json() : []))
    .then((releases) => {
      let total = 0;
      releases.forEach((rel) => {
        (rel.assets || []).forEach((asset) => {
          if (asset.name && asset.name.endsWith(".apk")) total += asset.download_count || 0;
        });
      });
      if (total > 0) updateDlCountUi(total);
    })
    .catch(() => {});
}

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
